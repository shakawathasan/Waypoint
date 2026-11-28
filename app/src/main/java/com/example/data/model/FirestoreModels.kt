package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

enum class SharingMode {
    OFF,
    CONTINUOUS,
    TEMPORARY,
    PAUSED;

    companion object {
        fun fromRaw(raw: String?): SharingMode =
            entries.firstOrNull { it.name == raw } ?: OFF
    }
}

enum class FriendRequestStatus {
    PENDING,
    ACCEPTED,
    DECLINED,
    BLOCKED;

    companion object {
        fun fromRaw(raw: String?): FriendRequestStatus =
            entries.firstOrNull { it.name == raw } ?: PENDING
    }
}

enum class SosStatus {
    ACTIVE,
    CANCELLED,
    RESOLVED;

    companion object {
        fun fromRaw(raw: String?): SosStatus =
            entries.firstOrNull { it.name == raw } ?: ACTIVE
    }
}

enum class CheckInStatus {
    SAFE,
    MISSED,
    SOS_TRIGGERED;

    companion object {
        fun fromRaw(raw: String?): CheckInStatus =
            entries.firstOrNull { it.name == raw } ?: SAFE
    }
}

enum class LocationFreshness {
    LIVE,
    DELAYED,
    PAUSED,
    UNAVAILABLE
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val publicCode: String = "",
    val displayName: String = "",
    val photoUrl: String? = null,
    val email: String? = null,
    val sharingMode: String = SharingMode.OFF.name,
    val sharingUntilMs: Long? = null,
    val historyRetentionDays: Long = 30L,
    val checkInIntervalMinutes: Long = 0L,
    val lastCheckInAtMs: Long? = null,
    val batterySharingEnabled: Boolean = true,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class DirectoryEntry(
    @DocumentId val id: String = "",
    val userId: String = "",
    val publicCode: String = "",
    val displayName: String = "",
    val photoUrl: String? = null,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class PeerPermission(
    @DocumentId val id: String = "",
    val friendUid: String = "",
    val canSeeMyLocation: Boolean = true,
    val blocked: Boolean = false,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class EmergencyContact(
    @DocumentId val id: String = "",
    val name: String = "",
    val phone: String = "",
    val friendUid: String? = null,
    val relationship: String? = null,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CheckInEntry(
    @DocumentId val id: String = "",
    val status: String = CheckInStatus.SAFE.name,
    val note: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class FriendRequest(
    @DocumentId val id: String = "",
    val fromUid: String = "",
    val fromName: String = "",
    val fromPhotoUrl: String? = null,
    val fromCode: String = "",
    val toUid: String = "",
    val toName: String = "",
    val toPhotoUrl: String? = null,
    val toCode: String = "",
    val status: String = FriendRequestStatus.PENDING.name,
    val participants: List<String> = emptyList(),
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class LiveLocation(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val photoUrl: String? = null,
    val publicCode: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val accuracyMeters: Double = 0.0,
    val speedMps: Double = 0.0,
    val bearingDeg: Double = 0.0,
    val sharingMode: String = SharingMode.OFF.name,
    val sharingUntilMs: Long? = null,
    val batteryPercent: Long = -1L,
    val batteryLow: Boolean = false,
    val batterySharingEnabled: Boolean = true,
    val gpsAvailable: Boolean = false,
    val online: Boolean = false,
    val locationCapturedAtMs: Long = 0L,
    val lastSyncedAtMs: Long = 0L,
    val allowedViewerUids: List<String> = emptyList(),
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun freshness(nowMs: Long = System.currentTimeMillis()): LocationFreshness {
        if (SharingMode.fromRaw(sharingMode) == SharingMode.PAUSED) return LocationFreshness.PAUSED
        if (SharingMode.fromRaw(sharingMode) == SharingMode.OFF || locationCapturedAtMs <= 0L) {
            return LocationFreshness.UNAVAILABLE
        }
        val ageMs = (nowMs - locationCapturedAtMs).coerceAtLeast(0L)
        return when {
            !online || ageMs > 5 * 60 * 1000L -> LocationFreshness.DELAYED
            else -> LocationFreshness.LIVE
        }
    }
}

@Keep
@IgnoreExtraProperties
data class PrivateGroup(
    @DocumentId val id: String = "",
    val ownerId: String = "",
    val name: String = "",
    val description: String? = null,
    val memberUids: List<String> = emptyList(),
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class SosAlert(
    @DocumentId val id: String = "",
    val senderUid: String = "",
    val senderName: String = "",
    val senderCode: String = "",
    val recipientUids: List<String> = emptyList(),
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val accuracyMeters: Double = 0.0,
    val hasGpsFix: Boolean = false,
    val mapUrl: String = "",
    val message: String = "",
    val status: String = SosStatus.ACTIVE.name,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)
