const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_1";
const BOB_UID = "bob_uid_2";
const CAROL_UID = "carol_uid_3";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

function pastDate(msOffset = 2000) {
  return new Date(Date.now() - msOffset);
}

test("Unauthenticated users are denied across all collections", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("user_directory").doc("WPT-ALICE1").get());
  await assertFails(unauthDb.collection("friend_requests").get());
  await assertFails(unauthDb.collection("live_locations").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("groups").get());
  await assertFails(unauthDb.collection("sos_alerts").get());
});

test("User profile & directory: owner isolation, PII protection, and shadow update rejection", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const ts = pastDate(5000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      publicCode: "WPT-ALICE1",
      displayName: "Alice",
      email: "alice@example.com",
      sharingMode: "CONTINUOUS",
      historyRetentionDays: 30,
      checkInIntervalMinutes: 60,
      batterySharingEnabled: true,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Partial update succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      sharingMode: "PAUSED",
      updatedAt: pastDate(1000),
    })
  );

  // Ghost field & future timestamp fail
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: pastDate(1000),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      sharingMode: "OFF",
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  // Bob cannot read Alice's private user profile (contains PII email)
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(bobDb.collection("users").where("userId", "==", ALICE_UID).get());

  // Directory allows exact lookup by code, forbids scraping via list
  await assertSucceeds(
    aliceDb.collection("user_directory").doc("WPT-ALICE1").set({
      userId: ALICE_UID,
      publicCode: "WPT-ALICE1",
      displayName: "Alice",
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(bobDb.collection("user_directory").doc("WPT-ALICE1").get());
  await assertFails(bobDb.collection("user_directory").get());
});

test("Owner subcollections: peer_permissions, emergency_contacts, check_ins, location_history", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const ts = pastDate(5000);

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("peer_permissions")
      .doc(BOB_UID)
      .set({
        friendUid: BOB_UID,
        canSeeMyLocation: true,
        blocked: false,
        createdAt: ts,
        updatedAt: ts,
      })
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("peer_permissions")
      .doc(BOB_UID)
      .get()
  );

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("emergency_contacts")
      .doc("contact_1")
      .set({
        name: "Mom",
        phone: "+15551234567",
        friendUid: BOB_UID,
        relationship: "Family",
        createdAt: ts,
        updatedAt: ts,
      })
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("emergency_contacts")
      .get()
  );

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("check_ins")
      .doc("chk_1")
      .set({
        status: "SAFE",
        note: "Reached camp",
        latitude: 37.7749,
        longitude: -122.4194,
        createdAt: ts,
        updatedAt: ts,
      })
  );

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("location_history")
      .doc("pt_1")
      .set({
        latitude: 37.7749,
        longitude: -122.4194,
        accuracyMeters: 8.5,
        capturedAtMs: Date.now() - 10000,
        placeLabel: "San Francisco",
        createdAt: ts,
      })
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("location_history")
      .get()
  );
});

