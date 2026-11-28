package com.example.ui.navigation

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.data.local.PreferencesManager
import com.example.data.local.WaypointDatabase
import com.example.data.model.UiState
import com.example.data.offline.OfflineMapManager
import com.example.data.remote.GeocodingRepository
import com.example.data.remote.WaypointRepository
import com.example.location.LocationSyncCoordinator
import com.example.ui.auth.AuthScreen
import com.example.ui.auth.signOut
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.MapScreen
import com.example.ui.screens.OfflineMapsScreen
import com.example.ui.screens.PeopleScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.WaypointTheme
import com.example.ui.viewmodel.WaypointViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import kotlinx.serialization.Serializable

@Serializable
sealed interface WaypointRoute {
    @Serializable data object Map : WaypointRoute
    @Serializable data object People : WaypointRoute
    @Serializable data object History : WaypointRoute
    @Serializable data object OfflineMaps : WaypointRoute
    @Serializable data object Settings : WaypointRoute
}

private data class NavTab(
    val route: WaypointRoute,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val waypointTabs = listOf(
    NavTab(WaypointRoute.Map, "Map", Icons.Filled.Map, Icons.Outlined.Map, "nav_map"),
    NavTab(WaypointRoute.People, "People", Icons.Filled.People, Icons.Outlined.People, "nav_people"),
    NavTab(WaypointRoute.History, "History", Icons.Filled.History, Icons.Outlined.History, "nav_history"),
    NavTab(WaypointRoute.OfflineMaps, "Offline", Icons.Filled.CloudDownload, Icons.Outlined.CloudDownload, "nav_offline"),
    NavTab(WaypointRoute.Settings, "Settings", Icons.Filled.Settings, Icons.Outlined.Settings, "nav_settings")
)

@Composable
fun WaypointRoot() {
    val context = LocalContext.current
    val prefsManager = remember(context) { PreferencesManager(context.applicationContext) }
    val localPrefs by prefsManager.prefsFlow.collectAsStateWithLifecycle(initialValue = com.example.data.local.LocalPrefsState())

    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }
    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    WaypointTheme(themePreference = localPrefs.themePreference) {
        val user = currentUser
        if (user == null) {
            AuthScreen(
                onAuthSuccess = { currentUser = Firebase.auth.currentUser }
            )
        } else {
            val uid = user.uid
            key(uid) {
                AuthenticatedAppShell(currentUserId = uid)
            }
        }
    }
}

