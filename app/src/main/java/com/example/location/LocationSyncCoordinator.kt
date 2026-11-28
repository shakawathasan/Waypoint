package com.example.location

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.example.data.local.LocationHistoryEntity
import com.example.data.local.PendingLocationSyncEntity
import com.example.data.local.PendingSosEntity
import com.example.data.local.PreferencesManager
import com.example.data.local.WaypointDatabase
import com.example.data.model.FriendRequestStatus
import com.example.data.model.SharingMode
import com.example.data.remote.WaypointRepository
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import com.google.firebase.firestore.FirebaseFirestore
import com.example.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

class LocationSyncCoordinator(private val context: Context) {
    private val appContext = context.applicationContext
    private val db = WaypointDatabase.getInstance(appContext)
    private val historyDao = db.locationHistoryDao()
    private val syncDao = db.syncQueueDao()
    private val prefs = PreferencesManager(appContext)
    private val repository = WaypointRepository(appContext)
    private val firestore = FirebaseFirestore.getInstance(appContext.getString(R.string.firestore_database_id))
    private val syncMutex = Mutex()

    suspend fun recordAndAttemptSync(
        userId: String,
        latitude: Double,
        longitude: Double,
        accuracyMeters: Float,
        speedMps: Float,
        bearingDeg: Float,
        capturedAtMs: Long,
        saveToHistory: Boolean = true
    ) {
        if (userId.isBlank()) return
        val prefsSnapshot = prefs.getSnapshot()

        // Check temporary sharing expiration
        if (prefsSnapshot.sharingMode == SharingMode.TEMPORARY &&
            prefsSnapshot.sharingUntilMs > 0L &&
            capturedAtMs >= prefsSnapshot.sharingUntilMs
        ) {
            prefs.setSharingState(SharingMode.OFF, 0L)
            prefs.setBackgroundTrackingEnabled(false)
            repository.updateSharingSettings(
                sharingMode = SharingMode.OFF,
                sharingUntilMs = null,
                batterySharingEnabled = prefsSnapshot.batterySharingEnabled,
                historyRetentionDays = prefsSnapshot.historyRetentionDays,
                checkInIntervalMinutes = prefsSnapshot.checkInIntervalMinutes
            )
            repository.updateLiveLocationViewersOnly(userId, SharingMode.OFF, emptyList())
            return
        }

        // Deduplicate & store private location history locally
        if (saveToHistory) {
            val latest = historyDao.getLatestPoint(userId)
            val isDuplicate = latest != null &&
                (capturedAtMs - latest.capturedAtMs) < 5_000L &&
                DeviceStatusHelper.haversineMeters(
                    latest.latitude, latest.longitude, latitude, longitude
                ) < 3.0
            if (!isDuplicate) {
                val dayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(capturedAtMs))
                historyDao.insertPoint(
                    LocationHistoryEntity(
                        userId = userId,
                        latitude = latitude,
                        longitude = longitude,
                        accuracyMeters = accuracyMeters,
                        speedMps = speedMps,
                        bearingDeg = bearingDeg,
                        capturedAtMs = capturedAtMs,
                        dayKey = dayKey
                    )
                )
            }
            val cutoffMs = System.currentTimeMillis() - prefsSnapshot.historyRetentionDays * 86_400_000L
            historyDao.deleteOlderThan(userId, cutoffMs)
        }