test("Friend requests: creation, recipient acceptance, participant queries, third-party denial", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const carolDb = testEnv.authenticatedContext(CAROL_UID).firestore();
  const ts = pastDate(5000);
  const reqId = `${ALICE_UID}_${BOB_UID}`;

  await assertSucceeds(
    aliceDb.collection("friend_requests").doc(reqId).set({
      fromUid: ALICE_UID,
      fromName: "Alice",
      fromCode: "WPT-ALICE1",
      toUid: BOB_UID,
      toName: "Bob",
      toCode: "WPT-BOB2",
      status: "PENDING",
      participants: [ALICE_UID, BOB_UID],
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Carol cannot see or query Alice<->Bob request
  await assertFails(carolDb.collection("friend_requests").doc(reqId).get());
  await assertFails(carolDb.collection("friend_requests").get());

  // Alice cannot self-accept her own outgoing request
  await assertFails(
    aliceDb.collection("friend_requests").doc(reqId).update({
      status: "ACCEPTED",
      updatedAt: pastDate(1000),
    })
  );

  // Bob can accept
  await assertSucceeds(
    bobDb.collection("friend_requests").doc(reqId).update({
      status: "ACCEPTED",
      updatedAt: pastDate(1000),
    })
  );

  // Participant-filtered query succeeds
  await assertSucceeds(
    aliceDb
      .collection("friend_requests")
      .where("participants", "array-contains", ALICE_UID)
      .get()
  );
});

test("Live locations: strict allowedViewerUids enforcement and immediate revocation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const carolDb = testEnv.authenticatedContext(CAROL_UID).firestore();
  const ts = pastDate(5000);

  await assertSucceeds(
    aliceDb.collection("live_locations").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      publicCode: "WPT-ALICE1",
      latitude: 37.7749,
      longitude: -122.4194,
      accuracyMeters: 6.0,
      speedMps: 1.2,
      bearingDeg: 90.0,
      sharingMode: "CONTINUOUS",
      batteryPercent: 84,
      batteryLow: false,
      batterySharingEnabled: true,
      gpsAvailable: true,
      online: true,
      locationCapturedAtMs: Date.now() - 4000,
      lastSyncedAtMs: Date.now() - 2000,
      allowedViewerUids: [BOB_UID],
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Bob is allowed
  await assertSucceeds(bobDb.collection("live_locations").doc(ALICE_UID).get());
  await assertSucceeds(
    bobDb
      .collection("live_locations")
      .where("allowedViewerUids", "array-contains", BOB_UID)
      .get()
  );

  // Carol is unapproved -> denied
  await assertFails(carolDb.collection("live_locations").doc(ALICE_UID).get());
  await assertFails(carolDb.collection("live_locations").get());

  // Alice revokes Bob -> immediate PERMISSION_DENIED
  await assertSucceeds(
    aliceDb.collection("live_locations").doc(ALICE_UID).update({
      allowedViewerUids: [],
      sharingMode: "OFF",
      updatedAt: pastDate(1000),
    })
  );
  await assertFails(bobDb.collection("live_locations").doc(ALICE_UID).get());
});

test("Private groups: owner management, member reads, non-member denial", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const carolDb = testEnv.authenticatedContext(CAROL_UID).firestore();
  const ts = pastDate(5000);

  await assertSucceeds(
    aliceDb.collection("groups").doc("grp_family").set({
      ownerId: ALICE_UID,
      name: "Family",
      description: "Weekend hiking circle",
      memberUids: [ALICE_UID, BOB_UID],
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertSucceeds(
    bobDb.collection("groups").where("memberUids", "array-contains", BOB_UID).get()
  );
  await assertFails(carolDb.collection("groups").doc("grp_family").get());
  await assertFails(
    bobDb.collection("groups").doc("grp_family").update({
      name: "Hijacked",
      updatedAt: pastDate(1000),
    })
  );
});

test("SOS alerts: sender creates ACTIVE, recipient reads, sender cancels, terminal state locked", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const carolDb = testEnv.authenticatedContext(CAROL_UID).firestore();
  const ts = pastDate(5000);

  await assertSucceeds(
    aliceDb.collection("sos_alerts").doc("sos_1").set({
      senderUid: ALICE_UID,
      senderName: "Alice",
      senderCode: "WPT-ALICE1",
      recipientUids: [BOB_UID],
      latitude: 37.7749,
      longitude: -122.4194,
      accuracyMeters: 12.0,
      hasGpsFix: true,
      mapUrl: "https://www.openstreetmap.org/?mlat=37.7749&mlon=-122.4194#map=16/37.7749/-122.4194",
      message: "Emergency SOS triggered from Waypoint",
      status: "ACTIVE",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertSucceeds(
    bobDb
      .collection("sos_alerts")
      .where("recipientUids", "array-contains", BOB_UID)
      .get()
  );
  await assertFails(carolDb.collection("sos_alerts").doc("sos_1").get());

  // Cancel accidental SOS
  await assertSucceeds(
    aliceDb.collection("sos_alerts").doc("sos_1").update({
      status: "CANCELLED",
      updatedAt: pastDate(1000),
    })
  );

  // Terminal state cannot be flipped back to ACTIVE
  await assertFails(
    aliceDb.collection("sos_alerts").doc("sos_1").update({
      status: "ACTIVE",
      updatedAt: pastDate(500),
    })
  );
});
