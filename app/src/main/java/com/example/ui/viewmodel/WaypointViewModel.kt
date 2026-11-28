package com.example.ui.viewmodel

import android.annotation.SuppressLint
import android.content.Context
import android.os.Looper
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.CachedFriendLocationEntity
import com.example.data.local.LocalPrefsState
import com.example.data.local.LocationHistoryEntity
import com.example.data.local.OfflineMapRegionMetaEntity
import com.example.data.local.PendingSosEntity
import com.example.data.local.PreferencesManager
import com.example.data.local.WaypointDatabase
import com.example.data.model.CheckInEntry
import com.example.data.model.CheckInStatus
import com.example.data.model.EmergencyContact
import com.example.data.model.FriendRequest
import com.example.data.model.FriendRequestStatus
import com.example.data.model.LiveLocation
import com.example.data.model.PeerPermission
import com.example.data.model.PrivateGroup
import com.example.data.model.SharingMode
import com.example.data.model.SosAlert
import com.example.data.model.SosStatus
import com.example.data.model.UiState
import com.example.data.model.UserProfile
import com.example.data.offline.OfflineMapManager
import com.example.data.remote.GeocodingRepository
import com.example.data.remote.PlaceSearchResult
import com.example.data.remote.WaypointRepository
import com.example.location.DeviceStatusHelper
import com.example.location.DeviceTelemetry
import com.example.location.LocationSyncCoordinator
import com.example.location.LocationTrackingService
import com.example.ui.theme.ThemePreference
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class CurrentFix(
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val accuracyMeters: Float = 0f,
    val speedMps: Float = 0f,
    val bearingDeg: Float = 0f,
    val capturedAtMs: Long = 0L,
    val hasFix: Boolean = false
)

data class ConnectedFriendUi(
    val requestId: String,
    val friendUid: String,
    val displayName: String,
    val photoUrl: String?,
    val publicCode: String,
    val canSeeMyLocation: Boolean,
    val blocked: Boolean,
    val liveLocation: LiveLocation?
)