        // Only enqueue live location sync if sharing is CONTINUOUS or TEMPORARY
        if (prefsSnapshot.sharingMode == SharingMode.CONTINUOUS ||
            prefsSnapshot.sharingMode == SharingMode.TEMPORARY
        ) {
            val telemetry = DeviceStatusHelper.captureTelemetry(appContext)
            syncDao.enqueueLocation(
                PendingLocationSyncEntity(
                    userId = userId,
                    latitude = latitude,
                    longitude = longitude,
                    accuracyMeters = accuracyMeters,
                    speedMps = speedMps,
                    bearingDeg = bearingDeg,
                    batteryPercent = telemetry.batteryPercent,
                    batteryLow = telemetry.isBatteryLow,
                    gpsAvailable = telemetry.isGpsAvailable,
                    capturedAtMs = capturedAtMs
                )
            )
            flushPendingSync()
        }
    }

    suspend fun enqueueAndSendSos(sosEntity: PendingSosEntity): Result<Unit> {
        syncDao.upsertSos(sosEntity)
        val flushResult = flushSingleSos(sosEntity)
        if (flushResult.isFailure) {
            scheduleBackgroundSync()
        }
        return flushResult
    }

    suspend fun flushPendingSync(): Boolean = syncMutex.withLock {
        val currentUser = Firebase.auth.currentUser ?: return@withLock false
        val uid = currentUser.uid
        val telemetry = DeviceStatusHelper.captureTelemetry(appContext)
        if (!telemetry.isOnline) {
            scheduleBackgroundSync()
            return@withLock false
        }

        var allSucceeded = true
        val prefsSnapshot = prefs.getSnapshot()

        // 1. Flush pending SOS alerts first (highest priority)
        val pendingSos = syncDao.getUnsentSos(uid)
        for (sos in pendingSos) {
            val res = flushSingleSos(sos)
            if (res.isFailure) allSucceeded = false
        }

        // 2. Flush pending live locations (send latest point to live_locations/{uid})
        val pendingLocations = syncDao.getPendingLocations(uid)
        if (pendingLocations.isNotEmpty()) {
            val latestLoc = pendingLocations.last()
            val allowedViewers = resolveAllowedViewerUids(uid)
            val displayName = prefsSnapshot.activeUserName.ifBlank {
                currentUser.displayName ?: "Waypoint User"
            }
            val publicCode = prefsSnapshot.activeUserCode.ifBlank {
                repository.generateDeterministicPublicCode(uid)
            }
            val photoUrl = prefsSnapshot.activeUserPhotoUrl.takeIf { it.isNotBlank() }
                ?: currentUser.photoUrl?.toString()

            val result = repository.syncLiveLocation(
                userId = uid,
                displayName = displayName,
                photoUrl = photoUrl,
                publicCode = publicCode,
                latitude = latestLoc.latitude,
                longitude = latestLoc.longitude,
                accuracyMeters = latestLoc.accuracyMeters.toDouble(),
                speedMps = latestLoc.speedMps.toDouble(),
                bearingDeg = latestLoc.bearingDeg.toDouble(),
                sharingMode = prefsSnapshot.sharingMode,
                sharingUntilMs = prefsSnapshot.sharingUntilMs.takeIf { it > 0L },
                batteryPercent = telemetry.batteryPercent,
                batteryLow = telemetry.isBatteryLow,
                batterySharingEnabled = prefsSnapshot.batterySharingEnabled,
                gpsAvailable = telemetry.isGpsAvailable,
                online = true,
                locationCapturedAtMs = latestLoc.capturedAtMs,
                allowedViewerUids = allowedViewers
            )

            if (result.isSuccess) {
                syncDao.deleteSyncedLocations(pendingLocations.map { it.id })
                prefs.updateLastSuccessfulSync(System.currentTimeMillis())
            } else {
                pendingLocations.forEach { syncDao.incrementRetry(it.id) }
                allSucceeded = false
            }
        }

        if (!allSucceeded) {
            scheduleBackgroundSync()
        }
        return@withLock allSucceeded
    }

    private suspend fun flushSingleSos(sos: PendingSosEntity): Result<Unit> {
        val currentUser = Firebase.auth.currentUser
            ?: return Result.failure(IllegalStateException("Not authenticated"))
        if (currentUser.uid != sos.senderUid) {
            return Result.failure(IllegalStateException("User mismatch"))
        }
        syncDao.updateSosState(sos.alertId, "SENDING", null, null)
        val recipientUids = sos.recipientUidsCsv
            .split(",")
            .map { it.trim() }
            .filter { it.isNotBlank() }

        val result = repository.sendSosAlert(
            alertId = sos.alertId,
            senderName = sos.senderName,
            senderCode = sos.senderCode,
            recipientUids = recipientUids,
            latitude = sos.latitude,
            longitude = sos.longitude,
            accuracyMeters = sos.accuracyMeters.toDouble(),
            hasGpsFix = sos.hasGpsFix,
            mapUrl = sos.mapUrl,
            message = sos.message
        )
        return if (result.isSuccess) {
            val now = System.currentTimeMillis()
            syncDao.updateSosState(sos.alertId, "DELIVERED", now, null)
            prefs.updateLastSuccessfulSync(now)
            Result.success(Unit)
        } else {
            val errMsg = result.exceptionOrNull()?.localizedMessage ?: "Waiting for internet"
            syncDao.updateSosState(sos.alertId, "QUEUED_OFFLINE", null, errMsg)
            Result.failure(result.exceptionOrNull() ?: IllegalStateException(errMsg))
        }
    }

    private suspend fun resolveAllowedViewerUids(uid: String): List<String> {
        return try {
            val requestsSnap = firestore.collection("friend_requests")
                .whereArrayContains("participants", uid)
                .get()
                .await()
            val acceptedFriendUids = requestsSnap.documents.mapNotNull { doc ->
                val status = doc.getString("status")
                if (status != FriendRequestStatus.ACCEPTED.name) return@mapNotNull null
                val fromUid = doc.getString("fromUid") ?: return@mapNotNull null
                val toUid = doc.getString("toUid") ?: return@mapNotNull null
                if (fromUid == uid) toUid else fromUid
            }.toSet()

            if (acceptedFriendUids.isEmpty()) return emptyList()

            val permsSnap = firestore.collection("users").document(uid)
                .collection("peer_permissions")
                .get()
                .await()
            val blockedOrDisabled = mutableSetOf<String>()
            for (doc in permsSnap.documents) {
                val friendUid = doc.getString("friendUid") ?: doc.id
                val canSee = doc.getBoolean("canSeeMyLocation") ?: true
                val blocked = doc.getBoolean("blocked") ?: false
                if (!canSee || blocked) {
                    blockedOrDisabled.add(friendUid)
                }
            }
            acceptedFriendUids.filter { it !in blockedOrDisabled }.take(50)
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun scheduleBackgroundSync() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = OneTimeWorkRequestBuilder<LocationSyncWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(appContext).enqueueUniqueWork(
            "waypoint_pending_sync",
            ExistingWorkPolicy.REPLACE,
            request
        )
    }
}
