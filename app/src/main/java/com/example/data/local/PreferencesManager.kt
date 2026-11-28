package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.SharingMode
import com.example.ui.theme.ThemePreference
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.waypointDataStore: DataStore<Preferences> by preferencesDataStore(name = "waypoint_prefs")

data class LocalPrefsState(
    val themePreference: ThemePreference = ThemePreference.SYSTEM,
    val sharingMode: SharingMode = SharingMode.OFF,
    val sharingUntilMs: Long = 0L,
    val backgroundTrackingEnabled: Boolean = false,
    val batterySharingEnabled: Boolean = true,
    val historyRetentionDays: Int = 30,
    val checkInIntervalMinutes: Int = 0,
    val lastCheckInAtMs: Long = 0L,
    val lastSuccessfulSyncMs: Long = 0L,
    val activeUserId: String = "",
    val activeUserName: String = "",
    val activeUserCode: String = "",
    val activeUserPhotoUrl: String = ""
)

class PreferencesManager(private val context: Context) {
    private object Keys {
        val THEME = stringPreferencesKey("theme_preference")
        val SHARING_MODE = stringPreferencesKey("sharing_mode")
        val SHARING_UNTIL_MS = longPreferencesKey("sharing_until_ms")
        val BG_TRACKING = booleanPreferencesKey("background_tracking_enabled")
        val BATTERY_SHARING = booleanPreferencesKey("battery_sharing_enabled")
        val RETENTION_DAYS = intPreferencesKey("history_retention_days")
        val CHECKIN_INTERVAL = intPreferencesKey("checkin_interval_minutes")
        val LAST_CHECKIN_MS = longPreferencesKey("last_checkin_at_ms")
        val LAST_SYNC_MS = longPreferencesKey("last_successful_sync_ms")
        val ACTIVE_UID = stringPreferencesKey("active_user_id")
        val ACTIVE_NAME = stringPreferencesKey("active_user_name")
        val ACTIVE_CODE = stringPreferencesKey("active_user_code")
        val ACTIVE_PHOTO = stringPreferencesKey("active_user_photo")
    }

    val prefsFlow: Flow<LocalPrefsState> = context.waypointDataStore.data.map { prefs ->
        LocalPrefsState(
            themePreference = ThemePreference.entries.firstOrNull {
                it.name == prefs[Keys.THEME]
            } ?: ThemePreference.SYSTEM,
            sharingMode = SharingMode.fromRaw(prefs[Keys.SHARING_MODE]),
            sharingUntilMs = prefs[Keys.SHARING_UNTIL_MS] ?: 0L,
            backgroundTrackingEnabled = prefs[Keys.BG_TRACKING] ?: false,
            batterySharingEnabled = prefs[Keys.BATTERY_SHARING] ?: true,
            historyRetentionDays = prefs[Keys.RETENTION_DAYS] ?: 30,
            checkInIntervalMinutes = prefs[Keys.CHECKIN_INTERVAL] ?: 0,
            lastCheckInAtMs = prefs[Keys.LAST_CHECKIN_MS] ?: 0L,
            lastSuccessfulSyncMs = prefs[Keys.LAST_SYNC_MS] ?: 0L,
            activeUserId = prefs[Keys.ACTIVE_UID] ?: "",
            activeUserName = prefs[Keys.ACTIVE_NAME] ?: "",
            activeUserCode = prefs[Keys.ACTIVE_CODE] ?: "",
            activeUserPhotoUrl = prefs[Keys.ACTIVE_PHOTO] ?: ""
        )
    }

    suspend fun getSnapshot(): LocalPrefsState = prefsFlow.first()

    suspend fun setThemePreference(pref: ThemePreference) {
        context.waypointDataStore.edit { it[Keys.THEME] = pref.name }
    }

    suspend fun setSharingState(mode: SharingMode, untilMs: Long = 0L) {
        context.waypointDataStore.edit {
            it[Keys.SHARING_MODE] = mode.name
            it[Keys.SHARING_UNTIL_MS] = untilMs
        }
    }

    suspend fun setBackgroundTrackingEnabled(enabled: Boolean) {
        context.waypointDataStore.edit { it[Keys.BG_TRACKING] = enabled }
    }

    suspend fun setBatterySharingEnabled(enabled: Boolean) {
        context.waypointDataStore.edit { it[Keys.BATTERY_SHARING] = enabled }
    }

    suspend fun setHistoryRetentionDays(days: Int) {
        context.waypointDataStore.edit { it[Keys.RETENTION_DAYS] = days.coerceIn(1, 365) }
    }

    suspend fun setCheckInConfig(intervalMinutes: Int, lastCheckInMs: Long? = null) {
        context.waypointDataStore.edit {
            it[Keys.CHECKIN_INTERVAL] = intervalMinutes
            if (lastCheckInMs != null) it[Keys.LAST_CHECKIN_MS] = lastCheckInMs
        }
    }

    suspend fun updateLastSuccessfulSync(syncMs: Long) {
        context.waypointDataStore.edit { it[Keys.LAST_SYNC_MS] = syncMs }
    }

    suspend fun setActiveIdentity(uid: String, name: String, code: String, photoUrl: String?) {
        context.waypointDataStore.edit {
            it[Keys.ACTIVE_UID] = uid
            it[Keys.ACTIVE_NAME] = name
            it[Keys.ACTIVE_CODE] = code
            it[Keys.ACTIVE_PHOTO] = photoUrl ?: ""
        }
    }

    suspend fun clearSessionState() {
        context.waypointDataStore.edit {
            it[Keys.BG_TRACKING] = false
            it[Keys.SHARING_MODE] = SharingMode.OFF.name
            it[Keys.SHARING_UNTIL_MS] = 0L
            it[Keys.ACTIVE_UID] = ""
            it[Keys.ACTIVE_NAME] = ""
            it[Keys.ACTIVE_CODE] = ""
            it[Keys.ACTIVE_PHOTO] = ""
        }
    }
}