class WaypointViewModel(
    private val appContext: Context,
    private val currentUserId: String,
    private val repository: WaypointRepository,
    private val localDb: WaypointDatabase,
    private val prefsManager: PreferencesManager,
    private val offlineMapManager: OfflineMapManager,
    private val geocodingRepository: GeocodingRepository,
    private val syncCoordinator: LocationSyncCoordinator
) : ViewModel() {

    private companion object {
        const val TAG = "WaypointVM"
        const val STOP_TIMEOUT_MS = 5000L
    }

    private val fusedLocationClient: FusedLocationProviderClient =
        LocationServices.getFusedLocationProviderClient(appContext)
    private var foregroundCallback: LocationCallback? = null

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events = _events.asSharedFlow()

    private val _myFix = MutableStateFlow(CurrentFix())
    val myFix: StateFlow<CurrentFix> = _myFix.asStateFlow()

    private val _telemetry = MutableStateFlow(DeviceStatusHelper.captureTelemetry(appContext))
    val telemetry: StateFlow<DeviceTelemetry> = _telemetry.asStateFlow()

    private val _selectedHistoryDay = MutableStateFlow(
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    )
    val selectedHistoryDay: StateFlow<String> = _selectedHistoryDay.asStateFlow()

    private val _placeSearchResults = MutableStateFlow<List<PlaceSearchResult>>(emptyList())
    val placeSearchResults: StateFlow<List<PlaceSearchResult>> = _placeSearchResults.asStateFlow()

    private val _isSearchingPlaces = MutableStateFlow(false)
    val isSearchingPlaces: StateFlow<Boolean> = _isSearchingPlaces.asStateFlow()

    private val _sosCountdownSeconds = MutableStateFlow<Int?>(null)
    val sosCountdownSeconds: StateFlow<Int?> = _sosCountdownSeconds.asStateFlow()
    private var sosCountdownJob: Job? = null
    private var pendingSosMessage: String = "Emergency SOS triggered from Waypoint"

    val localPrefs: StateFlow<LocalPrefsState> = prefsManager.prefsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), LocalPrefsState())

    val pendingSyncCount: StateFlow<Int> = localDb.syncQueueDao()
        .observePendingLocationCount(currentUserId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), 0)

    val pendingSosQueue: StateFlow<List<PendingSosEntity>> = localDb.syncQueueDao()
        .observePendingSos(currentUserId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    val offlineRegions: StateFlow<List<OfflineMapRegionMetaEntity>> = offlineMapManager.regions
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    val historyDays: StateFlow<List<String>> = localDb.locationHistoryDao()
        .observeAvailableDays(currentUserId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    val allHistoryPoints: StateFlow<List<LocationHistoryEntity>> = localDb.locationHistoryDao()
        .observeAllHistory(currentUserId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    val userProfile: StateFlow<UiState<UserProfile?>> = repository.observeUserProfile(currentUserId)
        .map<UserProfile?, UiState<UserProfile?>> { UiState.Success(it) }
        .catch { err -> emit(unwrapError(err, "Failed to load profile")) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Loading)

    val friendRequests: StateFlow<List<FriendRequest>> = repository.observeFriendRequests(currentUserId)
        .catch { err -> handleStreamError(err) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    val peerPermissions: StateFlow<List<PeerPermission>> = repository.observePeerPermissions(currentUserId)
        .catch { err -> handleStreamError(err) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    private val remoteFriendsLocations: StateFlow<List<LiveLocation>> =
        repository.observeFriendsLiveLocations(currentUserId)
            .catch { err -> handleStreamError(err) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    private val cachedFriendsLocations: StateFlow<List<CachedFriendLocationEntity>> =
        localDb.cachedFriendDao().observeCachedFriends(currentUserId)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    val friendsLiveLocations: StateFlow<List<LiveLocation>> =
        combine(remoteFriendsLocations, cachedFriendsLocations, telemetry) { remote, cached, tel ->
            if (remote.isNotEmpty() && tel.isOnline) {
                remote
            } else if (remote.isNotEmpty()) {
                remote.map { it.copy(online = tel.isOnline) }
            } else {
                cached.map { c ->
                    LiveLocation(
                        id = c.friendUid,
                        userId = c.friendUid,
                        displayName = c.displayName,
                        photoUrl = c.photoUrl,
                        publicCode = c.publicCode,
                        latitude = c.latitude,
                        longitude = c.longitude,
                        accuracyMeters = c.accuracyMeters,
                        speedMps = c.speedMps,
                        bearingDeg = c.bearingDeg,
                        sharingMode = c.sharingMode,
                        batteryPercent = c.batteryPercent.toLong(),
                        batteryLow = c.batteryLow,
                        batterySharingEnabled = c.batterySharingEnabled,
                        gpsAvailable = c.gpsAvailable,
                        online = false, // Disconnected fallback
                        locationCapturedAtMs = c.locationCapturedAtMs,
                        lastSyncedAtMs = c.lastSyncedAtMs
                    )
                }
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    val connectedFriends: StateFlow<List<ConnectedFriendUi>> =
        combine(friendRequests, peerPermissions, friendsLiveLocations) { reqs, perms, locs ->
            val permMap = perms.associateBy { it.friendUid }
            val locMap = locs.associateBy { it.userId }
            reqs.filter { FriendRequestStatus.fromRaw(it.status) == FriendRequestStatus.ACCEPTED }
                .map { req ->
                    val isSender = req.fromUid == currentUserId
                    val friendUid = if (isSender) req.toUid else req.fromUid
                    val name = if (isSender) req.toName else req.fromName
                    val photo = if (isSender) req.toPhotoUrl else req.fromPhotoUrl
                    val code = if (isSender) req.toCode else req.fromCode
                    val perm = permMap[friendUid]
                    ConnectedFriendUi(
                        requestId = req.id,
                        friendUid = friendUid,
                        displayName = name,
                        photoUrl = photo,
                        publicCode = code,
                        canSeeMyLocation = perm?.canSeeMyLocation ?: true,
                        blocked = perm?.blocked ?: false,
                        liveLocation = locMap[friendUid]
                    )
                }
                .sortedBy { it.displayName.lowercase() }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    val groups: StateFlow<List<PrivateGroup>> = repository.observeGroups(currentUserId)
        .catch { err -> handleStreamError(err) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    val emergencyContacts: StateFlow<List<EmergencyContact>> = repository.observeEmergencyContacts(currentUserId)
        .catch { err -> handleStreamError(err) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    val sentSosAlerts: StateFlow<List<SosAlert>> = repository.observeSentSosAlerts(currentUserId)
        .catch { err -> handleStreamError(err) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    val incomingSosAlerts: StateFlow<List<SosAlert>> = repository.observeIncomingSosAlerts(currentUserId)
        .catch { err -> handleStreamError(err) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    val checkIns: StateFlow<List<CheckInEntry>> = repository.observeCheckIns(currentUserId)
        .catch { err -> handleStreamError(err) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    init {
        bootstrapUserProfile()
        offlineMapManager.syncRegionsFromNativeDb()
        startTelemetryPolling()
        cacheRemoteLocationsLocally()
        syncViewerListOnFriendChanges()
    }

    private fun syncViewerListOnFriendChanges() {
        viewModelScope.launch {
            connectedFriends
                .map { list -> list.filter { it.canSeeMyLocation && !it.blocked }.map { it.friendUid }.sorted() }
                .distinctUntilChanged()
                .collect { allowed ->
                    val mode = prefsManager.getSnapshot().sharingMode
                    if (mode == SharingMode.CONTINUOUS || mode == SharingMode.TEMPORARY) {
                        repository.updateLiveLocationViewersOnly(currentUserId, mode, allowed)
                    }
                }
        }
    }

    private fun bootstrapUserProfile() {
        viewModelScope.launch {
            val user = Firebase.auth.currentUser ?: return@launch
            val result = repository.ensureUserProfile(user)
            result.onSuccess { profile ->
                prefsManager.setActiveIdentity(
                    uid = profile.userId,
                    name = profile.displayName,
                    code = profile.publicCode,
                    photoUrl = profile.photoUrl
                )
                prefsManager.setSharingState(
                    SharingMode.fromRaw(profile.sharingMode),
                    profile.sharingUntilMs ?: 0L
                )
                prefsManager.setBatterySharingEnabled(profile.batterySharingEnabled)
                prefsManager.setHistoryRetentionDays(profile.historyRetentionDays.toInt())
                prefsManager.setCheckInConfig(
                    profile.checkInIntervalMinutes.toInt(),
                    profile.lastCheckInAtMs
                )
            }
            syncCoordinator.flushPendingSync()
        }
    }

    private fun startTelemetryPolling() {
        viewModelScope.launch {
            while (true) {
                _telemetry.value = DeviceStatusHelper.captureTelemetry(appContext)
                delay(5_000L)
            }
        }
    }

    private fun cacheRemoteLocationsLocally() {
        viewModelScope.launch {
            remoteFriendsLocations.collect { locs ->
                if (locs.isNotEmpty()) {
                    val entities = locs.map { l ->
                        CachedFriendLocationEntity(
                            friendUid = l.userId,
                            ownerUid = currentUserId,
                            displayName = l.displayName,
                            photoUrl = l.photoUrl,
                            publicCode = l.publicCode,
                            latitude = l.latitude,
                            longitude = l.longitude,
                            accuracyMeters = l.accuracyMeters,
                            speedMps = l.speedMps,
                            bearingDeg = l.bearingDeg,
                            sharingMode = l.sharingMode,
                            batteryPercent = l.batteryPercent.toInt(),
                            batteryLow = l.batteryLow,
                            batterySharingEnabled = l.batterySharingEnabled,
                            gpsAvailable = l.gpsAvailable,
                            online = l.online,
                            locationCapturedAtMs = l.locationCapturedAtMs,
                            lastSyncedAtMs = l.lastSyncedAtMs
                        )
                    }
                    localDb.cachedFriendDao().upsertAll(entities)
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun startForegroundLocationUpdates() {
        if (foregroundCallback != null) return
        val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 5_000L)
            .setMinUpdateIntervalMillis(2_500L)
            .build()
        val cb = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val loc = result.lastLocation ?: return
                val capturedMs = loc.time.takeIf { it > 0L } ?: System.currentTimeMillis()
                _myFix.value = CurrentFix(
                    latitude = loc.latitude,
                    longitude = loc.longitude,
                    accuracyMeters = loc.accuracy,
                    speedMps = loc.speed,
                    bearingDeg = loc.bearing,
                    capturedAtMs = capturedMs,
                    hasFix = true
                )
                viewModelScope.launch {
                    syncCoordinator.recordAndAttemptSync(
                        userId = currentUserId,
                        latitude = loc.latitude,
                        longitude = loc.longitude,
                        accuracyMeters = loc.accuracy,
                        speedMps = loc.speed,
                        bearingDeg = loc.bearing,
                        capturedAtMs = capturedMs,
                        saveToHistory = true
                    )
                }
            }
        }
        foregroundCallback = cb
        runCatching {
            fusedLocationClient.lastLocation.addOnSuccessListener { loc ->
                if (loc != null && !_myFix.value.hasFix) {
                    _myFix.value = CurrentFix(
                        latitude = loc.latitude,
                        longitude = loc.longitude,
                        accuracyMeters = loc.accuracy,
                        speedMps = loc.speed,
                        bearingDeg = loc.bearing,
                        capturedAtMs = loc.time.takeIf { it > 0L } ?: System.currentTimeMillis(),
                        hasFix = true
                    )
                }
            }
            fusedLocationClient.requestLocationUpdates(req, cb, Looper.getMainLooper())
        }.onFailure {
            Log.w(TAG, "Unable to start foreground location updates: ${it.message}")
        }
    }

    fun stopForegroundLocationUpdates() {
        foregroundCallback?.let { fusedLocationClient.removeLocationUpdates(it) }
        foregroundCallback = null
    }

    fun setThemePreference(pref: ThemePreference) {
        viewModelScope.launch { prefsManager.setThemePreference(pref) }
    }

    fun updateSharingMode(mode: SharingMode, durationMinutes: Int? = null, enableBackgroundService: Boolean = false) {
        viewModelScope.launch {
            val untilMs = if (mode == SharingMode.TEMPORARY && durationMinutes != null) {
                System.currentTimeMillis() + durationMinutes * 60_000L
            } else null

            prefsManager.setSharingState(mode, untilMs ?: 0L)
            val bgActive = enableBackgroundService && (mode == SharingMode.CONTINUOUS || mode == SharingMode.TEMPORARY)
            prefsManager.setBackgroundTrackingEnabled(bgActive)

            val prefs = prefsManager.getSnapshot()
            repository.updateSharingSettings(
                sharingMode = mode,
                sharingUntilMs = untilMs,
                batterySharingEnabled = prefs.batterySharingEnabled,
                historyRetentionDays = prefs.historyRetentionDays,
                checkInIntervalMinutes = prefs.checkInIntervalMinutes
            )

            if (bgActive) {
                LocationTrackingService.start(appContext)
            } else if (mode == SharingMode.OFF || mode == SharingMode.PAUSED) {
                LocationTrackingService.stop(appContext)
            }

            if (mode == SharingMode.OFF || mode == SharingMode.PAUSED) {
                val allowed = if (mode == SharingMode.OFF) emptyList() else computeAllowedViewerUids()
                repository.updateLiveLocationViewersOnly(currentUserId, mode, allowed)
            } else {
                val fix = _myFix.value
                if (fix.hasFix) {
                    syncCoordinator.recordAndAttemptSync(
                        userId = currentUserId,
                        latitude = fix.latitude,
                        longitude = fix.longitude,
                        accuracyMeters = fix.accuracyMeters,
                        speedMps = fix.speedMps,
                        bearingDeg = fix.bearingDeg,
                        capturedAtMs = System.currentTimeMillis(),
                        saveToHistory = false
                    )
                } else {
                    syncCoordinator.flushPendingSync()
                }
            }
            _events.tryEmit(
                when (mode) {
                    SharingMode.CONTINUOUS -> "Live location sharing enabled"
                    SharingMode.TEMPORARY -> "Temporary sharing active (${durationMinutes ?: 60} min)"
                    SharingMode.PAUSED -> "Location sharing paused"
                    SharingMode.OFF -> "Location sharing stopped"
                }
            )
        }
    }

    fun setBackgroundTracking(enabled: Boolean) {
        viewModelScope.launch {
            prefsManager.setBackgroundTrackingEnabled(enabled)
            if (enabled) {
                LocationTrackingService.start(appContext)
                _events.tryEmit("Background tracking service started")
            } else {
                LocationTrackingService.stop(appContext)
                _events.tryEmit("Background tracking service stopped")
            }
        }
    }

    fun setBatterySharing(enabled: Boolean) {
        viewModelScope.launch {
            prefsManager.setBatterySharingEnabled(enabled)
            val snap = prefsManager.getSnapshot()
            repository.updateSharingSettings(
                sharingMode = snap.sharingMode,
                sharingUntilMs = snap.sharingUntilMs.takeIf { it > 0L },
                batterySharingEnabled = enabled,
                historyRetentionDays = snap.historyRetentionDays,
                checkInIntervalMinutes = snap.checkInIntervalMinutes
            )
            syncCoordinator.flushPendingSync()
        }
    }

    fun triggerManualSync() {
        viewModelScope.launch {
            val ok = syncCoordinator.flushPendingSync()
            _events.tryEmit(
                if (ok) "Synchronized with cloud" else "Offline — pending updates queued locally"
            )
        }
    }

    fun addFriendByCode(rawCode: String) {
        viewModelScope.launch {
            val profile = (userProfile.value as? UiState.Success)?.data
            if (profile == null) {
                _events.tryEmit("Profile still loading, please retry")
                return@launch
            }
            val lookup = repository.lookupUserByPublicCode(rawCode)
            lookup.onFailure {
                _events.tryEmit(it.localizedMessage ?: "Invalid Waypoint ID")
                return@launch
            }
            val target = lookup.getOrNull()
            if (target == null) {
                _events.tryEmit("No Waypoint user found with code $rawCode")
                return@launch
            }
            val sendRes = repository.sendFriendRequest(profile, target)
            sendRes.onSuccess {
                _events.tryEmit("Connection request sent to ${target.displayName}")
            }.onFailure {
                _events.tryEmit(it.localizedMessage ?: "Could not send request")
            }
        }
    }

    fun respondToRequest(request: FriendRequest, status: FriendRequestStatus) {
        viewModelScope.launch {
            val friendUid = if (request.fromUid == currentUserId) request.toUid else request.fromUid
            repository.respondToFriendRequest(request.id, friendUid, status)
                .onSuccess {
                    syncCoordinator.flushPendingSync()
                    _events.tryEmit("Request ${status.name.lowercase()}")
                }
                .onFailure { _events.tryEmit(it.localizedMessage ?: "Action failed") }
        }
    }

    fun toggleFriendVisibility(friend: ConnectedFriendUi, canSee: Boolean) {
        viewModelScope.launch {
            repository.ensurePeerPermission(currentUserId, friend.friendUid, canSee, friend.blocked)
                .onSuccess {
                    val snap = prefsManager.getSnapshot()
                    val allowed = computeAllowedViewerUids()
                    repository.updateLiveLocationViewersOnly(currentUserId, snap.sharingMode, allowed)
                    _events.tryEmit(
                        if (canSee) "${friend.displayName} can now see your location"
                        else "Hidden your location from ${friend.displayName}"
                    )
                }
        }
    }

    fun blockOrRemoveFriend(friend: ConnectedFriendUi, block: Boolean) {
        viewModelScope.launch {
            if (block) {
                repository.respondToFriendRequest(friend.requestId, friend.friendUid, FriendRequestStatus.BLOCKED)
            } else {
                repository.removeFriendConnection(friend.requestId, friend.friendUid)
            }.onSuccess {
                val snap = prefsManager.getSnapshot()
                repository.updateLiveLocationViewersOnly(currentUserId, snap.sharingMode, computeAllowedViewerUids())
                _events.tryEmit(if (block) "Blocked ${friend.displayName}" else "Removed ${friend.displayName}")
            }
        }
    }

    fun createGroup(name: String, description: String?, memberUids: List<String>) {
        viewModelScope.launch {
            repository.createGroup(name, description, memberUids)
                .onSuccess { _events.tryEmit("Group \"$name\" created") }
                .onFailure { _events.tryEmit(it.localizedMessage ?: "Failed to create group") }
        }
    }

    fun deleteGroup(groupId: String) {
        viewModelScope.launch {
            repository.deleteGroup(groupId)
                .onSuccess { _events.tryEmit("Group deleted") }
        }
    }

    // --- Location History ---
    fun selectHistoryDay(dayKey: String) {
        _selectedHistoryDay.value = dayKey
    }

    fun deleteHistoryPoint(pointId: Long) {
        viewModelScope.launch {
            localDb.locationHistoryDao().deletePoint(currentUserId, pointId)
            _events.tryEmit("Location record deleted")
        }
    }

    fun clearAllHistory() {
        viewModelScope.launch {
            localDb.locationHistoryDao().clearAllForUser(currentUserId)
            _events.tryEmit("All personal location history cleared")
        }
    }

    fun setHistoryRetentionDays(days: Int) {
        viewModelScope.launch {
            prefsManager.setHistoryRetentionDays(days)
            val cutoff = System.currentTimeMillis() - days * 86_400_000L
            localDb.locationHistoryDao().deleteOlderThan(currentUserId, cutoff)
            val snap = prefsManager.getSnapshot()
            repository.updateSharingSettings(
                sharingMode = snap.sharingMode,
                sharingUntilMs = snap.sharingUntilMs.takeIf { it > 0L },
                batterySharingEnabled = snap.batterySharingEnabled,
                historyRetentionDays = days,
                checkInIntervalMinutes = snap.checkInIntervalMinutes
            )
            _events.tryEmit("History retention set to $days days")
        }
    }

    // --- Offline Maps ---
    fun searchPlaces(query: String) {
        viewModelScope.launch {
            _isSearchingPlaces.value = true
            geocodingRepository.searchPlaces(query)
                .onSuccess { _placeSearchResults.value = it }
                .onFailure { _events.tryEmit("Place search requires an internet connection") }
            _isSearchingPlaces.value = false
        }
    }

    fun downloadOfflineRegion(
        name: String,
        north: Double,
        south: Double,
        east: Double,
        west: Double,
        minZoom: Double,
        maxZoom: Double
    ) {
        offlineMapManager.downloadRegion(name, north, south, east, west, minZoom, maxZoom) { result ->
            result.onSuccess {
                _events.tryEmit("Downloading \"$name\" for offline use")
            }.onFailure {
                _events.tryEmit("Download failed: ${it.localizedMessage}")
            }
        }
    }

    fun renameOfflineRegion(regionId: Long, newName: String) {
        offlineMapManager.renameRegion(regionId, newName)
        _events.tryEmit("Renamed offline map")
    }

    fun deleteOfflineRegion(regionId: Long) {
        offlineMapManager.deleteRegion(regionId)
        _events.tryEmit("Deleted offline map")
    }

    // --- SOS & Safety Features ---
    fun startSosCountdown(customMessage: String = "Emergency SOS! Need immediate assistance.") {
        if (sosCountdownJob?.isActive == true) return
        pendingSosMessage = customMessage
        sosCountdownJob = viewModelScope.launch {
            for (sec in 5 downTo 1) {
                _sosCountdownSeconds.value = sec
                delay(1000L)
            }
            _sosCountdownSeconds.value = null
            dispatchSosAlert(pendingSosMessage)
        }
    }

    fun cancelSosCountdown() {
        sosCountdownJob?.cancel()
        sosCountdownJob = null
        _sosCountdownSeconds.value = null
        _events.tryEmit("SOS cancelled")
    }

    private suspend fun dispatchSosAlert(message: String) {
        val profile = (userProfile.value as? UiState.Success)?.data
        val snap = prefsManager.getSnapshot()
        val senderName = profile?.displayName ?: snap.activeUserName.ifBlank { "Waypoint User" }
        val senderCode = profile?.publicCode ?: snap.activeUserCode.ifBlank {
            repository.generateDeterministicPublicCode(currentUserId)
        }

        val currentFix = _myFix.value
        val lastHistory = localDb.locationHistoryDao().getLatestPoint(currentUserId)
        val hasFix = currentFix.hasFix || lastHistory != null
        val lat = if (currentFix.hasFix) currentFix.latitude else (lastHistory?.latitude ?: 0.0)
        val lng = if (currentFix.hasFix) currentFix.longitude else (lastHistory?.longitude ?: 0.0)
        val acc = if (currentFix.hasFix) currentFix.accuracyMeters else (lastHistory?.accuracyMeters ?: 0f)
        val mapUrl = if (hasFix) {
            "https://www.openstreetmap.org/?mlat=$lat&mlon=$lng#map=16/$lat/$lng"
        } else {
            ""
        }

        val contacts = emergencyContacts.value
        val recipientUids = contacts.mapNotNull { it.friendUid?.takeIf { uid -> uid.isNotBlank() } }
            .ifEmpty { connectedFriends.value.map { it.friendUid } }
            .distinct()
            .take(20)

        val alertId = "sos_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val sosEntity = PendingSosEntity(
            alertId = alertId,
            senderUid = currentUserId,
            senderName = senderName,
            senderCode = senderCode,
            recipientUidsCsv = recipientUids.joinToString(","),
            latitude = lat,
            longitude = lng,
            accuracyMeters = acc,
            hasGpsFix = hasFix,
            mapUrl = mapUrl,
            message = message,
            deliveryState = "SENDING",
            createdAtMs = System.currentTimeMillis()
        )
        val res = syncCoordinator.enqueueAndSendSos(sosEntity)
        if (res.isSuccess) {
            _events.tryEmit("SOS Alert DELIVERED to emergency contacts")
        } else {
            _events.tryEmit("No internet: SOS queued and will deliver automatically when online")
        }
    }

    fun cancelActiveSentSos(alertId: String) {
        viewModelScope.launch {
            repository.updateSosStatus(alertId, SosStatus.CANCELLED)
                .onSuccess {
                    localDb.syncQueueDao().updateSosState(alertId, "CANCELLED", null, null)
                    _events.tryEmit("SOS alert marked as cancelled")
                }
                .onFailure { _events.tryEmit("Could not update SOS status offline") }
        }
    }

    fun resolveActiveSentSos(alertId: String) {
        viewModelScope.launch {
            repository.updateSosStatus(alertId, SosStatus.RESOLVED)
                .onSuccess { _events.tryEmit("SOS alert marked as resolved") }
        }
    }

    fun addEmergencyContact(name: String, phone: String, friendUid: String?, relationship: String?) {
        viewModelScope.launch {
            repository.addEmergencyContact(name, phone, friendUid, relationship)
                .onSuccess { _events.tryEmit("Emergency contact saved") }
                .onFailure { _events.tryEmit(it.localizedMessage ?: "Failed to save contact") }
        }
    }

    fun deleteEmergencyContact(contactId: String) {
        viewModelScope.launch {
            repository.deleteEmergencyContact(contactId)
                .onSuccess { _events.tryEmit("Emergency contact removed") }
        }
    }

    fun setCheckInInterval(minutes: Int) {
        viewModelScope.launch {
            prefsManager.setCheckInConfig(minutes)
            val snap = prefsManager.getSnapshot()
            repository.updateSharingSettings(
                sharingMode = snap.sharingMode,
                sharingUntilMs = snap.sharingUntilMs.takeIf { it > 0L },
                batterySharingEnabled = snap.batterySharingEnabled,
                historyRetentionDays = snap.historyRetentionDays,
                checkInIntervalMinutes = minutes
            )
            _events.tryEmit(
                if (minutes == 0) "Safety check-in timer disabled"
                else "Safety check-in set to every $minutes min"
            )
        }
    }

    fun confirmSafeCheckIn(note: String? = null) {
        viewModelScope.launch {
            val fix = _myFix.value
            repository.logCheckIn(
                status = CheckInStatus.SAFE,
                note = note,
                latitude = fix.latitude.takeIf { fix.hasFix },
                longitude = fix.longitude.takeIf { fix.hasFix }
            ).onSuccess {
                prefsManager.setCheckInConfig(localPrefs.value.checkInIntervalMinutes, System.currentTimeMillis())
                _events.tryEmit("Safety check-in confirmed")
            }.onFailure {
                _events.tryEmit("Check-in requires internet connection")
            }
        }
    }

    fun deleteAccountAndLocalData(onDeleted: () -> Unit) {
        viewModelScope.launch {
            LocationTrackingService.stop(appContext)
            val code = (userProfile.value as? UiState.Success)?.data?.publicCode
                ?: localPrefs.value.activeUserCode
            val res = repository.deleteAccountAndData(currentUserId, code)
            if (res.isSuccess) {
                localDb.locationHistoryDao().clearAllForUser(currentUserId)
                localDb.syncQueueDao().clearLocationsForUser(currentUserId)
                localDb.syncQueueDao().clearSosForUser(currentUserId)
                localDb.cachedFriendDao().clearForOwner(currentUserId)
                prefsManager.clearSessionState()
                runCatching { Firebase.auth.currentUser?.delete() }
                onDeleted()
            } else {
                _events.tryEmit(res.exceptionOrNull()?.localizedMessage ?: "Failed to delete account")
            }
        }
    }

    private fun computeAllowedViewerUids(): List<String> {
        val perms = peerPermissions.value.associateBy { it.friendUid }
        return connectedFriends.value
            .filter { friend ->
                val p = perms[friend.friendUid]
                val canSee = p?.canSeeMyLocation ?: friend.canSeeMyLocation
                val blocked = p?.blocked ?: friend.blocked
                canSee && !blocked
            }
            .map { it.friendUid }
    }

    private fun <T> unwrapError(error: Throwable, fallback: String): UiState<T> {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val root = firestoreError ?: error
        return UiState.Error(root.localizedMessage ?: fallback)
    }

    private fun handleStreamError(error: Throwable) {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        Log.w(TAG, "Stream error", firestoreError ?: error)
    }

    override fun onCleared() {
        stopForegroundLocationUpdates()
        super.onCleared()
    }
}
