package com.example.data.remote

import android.content.Context
import com.example.R
import com.example.data.model.CheckInEntry
import com.example.data.model.CheckInStatus
import com.example.data.model.DirectoryEntry
import com.example.data.model.EmergencyContact
import com.example.data.model.FriendRequest
import com.example.data.model.FriendRequestStatus
import com.example.data.model.LiveLocation
import com.example.data.model.PeerPermission
import com.example.data.model.PrivateGroup
import com.example.data.model.SharingMode
import com.example.data.model.SosAlert
import com.example.data.model.SosStatus
import com.example.data.model.UserProfile
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.security.MessageDigest
import kotlin.coroutines.cancellation.CancellationException

class WaypointRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")

    fun generateDeterministicPublicCode(uid: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(uid.toByteArray(Charsets.UTF_8))
        val alphabet = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ"
        val chars = (0 until 8).map { idx ->
            val b = digest[idx].toInt() and 0xFF
            alphabet[b % alphabet.length]
        }.joinToString("")
        return "WPT-${chars.substring(0, 4)}-${chars.substring(4, 8)}"
    }

    suspend fun ensureUserProfile(user: FirebaseUser): Result<UserProfile> {
        val path = "users/${user.uid}"
        return try {
            val uid = requireUserId()
            check(uid == user.uid) { "Authenticated user mismatch" }
            val userRef = db.collection("users").document(uid)
            val snap = userRef.get().await()
            val code = snap.getString("publicCode")?.takeIf { it.isNotBlank() }
                ?: generateDeterministicPublicCode(uid)
            val displayName = (user.displayName?.takeIf { it.isNotBlank() }
                ?: snap.getString("displayName")
                ?: "Waypoint User").take(80)
            val photoUrl = user.photoUrl?.toString()?.take(500)
            val email = user.email?.take(160)

            if (!snap.exists()) {
                val payload = mapOf(
                    "userId" to uid,
                    "publicCode" to code,
                    "displayName" to displayName,
                    "photoUrl" to photoUrl,
                    "email" to email,
                    "sharingMode" to SharingMode.OFF.name,
                    "historyRetentionDays" to 30L,
                    "checkInIntervalMinutes" to 0L,
                    "batterySharingEnabled" to true,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                userRef.set(payload).await()
            } else {
                val updates = mapOf(
                    "displayName" to displayName,
                    "photoUrl" to photoUrl,
                    "email" to email,
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                userRef.update(updates).await()
            }

            // Ensure non-PII user_directory/{publicCode} exists for friend lookup
            val dirRef = db.collection("user_directory").document(code)
            val dirSnap = dirRef.get().await()
            if (!dirSnap.exists()) {
                val dirPayload = mapOf(
                    "userId" to uid,
                    "publicCode" to code,
                    "displayName" to displayName,
                    "photoUrl" to photoUrl,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                dirRef.set(dirPayload).await()
            } else {
                val dirUpdate = mapOf(
                    "displayName" to displayName,
                    "photoUrl" to photoUrl,
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                dirRef.update(dirUpdate).await()
            }

            val updatedSnap = userRef.get().await()
            val profile = updatedSnap.toObject(
                UserProfile::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            ) ?: UserProfile(userId = uid, publicCode = code, displayName = displayName)
            Result.success(profile)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    fun observeUserProfile(userId: String): Flow<UserProfile?> =
        db.collection("users").document(userId)
            .snapshots()
            .map { snap ->
                if (snap.exists()) {
                    snap.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                } else null
            }
            .catch { error -> logFlowError(error, OperationType.GET, "users/$userId", userId) }

    fun observeFriendRequests(userId: String): Flow<List<FriendRequest>> =
        db.collection("friend_requests")
            .whereArrayContains("participants", userId)
            .snapshots()
            .map { snap ->
                snap.toObjects(FriendRequest::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            }
            .catch { error -> logFlowError(error, OperationType.LIST, "friend_requests", userId) }

    fun observePeerPermissions(userId: String): Flow<List<PeerPermission>> =
        db.collection("users").document(userId).collection("peer_permissions")
            .snapshots()
            .map { snap ->
                snap.toObjects(PeerPermission::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            }
            .catch { error -> logFlowError(error, OperationType.LIST, "users/$userId/peer_permissions", userId) }

    fun observeFriendsLiveLocations(userId: String): Flow<List<LiveLocation>> =
        db.collection("live_locations")
            .whereArrayContains("allowedViewerUids", userId)
            .snapshots()
            .map { snap ->
                snap.toObjects(LiveLocation::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            }
            .catch { error -> logFlowError(error, OperationType.LIST, "live_locations", userId) }

    fun observeMyLiveLocation(userId: String): Flow<LiveLocation?> =
        db.collection("live_locations").document(userId)
            .snapshots()
            .map { snap ->
                if (snap.exists()) {
                    snap.toObject(LiveLocation::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                } else null
            }
            .catch { error -> logFlowError(error, OperationType.GET, "live_locations/$userId", userId) }

    fun observeGroups(userId: String): Flow<List<PrivateGroup>> =
        db.collection("groups")
            .whereArrayContains("memberUids", userId)
            .snapshots()
            .map { snap ->
                snap.toObjects(PrivateGroup::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            }
            .catch { error -> logFlowError(error, OperationType.LIST, "groups", userId) }

    fun observeEmergencyContacts(userId: String): Flow<List<EmergencyContact>> =
        db.collection("users").document(userId).collection("emergency_contacts")
            .snapshots()
            .map { snap ->
                snap.toObjects(EmergencyContact::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            }
            .catch { error -> logFlowError(error, OperationType.LIST, "users/$userId/emergency_contacts", userId) }

    fun observeSentSosAlerts(userId: String): Flow<List<SosAlert>> =
        db.collection("sos_alerts")
            .whereEqualTo("senderUid", userId)
            .snapshots()
            .map { snap ->
                snap.toObjects(SosAlert::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedByDescending { it.createdAt?.seconds ?: 0L }
            }
            .catch { error -> logFlowError(error, OperationType.LIST, "sos_alerts(sent)", userId) }

    fun observeIncomingSosAlerts(userId: String): Flow<List<SosAlert>> =
        db.collection("sos_alerts")
            .whereArrayContains("recipientUids", userId)
            .snapshots()
            .map { snap ->
                snap.toObjects(SosAlert::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedByDescending { it.createdAt?.seconds ?: 0L }
            }
            .catch { error -> logFlowError(error, OperationType.LIST, "sos_alerts(incoming)", userId) }

    fun observeCheckIns(userId: String): Flow<List<CheckInEntry>> =
        db.collection("users").document(userId).collection("check_ins")
            .snapshots()
            .map { snap ->
                snap.toObjects(CheckInEntry::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedByDescending { it.createdAt?.seconds ?: 0L }
            }
            .catch { error -> logFlowError(error, OperationType.LIST, "users/$userId/check_ins", userId) }

    suspend fun lookupUserByPublicCode(rawCode: String): Result<DirectoryEntry?> {
        val code = rawCode.trim().uppercase()
        if (!code.matches(Regex("^[A-Z0-9_\\-]{4,32}$"))) {
            return Result.failure(IllegalArgumentException("Invalid Waypoint ID format"))
        }
        val path = "user_directory/$code"
        return try {
            requireUserId()
            val snap = db.collection("user_directory").document(code).get().await()
            val entry = if (snap.exists()) {
                snap.toObject(DirectoryEntry::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            } else null
            Result.success(entry)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }

    suspend fun sendFriendRequest(myProfile: UserProfile, target: DirectoryEntry): Result<Unit> {
        val path = "friend_requests/${myProfile.userId}_${target.userId}"
        return try {
            val uid = requireUserId()
            check(uid == myProfile.userId)
            require(target.userId != uid) { "You cannot add yourself as a friend." }
            val reqId = "${uid}_${target.userId}"
            val reqRef = db.collection("friend_requests").document(reqId)
            val existingReqs = db.collection("friend_requests")
                .whereArrayContains("participants", uid)
                .get()
                .await()
            val alreadyExists = existingReqs.documents.any { doc ->
                val from = doc.getString("fromUid")
                val to = doc.getString("toUid")
                (from == uid && to == target.userId) || (from == target.userId && to == uid)
            }
            if (alreadyExists) {
                return Result.failure(IllegalStateException("A connection or request already exists with ${target.displayName}."))
            }
            val payload = mapOf(
                "fromUid" to uid,
                "fromName" to myProfile.displayName.take(80),
                "fromPhotoUrl" to myProfile.photoUrl?.take(500),
                "fromCode" to myProfile.publicCode,
                "toUid" to target.userId,
                "toName" to target.displayName.take(80),
                "toPhotoUrl" to target.photoUrl?.take(500),
                "toCode" to target.publicCode,
                "status" to FriendRequestStatus.PENDING.name,
                "participants" to listOf(uid, target.userId),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            reqRef.set(payload).await()
            // Default peer permission: allow sharing until modified
            ensurePeerPermission(uid, target.userId, canSee = true, blocked = false)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun respondToFriendRequest(
        requestId: String,
        friendUid: String,
        status: FriendRequestStatus
    ): Result<Unit> {
        val path = "friend_requests/$requestId"
        return try {
            val uid = requireUserId()
            db.collection("friend_requests").document(requestId).update(
                mapOf(
                    "status" to status.name,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            if (status == FriendRequestStatus.ACCEPTED) {
                ensurePeerPermission(uid, friendUid, canSee = true, blocked = false)
            } else if (status == FriendRequestStatus.BLOCKED) {
                ensurePeerPermission(uid, friendUid, canSee = false, blocked = true)
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun removeFriendConnection(requestId: String, friendUid: String): Result<Unit> {
        val path = "friend_requests/$requestId"
        return try {
            val uid = requireUserId()
            db.collection("friend_requests").document(requestId).delete().await()
            db.collection("users").document(uid).collection("peer_permissions")
                .document(friendUid).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun ensurePeerPermission(
        userId: String,
        friendUid: String,
        canSee: Boolean,
        blocked: Boolean
    ): Result<Unit> {
        val path = "users/$userId/peer_permissions/$friendUid"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            val docRef = db.collection("users").document(uid)
                .collection("peer_permissions").document(friendUid)
            val snap = docRef.get().await()
            if (!snap.exists()) {
                docRef.set(
                    mapOf(
                        "friendUid" to friendUid,
                        "canSeeMyLocation" to canSee,
                        "blocked" to blocked,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.update(
                    mapOf(
                        "canSeeMyLocation" to canSee,
                        "blocked" to blocked,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun updateSharingSettings(
        sharingMode: SharingMode,
        sharingUntilMs: Long?,
        batterySharingEnabled: Boolean,
        historyRetentionDays: Int,
        checkInIntervalMinutes: Int,
        lastCheckInAtMs: Long? = null
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid"
        return try {
            val updates = mutableMapOf<String, Any>(
                "sharingMode" to sharingMode.name,
                "batterySharingEnabled" to batterySharingEnabled,
                "historyRetentionDays" to historyRetentionDays.toLong().coerceIn(1L, 365L),
                "checkInIntervalMinutes" to checkInIntervalMinutes.toLong().coerceIn(0L, 1440L),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (sharingUntilMs != null && sharingUntilMs > 0L) {
                updates["sharingUntilMs"] = sharingUntilMs
            }
            if (lastCheckInAtMs != null && lastCheckInAtMs > 0L) {
                updates["lastCheckInAtMs"] = lastCheckInAtMs
            }
            db.collection("users").document(uid).update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun syncLiveLocation(
        userId: String,
        displayName: String,
        photoUrl: String?,
        publicCode: String,
        latitude: Double,
        longitude: Double,
        accuracyMeters: Double,
        speedMps: Double,
        bearingDeg: Double,
        sharingMode: SharingMode,
        sharingUntilMs: Long?,
        batteryPercent: Int,
        batteryLow: Boolean,
        batterySharingEnabled: Boolean,
        gpsAvailable: Boolean,
        online: Boolean,
        locationCapturedAtMs: Long,
        allowedViewerUids: List<String>
    ): Result<Unit> {
        val path = "live_locations/$userId"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            val effectiveViewers = if (sharingMode == SharingMode.OFF) {
                emptyList()
            } else {
                allowedViewerUids.distinct().take(50)
            }
            val safeBattery = if (batterySharingEnabled) batteryPercent.coerceIn(-1, 100).toLong() else -1L
            val safeBatteryLow = if (batterySharingEnabled) batteryLow else false
            val docRef = db.collection("live_locations").document(uid)
            val snap = docRef.get().await()
            val nowMs = System.currentTimeMillis()
            val baseMap = mutableMapOf<String, Any?>(
                "userId" to uid,
                "displayName" to displayName.take(80).ifBlank { "Waypoint User" },
                "photoUrl" to photoUrl?.take(500),
                "publicCode" to publicCode.ifBlank { generateDeterministicPublicCode(uid) },
                "latitude" to latitude.coerceIn(-90.0, 90.0),
                "longitude" to longitude.coerceIn(-180.0, 180.0),
                "accuracyMeters" to accuracyMeters.coerceIn(0.0, 100000.0),
                "speedMps" to speedMps.coerceIn(0.0, 1000.0),
                "bearingDeg" to ((bearingDeg % 360.0) + 360.0) % 360.0,
                "sharingMode" to sharingMode.name,
                "sharingUntilMs" to sharingUntilMs?.takeIf { it > 0L },
                "batteryPercent" to safeBattery,
                "batteryLow" to safeBatteryLow,
                "batterySharingEnabled" to batterySharingEnabled,
                "gpsAvailable" to gpsAvailable,
                "online" to online,
                "locationCapturedAtMs" to locationCapturedAtMs.coerceAtLeast(0L),
                "lastSyncedAtMs" to nowMs,
                "allowedViewerUids" to effectiveViewers,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (!snap.exists()) {
                baseMap["createdAt"] = FieldValue.serverTimestamp()
                docRef.set(baseMap.filterValues { it != null }).await()
            } else {
                baseMap.remove("userId")
                docRef.update(baseMap.filterValues { it != null }).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun updateLiveLocationViewersOnly(
        userId: String,
        sharingMode: SharingMode,
        allowedViewerUids: List<String>
    ): Result<Unit> {
        val path = "live_locations/$userId"
        return try {
            val uid = requireUserId()
            check(uid == userId)
            val docRef = db.collection("live_locations").document(uid)
            val snap = docRef.get().await()
            if (snap.exists()) {
                val effective = if (sharingMode == SharingMode.OFF) emptyList() else allowedViewerUids.distinct().take(50)
                docRef.update(
                    mapOf(
                        "sharingMode" to sharingMode.name,
                        "allowedViewerUids" to effective,
                        "lastSyncedAtMs" to System.currentTimeMillis(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun createGroup(name: String, description: String?, memberUids: List<String>): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val docRef = db.collection("groups").document()
        return try {
            require(name.trim().length in 1..60) { "Group name must be 1-60 characters." }
            val members = (listOf(uid) + memberUids).distinct().take(50)
            val payload = mapOf(
                "ownerId" to uid,
                "name" to name.trim().take(60),
                "description" to description?.trim()?.takeIf { it.isNotBlank() }?.take(200),
                "memberUids" to members,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun deleteGroup(groupId: String): Result<Unit> {
        val path = "groups/$groupId"
        return try {
            requireUserId()
            db.collection("groups").document(groupId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun addEmergencyContact(
        name: String,
        phone: String,
        friendUid: String?,
        relationship: String?
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val docRef = db.collection("users").document(uid).collection("emergency_contacts").document()
        return try {
            require(name.trim().isNotEmpty()) { "Contact name is required." }
            val payload = mapOf(
                "name" to name.trim().take(80),
                "phone" to phone.trim().take(40),
                "friendUid" to friendUid?.takeIf { it.isNotBlank() }?.take(128),
                "relationship" to relationship?.trim()?.takeIf { it.isNotBlank() }?.take(40),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun deleteEmergencyContact(contactId: String): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid/emergency_contacts/$contactId"
        return try {
            db.collection("users").document(uid).collection("emergency_contacts")
                .document(contactId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun sendSosAlert(
        alertId: String,
        senderName: String,
        senderCode: String,
        recipientUids: List<String>,
        latitude: Double,
        longitude: Double,
        accuracyMeters: Double,
        hasGpsFix: Boolean,
        mapUrl: String,
        message: String
    ): Result<Unit> {
        val path = "sos_alerts/$alertId"
        return try {
            val uid = requireUserId()
            val payload = mapOf(
                "senderUid" to uid,
                "senderName" to senderName.take(80).ifBlank { "Waypoint User" },
                "senderCode" to senderCode.ifBlank { generateDeterministicPublicCode(uid) },
                "recipientUids" to recipientUids.distinct().take(20),
                "latitude" to latitude.coerceIn(-90.0, 90.0),
                "longitude" to longitude.coerceIn(-180.0, 180.0),
                "accuracyMeters" to accuracyMeters.coerceIn(0.0, 100000.0),
                "hasGpsFix" to hasGpsFix,
                "mapUrl" to mapUrl.take(300),
                "message" to message.take(300).ifBlank { "Emergency SOS triggered" },
                "status" to SosStatus.ACTIVE.name,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("sos_alerts").document(alertId).set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateSosStatus(alertId: String, status: SosStatus): Result<Unit> {
        val path = "sos_alerts/$alertId"
        return try {
            requireUserId()
            db.collection("sos_alerts").document(alertId).update(
                mapOf(
                    "status" to status.name,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun logCheckIn(
        status: CheckInStatus,
        note: String?,
        latitude: Double?,
        longitude: Double?
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val docRef = db.collection("users").document(uid).collection("check_ins").document()
        return try {
            val payload = mapOf(
                "status" to status.name,
                "note" to note?.trim()?.takeIf { it.isNotBlank() }?.take(240),
                "latitude" to latitude?.coerceIn(-90.0, 90.0),
                "longitude" to longitude?.coerceIn(-180.0, 180.0),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            docRef.set(payload).await()
            db.collection("users").document(uid).update(
                mapOf(
                    "lastCheckInAtMs" to System.currentTimeMillis(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docRef.path)
            Result.failure(e)
        }
    }

    suspend fun deleteAccountAndData(userId: String, publicCode: String): Result<Unit> {
        return try {
            val uid = requireUserId()
            check(uid == userId)
            val userDoc = db.collection("users").document(uid)

            // Delete subcollections owned by user
            for (sub in listOf("peer_permissions", "emergency_contacts", "check_ins", "location_history")) {
                val docs = userDoc.collection(sub).get().await()
                docs.documents.forEach { it.reference.delete().await() }
            }

            // Delete live location and directory entry
            db.collection("live_locations").document(uid).delete().await()
            if (publicCode.isNotBlank()) {
                db.collection("user_directory").document(publicCode).delete().await()
            }

            // Delete friend requests involving user
            val reqs = db.collection("friend_requests")
                .whereArrayContains("participants", uid).get().await()
            reqs.documents.forEach { it.reference.delete().await() }

            // Delete groups owned by user
            val groups = db.collection("groups").whereArrayContains("memberUids", uid).get().await()
            groups.documents.forEach { doc ->
                if (doc.getString("ownerId") == uid) {
                    doc.reference.delete().await()
                }
            }

            // Delete SOS alerts created by user
            val alerts = db.collection("sos_alerts").whereEqualTo("senderUid", uid).get().await()
            alerts.documents.forEach { it.reference.delete().await() }

            // Delete user root doc
            userDoc.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, "users/$userId")
            Result.failure(e)
        }
    }

    private fun logFlowError(error: Throwable, op: OperationType, path: String, expectedUid: String) {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth.currentUser?.uid == expectedUid) {
            handleFirestoreError(exceptionToLog, op, path)
        }
        throw error
    }
}
