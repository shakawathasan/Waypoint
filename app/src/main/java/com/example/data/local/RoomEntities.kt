package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "location_history_points",
    indices = [Index(value = ["userId", "capturedAtMs"], unique = true)]
)
data class LocationHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val userId: String,
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val speedMps: Float,
    val bearingDeg: Float,
    val capturedAtMs: Long,
    val dayKey: String, // YYYY-MM-DD local date for instant date filtering
    val placeLabel: String? = null
)

@Entity(
    tableName = "pending_location_sync",
    indices = [Index(value = ["userId", "capturedAtMs"], unique = true)]
)
data class PendingLocationSyncEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val userId: String,
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val speedMps: Float,
    val bearingDeg: Float,
    val batteryPercent: Int,
    val batteryLow: Boolean,
    val gpsAvailable: Boolean,
    val capturedAtMs: Long,
    val retryCount: Int = 0
)

@Entity(tableName = "pending_sos_queue")
data class PendingSosEntity(
    @PrimaryKey val alertId: String,
    val senderUid: String,
    val senderName: String,
    val senderCode: String,
    val recipientUidsCsv: String,
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val hasGpsFix: Boolean,
    val mapUrl: String,
    val message: String,
    val deliveryState: String, // "QUEUED_OFFLINE", "SENDING", "DELIVERED", "CANCELLED", "FAILED"
    val createdAtMs: Long,
    val deliveredAtMs: Long? = null,
    val lastError: String? = null
)

@Entity(tableName = "cached_friend_locations")
data class CachedFriendLocationEntity(
    @PrimaryKey val friendUid: String,
    val ownerUid: String,
    val displayName: String,
    val photoUrl: String? = null,
    val publicCode: String,
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Double,
    val speedMps: Double,
    val bearingDeg: Double,
    val sharingMode: String,
    val batteryPercent: Int,
    val batteryLow: Boolean,
    val batterySharingEnabled: Boolean,
    val gpsAvailable: Boolean,
    val online: Boolean,
    val locationCapturedAtMs: Long,
    val lastSyncedAtMs: Long
)

@Entity(tableName = "offline_map_regions")
data class OfflineMapRegionMetaEntity(
    @PrimaryKey val regionId: Long,
    val name: String,
    val styleUrl: String,
    val north: Double,
    val south: Double,
    val east: Double,
    val west: Double,
    val minZoom: Double,
    val maxZoom: Double,
    val completedResources: Long,
    val requiredResources: Long,
    val sizeBytes: Long,
    val downloadState: String, // "DOWNLOADING", "COMPLETE", "PAUSED", "ERROR"
    val createdAtMs: Long
)
