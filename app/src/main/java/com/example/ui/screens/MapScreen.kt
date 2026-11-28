package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.ShareLocation
import androidx.compose.material.icons.filled.Sos
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.local.LocalPrefsState
import com.example.data.local.PendingSosEntity
import com.example.data.model.LiveLocation
import com.example.data.model.LocationFreshness
import com.example.data.model.SharingMode
import com.example.data.model.SosAlert
import com.example.data.model.SosStatus
import com.example.location.DeviceStatusHelper
import com.example.location.DeviceTelemetry
import com.example.ui.components.FreshnessChip
import com.example.ui.components.TelemetryChipRow
import com.example.ui.components.UserAvatar
import com.example.ui.components.WaypointMapView
import com.example.ui.theme.SosCrimson
import com.example.ui.theme.StatusDelayed
import com.example.ui.theme.StatusLive
import com.example.ui.theme.StatusOffline
import com.example.ui.viewmodel.CurrentFix

@Composable
fun MapScreen(
    myFix: CurrentFix,
    telemetry: DeviceTelemetry,
    localPrefs: LocalPrefsState,
    pendingSyncCount: Int,
    friends: List<LiveLocation>,
    incomingSosAlerts: List<SosAlert>,
    sentSosAlerts: List<SosAlert>,
    pendingSosQueue: List<PendingSosEntity>,
    sosCountdownSeconds: Int?,
    onStartLocationUpdates: () -> Unit,
    onStopLocationUpdates: () -> Unit,
    onUpdateSharingMode: (SharingMode, Int?, Boolean) -> Unit,
    onManualSync: () -> Unit,
    onStartSosCountdown: () -> Unit,
    onCancelSosCountdown: () -> Unit,
    onCancelSentSos: (String) -> Unit,
    onResolveSentSos: (String) -> Unit,
    onConfirmCheckIn: () -> Unit
) {
    val context = LocalContext.current
    var hasFineLocation by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var hasNotificationPermission by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val granted = result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            result[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        hasFineLocation = granted
        if (granted) {
            onStartLocationUpdates()
        }
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotificationPermission = granted
    }

    LaunchedEffect(hasFineLocation) {
        if (hasFineLocation) {
            onStartLocationUpdates()
        }
    }

    DisposableEffect(Unit) {
        onDispose { onStopLocationUpdates() }
    }

    var cameraTarget by remember { mutableStateOf<Triple<Double, Double, Double>?>(null) }
    var centeredOnce by remember { mutableStateOf(false) }
    LaunchedEffect(myFix.hasFix) {
        if (myFix.hasFix && !centeredOnce) {
            centeredOnce = true
            cameraTarget = Triple(myFix.latitude, myFix.longitude, 15.0)
        }
    }

    var selectedFriend by remember { mutableStateOf<LiveLocation?>(null) }
    var showSharingSheet by remember { mutableStateOf(false) }
    var showSosConfirmDialog by remember { mutableStateOf(false) }

    val activeIncomingSos = incomingSosAlerts.firstOrNull {
        SosStatus.fromRaw(it.status) == SosStatus.ACTIVE
    }
    val activeSentSos = sentSosAlerts.firstOrNull {
        SosStatus.fromRaw(it.status) == SosStatus.ACTIVE
    }
    val latestPendingSos = pendingSosQueue.firstOrNull {
        it.deliveryState == "QUEUED_OFFLINE" || it.deliveryState == "SENDING"
    }

    Box(modifier = Modifier.fillMaxSize()) {
        WaypointMapView(
            modifier = Modifier.fillMaxSize(),
            hasLocationPermission = hasFineLocation,
            userLat = myFix.latitude.takeIf { myFix.hasFix },
            userLng = myFix.longitude.takeIf { myFix.hasFix },
            friends = friends,
            cameraTarget = cameraTarget,
            onFriendMarkerClick = { friend ->
                selectedFriend = friend
                cameraTarget = Triple(friend.latitude, friend.longitude, 15.5)
            }
        )

        // Top Floating Status & Controls
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Connectivity & Sync Pill
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                    tonalElevation = 4.dp,
                    shadowElevation = 4.dp,
                    modifier = Modifier
                        .clickable { onManualSync() }
                        .testTag("sync_status_pill")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = if (telemetry.isOnline) Icons.Default.Sync else Icons.Default.CloudOff,
                            contentDescription = "Sync status",
                            tint = if (telemetry.isOnline) StatusLive else StatusDelayed,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        val statusText = when {
                            !telemetry.isOnline && pendingSyncCount > 0 -> "Offline • $pendingSyncCount queued"
                            !telemetry.isOnline -> "Offline mode"
                            pendingSyncCount > 0 -> "Syncing $pendingSyncCount..."
                            localPrefs.lastSuccessfulSyncMs > 0L ->
                                "Synced ${DeviceStatusHelper.formatRelativeTime(localPrefs.lastSuccessfulSyncMs)}"
                            else -> "Connected"
                        }
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                // Sharing Mode Quick Pill
                val modeColor = when (localPrefs.sharingMode) {
                    SharingMode.CONTINUOUS, SharingMode.TEMPORARY -> StatusLive
                    SharingMode.PAUSED -> StatusDelayed
                    SharingMode.OFF -> StatusOffline
                }
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                    tonalElevation = 4.dp,
                    shadowElevation = 4.dp,
                    modifier = Modifier
                        .clickable { showSharingSheet = true }
                        .testTag("sharing_mode_pill")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = if (localPrefs.sharingMode == SharingMode.PAUSED) Icons.Default.Pause else Icons.Default.ShareLocation,
                            contentDescription = "Sharing mode",
                            tint = modeColor,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = when (localPrefs.sharingMode) {
                                SharingMode.CONTINUOUS -> "Sharing Live"
                                SharingMode.TEMPORARY -> "Timed Share"
                                SharingMode.PAUSED -> "Paused"
                                SharingMode.OFF -> "Sharing Off"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = modeColor
                        )
                    }
                }
            }

            // Permission Banner if GPS not yet granted
            if (!hasFineLocation) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f)
                    ),
                    shape = MaterialTheme.shapes.medium,
                    elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.LocationOn,
                            contentDescription = "Location permission",
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Enable GPS Location",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "Needed to show your position, measure distances, and share with approved friends.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = {
                                locationPermissionLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION
                                    )
                                )
                            },
                            modifier = Modifier.testTag("grant_location_button")
                        ) {
                            Text("Allow")
                        }
                    }
                }
            }

            // Incoming SOS Banner from a connected friend
            if (activeIncomingSos != null) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = SosCrimson),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            if (activeIncomingSos.hasGpsFix) {
                                cameraTarget = Triple(
                                    activeIncomingSos.latitude,
                                    activeIncomingSos.longitude,
                                    16.0
                                )
                            }
                        }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = "Friend SOS",
                            tint = Color.White
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "SOS ALERT: ${activeIncomingSos.senderName}",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = Color.White
                            )
                            Text(
                                text = activeIncomingSos.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.92f)
                            )
                        }
                        if (activeIncomingSos.hasGpsFix) {
                            Text(
                                text = "LOCATE",
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.White
                            )
                        }
                    }
                }
            }

            // Active Sent SOS Delivery Status Card
            if (latestPendingSos != null || activeSentSos != null) {
                val isDelivered = activeSentSos != null && latestPendingSos == null
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (isDelivered) MaterialTheme.colorScheme.errorContainer else StatusDelayed.copy(alpha = 0.95f)
                    ),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (isDelivered) "SOS DELIVERED" else "SOS QUEUED (WAITING FOR INTERNET)",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = if (isDelivered) MaterialTheme.colorScheme.onErrorContainer else Color.Black,
                                modifier = Modifier.weight(1f)
                            )
                            if (activeSentSos != null) {
                                TextButton(onClick = { onCancelSentSos(activeSentSos.id) }) {
                                    Text("Cancel")
                                }
                                TextButton(onClick = { onResolveSentSos(activeSentSos.id) }) {
                                    Text("I'm Safe")
                                }
                            }
                        }
                        val mapLink = activeSentSos?.mapUrl ?: latestPendingSos?.mapUrl.orEmpty()
                        if (mapLink.isNotBlank()) {
                            TextButton(
                                onClick = {
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(
                                            Intent.EXTRA_TEXT,
                                            "EMERGENCY SOS from Waypoint: $mapLink"
                                        )
                                    }
                                    context.startActivity(Intent.createChooser(shareIntent, "Share SOS via SMS/App"))
                                },
                                contentPadding = PaddingValues(0.dp)
                            ) {
                                Text("Share SOS Coordinates via SMS / Messaging")
                            }
                        }
                    }
                }
            }
        }

        // Right-side Map Controls + Prominent SOS FAB
        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = if (friends.isNotEmpty() || selectedFriend != null) 142.dp else 20.dp)
        ) {
            SmallFloatingActionButton(
                onClick = { onConfirmCheckIn() },
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = StatusLive,
                modifier = Modifier.testTag("quick_checkin_button")
            ) {
                Icon(Icons.Default.VerifiedUser, contentDescription = "Safety check-in")
            }

            SmallFloatingActionButton(
                onClick = {
                    if (myFix.hasFix) {
                        cameraTarget = Triple(myFix.latitude, myFix.longitude, 16.0)
                    } else if (!hasFineLocation) {
                        locationPermissionLauncher.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION
                            )
                        )
                    }
                },
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.primary,
                modifier = Modifier.testTag("recenter_gps_button")
            ) {
                Icon(Icons.Default.MyLocation, contentDescription = "Center on my GPS location")
            }

            FloatingActionButton(
                onClick = { showSosConfirmDialog = true },
                containerColor = SosCrimson,
                contentColor = Color.White,
                elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 8.dp),
                shape = CircleShape,
                modifier = Modifier
                    .size(64.dp)
                    .testTag("sos_button")
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.Sos, contentDescription = "Emergency SOS", modifier = Modifier.size(26.dp))
                    Text("SOS", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold))
                }
            }
        }

        // Bottom Selected Friend Detail Card OR Friends Strip
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp)
        ) {
            AnimatedVisibility(visible = selectedFriend != null) {
                selectedFriend?.let { friend ->
                    val distance = if (myFix.hasFix && (friend.latitude != 0.0 || friend.longitude != 0.0)) {
                        DeviceStatusHelper.formatDistance(
                            DeviceStatusHelper.haversineMeters(
                                myFix.latitude, myFix.longitude, friend.latitude, friend.longitude
                            )
                        )
                    } else "—"
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = MaterialTheme.shapes.large,
                        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                UserAvatar(name = friend.displayName, photoUrl = friend.photoUrl, size = 46.dp)
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = friend.displayName,
                                            style = MaterialTheme.typography.titleMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        FreshnessChip(friend.freshness())
                                    }
                                    Text(
                                        text = "Distance: $distance • Updated ${DeviceStatusHelper.formatRelativeTime(friend.locationCapturedAtMs)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = "Last sync: ${DeviceStatusHelper.formatRelativeTime(friend.lastSyncedAtMs)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = { selectedFriend = null }) {
                                    Icon(Icons.Default.Close, contentDescription = "Close friend details")
                                }
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            TelemetryChipRow(
                                batteryPercent = friend.batteryPercent.toInt(),
                                batteryLow = friend.batteryLow,
                                batteryShared = friend.batterySharingEnabled,
                                online = friend.online,
                                gpsAvailable = friend.gpsAvailable,
                                accuracyMeters = friend.accuracyMeters
                            )
                        }
                    }
                }
            }

            if (selectedFriend == null && friends.isNotEmpty()) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp)
                ) {
                    items(friends, key = { it.userId }) { friend ->
                        val freshness = friend.freshness()
                        val ringColor = when (freshness) {
                            LocationFreshness.LIVE -> StatusLive
                            LocationFreshness.DELAYED -> StatusDelayed
                            else -> StatusOffline
                        }
                        val distText = if (myFix.hasFix && (friend.latitude != 0.0 || friend.longitude != 0.0)) {
                            DeviceStatusHelper.formatDistance(
                                DeviceStatusHelper.haversineMeters(
                                    myFix.latitude, myFix.longitude, friend.latitude, friend.longitude
                                )
                            )
                        } else "—"
                        Card(
                            onClick = {
                                selectedFriend = friend
                                if (friend.latitude != 0.0 || friend.longitude != 0.0) {
                                    cameraTarget = Triple(friend.latitude, friend.longitude, 15.5)
                                }
                            },
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f)
                            ),
                            shape = MaterialTheme.shapes.medium,
                            elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                UserAvatar(
                                    name = friend.displayName,
                                    photoUrl = friend.photoUrl,
                                    size = 38.dp,
                                    ringColor = ringColor
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = friend.displayName,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = "$distText • ${DeviceStatusHelper.formatRelativeTime(friend.locationCapturedAtMs)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // SOS 5-Second Accidental Cancellation Overlay
        if (sosCountdownSeconds != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xE67F1D1D)),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(32.dp)
                ) {
                    Text(
                        text = "SENDING EMERGENCY SOS",
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(120.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.16f))
                    ) {
                        Text(
                            text = "$sosCountdownSeconds",
                            style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold),
                            color = Color.White
                        )
                    }
                    Spacer(modifier = Modifier.height(18.dp))
                    Text(
                        text = "Your latest GPS coordinates will be sent to your emergency contacts.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.9f)
                    )
                    Spacer(modifier = Modifier.height(28.dp))
                    Button(
                        onClick = onCancelSosCountdown,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color.White,
                            contentColor = Color(0xFF991B1B)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .testTag("cancel_sos_countdown_button")
                    ) {
                        Text("CANCEL ACCIDENTAL SOS", style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }

    if (showSosConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showSosConfirmDialog = false },
            title = { Text("Trigger Emergency SOS?") },
            text = {
                Text(
                    if (myFix.hasFix) {
                        "This will send your GPS location (${String.format("%.4f, %.4f", myFix.latitude, myFix.longitude)}) to your emergency contacts after a 5-second countdown."
                    } else {
                        "No live GPS fix yet — Waypoint will attach your last known coordinates and retry until delivered."
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showSosConfirmDialog = false
                        onStartSosCountdown()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SosCrimson)
                ) {
                    Text("Start SOS (5s)")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSosConfirmDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showSharingSheet) {
        AlertDialog(
            onDismissRequest = { showSharingSheet = false },
            title = { Text("Location Sharing Mode") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Only approved connections with visibility enabled can see your shared coordinates.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = {
                            if (!hasNotificationPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                            onUpdateSharingMode(SharingMode.CONTINUOUS, null, true)
                            showSharingSheet = false
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Share Continuously (Background)")
                    }
                    OutlinedButton(
                        onClick = {
                            onUpdateSharingMode(SharingMode.TEMPORARY, 60, true)
                            showSharingSheet = false
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Share Temporarily (1 Hour)")
                    }
                    OutlinedButton(
                        onClick = {
                            onUpdateSharingMode(SharingMode.TEMPORARY, 240, true)
                            showSharingSheet = false
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Share Temporarily (4 Hours)")
                    }
                    OutlinedButton(
                        onClick = {
                            onUpdateSharingMode(SharingMode.PAUSED, null, false)
                            showSharingSheet = false
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Pause Sharing (Keep Last Known)")
                    }
                    TextButton(
                        onClick = {
                            onUpdateSharingMode(SharingMode.OFF, null, false)
                            showSharingSheet = false
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Stop Sharing Completely", color = SosCrimson)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSharingSheet = false }) {
                    Text("Close")
                }
            }
        )
    }
}