@Composable
private fun AuthenticatedAppShell(currentUserId: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: WaypointViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) as Application
                val localDb = WaypointDatabase.getInstance(app)
                val prefs = PreferencesManager(app)
                WaypointViewModel(
                    appContext = app,
                    currentUserId = currentUserId,
                    repository = WaypointRepository(app),
                    localDb = localDb,
                    prefsManager = prefs,
                    offlineMapManager = OfflineMapManager(app, localDb.offlineMapMetaDao()),
                    geocodingRepository = GeocodingRepository(),
                    syncCoordinator = LocationSyncCoordinator(app)
                )
            }
        }
    )

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDest = backStackEntry?.destination
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    val profileState by viewModel.userProfile.collectAsStateWithLifecycle()
    val userProfile = (profileState as? UiState.Success)?.data
    val myFix by viewModel.myFix.collectAsStateWithLifecycle()
    val telemetry by viewModel.telemetry.collectAsStateWithLifecycle()
    val localPrefs by viewModel.localPrefs.collectAsStateWithLifecycle()
    val pendingSyncCount by viewModel.pendingSyncCount.collectAsStateWithLifecycle()
    val friendsLive by viewModel.friendsLiveLocations.collectAsStateWithLifecycle()
    val connectedFriends by viewModel.connectedFriends.collectAsStateWithLifecycle()
    val friendRequests by viewModel.friendRequests.collectAsStateWithLifecycle()
    val groups by viewModel.groups.collectAsStateWithLifecycle()
    val emergencyContacts by viewModel.emergencyContacts.collectAsStateWithLifecycle()
    val sentSos by viewModel.sentSosAlerts.collectAsStateWithLifecycle()
    val incomingSos by viewModel.incomingSosAlerts.collectAsStateWithLifecycle()
    val pendingSosQueue by viewModel.pendingSosQueue.collectAsStateWithLifecycle()
    val checkIns by viewModel.checkIns.collectAsStateWithLifecycle()
    val historyPoints by viewModel.allHistoryPoints.collectAsStateWithLifecycle()
    val historyDays by viewModel.historyDays.collectAsStateWithLifecycle()
    val selectedHistoryDay by viewModel.selectedHistoryDay.collectAsStateWithLifecycle()
    val offlineRegions by viewModel.offlineRegions.collectAsStateWithLifecycle()
    val placeSearchResults by viewModel.placeSearchResults.collectAsStateWithLifecycle()
    val isSearchingPlaces by viewModel.isSearchingPlaces.collectAsStateWithLifecycle()
    val sosCountdownSeconds by viewModel.sosCountdownSeconds.collectAsStateWithLifecycle()

    val isWideScreen = LocalConfiguration.current.screenWidthDp >= 600

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (!isWideScreen) {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface
                ) {
                    waypointTabs.forEach { tab ->
                        val selected = currentDest?.hasRoute(tab.route::class) == true
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                navController.navigate(tab.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                Icon(
                                    imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                    contentDescription = tab.label
                                )
                            },
                            label = { Text(tab.label, maxLines = 1) },
                            modifier = Modifier.testTag(tab.testTag)
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (isWideScreen) {
                NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                    waypointTabs.forEach { tab ->
                        val selected = currentDest?.hasRoute(tab.route::class) == true
                        NavigationRailItem(
                            selected = selected,
                            onClick = {
                                navController.navigate(tab.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                Icon(
                                    imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                    contentDescription = tab.label
                                )
                            },
                            label = { Text(tab.label) },
                            modifier = Modifier.testTag(tab.testTag)
                        )
                    }
                }
            }

            Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                NavHost(
                    navController = navController,
                    startDestination = WaypointRoute.Map
                ) {
                    composable<WaypointRoute.Map> {
                        MapScreen(
                            myFix = myFix,
                            telemetry = telemetry,
                            localPrefs = localPrefs,
                            pendingSyncCount = pendingSyncCount,
                            friends = friendsLive,
                            incomingSosAlerts = incomingSos,
                            sentSosAlerts = sentSos,
                            pendingSosQueue = pendingSosQueue,
                            sosCountdownSeconds = sosCountdownSeconds,
                            onStartLocationUpdates = viewModel::startForegroundLocationUpdates,
                            onStopLocationUpdates = viewModel::stopForegroundLocationUpdates,
                            onUpdateSharingMode = viewModel::updateSharingMode,
                            onManualSync = viewModel::triggerManualSync,
                            onStartSosCountdown = { viewModel.startSosCountdown() },
                            onCancelSosCountdown = viewModel::cancelSosCountdown,
                            onCancelSentSos = viewModel::cancelActiveSentSos,
                            onResolveSentSos = viewModel::resolveActiveSentSos,
                            onConfirmCheckIn = { viewModel.confirmSafeCheckIn() }
                        )
                    }

                    composable<WaypointRoute.People> {
                        PeopleScreen(
                            currentUserId = currentUserId,
                            userProfile = userProfile,
                            myFix = myFix,
                            connectedFriends = connectedFriends,
                            friendRequests = friendRequests,
                            groups = groups,
                            onAddFriendByCode = viewModel::addFriendByCode,
                            onRespondToRequest = viewModel::respondToRequest,
                            onToggleFriendVisibility = viewModel::toggleFriendVisibility,
                            onBlockOrRemoveFriend = viewModel::blockOrRemoveFriend,
                            onCreateGroup = viewModel::createGroup,
                            onDeleteGroup = viewModel::deleteGroup
                        )
                    }

                    composable<WaypointRoute.History> {
                        HistoryScreen(
                            allHistoryPoints = historyPoints,
                            availableDays = historyDays,
                            selectedDay = selectedHistoryDay,
                            retentionDays = localPrefs.historyRetentionDays,
                            onSelectDay = viewModel::selectHistoryDay,
                            onDeletePoint = viewModel::deleteHistoryPoint,
                            onClearAll = viewModel::clearAllHistory,
                            onSetRetentionDays = viewModel::setHistoryRetentionDays
                        )
                    }

                    composable<WaypointRoute.OfflineMaps> {
                        OfflineMapsScreen(
                            myFix = myFix,
                            searchResults = placeSearchResults,
                            isSearching = isSearchingPlaces,
                            downloadedRegions = offlineRegions,
                            onSearchPlaces = viewModel::searchPlaces,
                            onDownloadRegion = viewModel::downloadOfflineRegion,
                            onRenameRegion = viewModel::renameOfflineRegion,
                            onDeleteRegion = viewModel::deleteOfflineRegion
                        )
                    }

                    composable<WaypointRoute.Settings> {
                        SettingsScreen(
                            userProfile = userProfile,
                            localPrefs = localPrefs,
                            telemetry = telemetry,
                            connectedFriends = connectedFriends,
                            emergencyContacts = emergencyContacts,
                            checkIns = checkIns,
                            onSetTheme = viewModel::setThemePreference,
                            onUpdateSharingMode = viewModel::updateSharingMode,
                            onToggleBackgroundTracking = viewModel::setBackgroundTracking,
                            onToggleBatterySharing = viewModel::setBatterySharing,
                            onAddEmergencyContact = viewModel::addEmergencyContact,
                            onDeleteEmergencyContact = viewModel::deleteEmergencyContact,
                            onSetCheckInInterval = viewModel::setCheckInInterval,
                            onConfirmSafeCheckIn = { viewModel.confirmSafeCheckIn() },
                            onSignOut = {
                                viewModel.setBackgroundTracking(false)
                                signOut(credentialManager, scope)
                            },
                            onDeleteAccount = {
                                viewModel.deleteAccountAndLocalData {
                                    signOut(credentialManager, scope)
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}
