package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.local.LocalPrefsState
import com.example.data.model.CheckInEntry
import com.example.data.model.EmergencyContact
import com.example.data.model.SharingMode
import com.example.data.model.UserProfile
import com.example.location.DeviceStatusHelper
import com.example.location.DeviceTelemetry
import com.example.ui.components.TelemetryChipRow
import com.example.ui.components.UserAvatar
import com.example.ui.theme.SosCrimson
import com.example.ui.theme.ThemePreference
import com.example.ui.viewmodel.ConnectedFriendUi

@Composable
fun SettingsScreen(
    userProfile: UserProfile?,
    localPrefs: LocalPrefsState,
    telemetry: DeviceTelemetry,
    connectedFriends: List<ConnectedFriendUi>,
    emergencyContacts: List<EmergencyContact>,
    checkIns: List<CheckInEntry>,
    onSetTheme: (ThemePreference) -> Unit,
    onUpdateSharingMode: (SharingMode, Int?, Boolean) -> Unit,
    onToggleBackgroundTracking: (Boolean) -> Unit,
    onToggleBatterySharing: (Boolean) -> Unit,
    onAddEmergencyContact: (String, String, String?, String?) -> Unit,
    onDeleteEmergencyContact: (String) -> Unit,
    onSetCheckInInterval: (Int) -> Unit,
    onConfirmSafeCheckIn: () -> Unit,
    onSignOut: () -> Unit,
    onDeleteAccount: () -> Unit
) {
    val context = LocalContext.current
    var showBgDisclosure by remember { mutableStateOf(false) }
    var showAddContact by remember { mutableStateOf(false) }
    var showDeleteAccountDialog by remember { mutableStateOf(false) }

    val bgPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            onToggleBackgroundTracking(true)
        }
    }

    val fineLocationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val fineGranted = result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            result[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (fineGranted) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                bgPermissionLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            } else {
                onToggleBackgroundTracking(true)
            }
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        item {
            Text("Settings & Safety", style = MaterialTheme.typography.headlineMedium)
        }

        // Account Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = MaterialTheme.shapes.large
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        UserAvatar(
                            name = userProfile?.displayName ?: localPrefs.activeUserName.ifBlank { "Waypoint" },
                            photoUrl = userProfile?.photoUrl ?: localPrefs.activeUserPhotoUrl.takeIf { it.isNotBlank() },
                            size = 52.dp
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = userProfile?.displayName ?: localPrefs.activeUserName.ifBlank { "Waypoint User" },
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = userProfile?.email ?: "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = userProfile?.publicCode ?: localPrefs.activeUserCode,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        IconButton(
                            onClick = onSignOut,
                            modifier = Modifier.testTag("sign_out_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "Sign out")
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    TelemetryChipRow(
                        batteryPercent = telemetry.batteryPercent,
                        batteryLow = telemetry.isBatteryLow,
                        batteryShared = localPrefs.batterySharingEnabled,
                        online = telemetry.isOnline,
                        gpsAvailable = telemetry.isGpsAvailable,
                        accuracyMeters = null
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Last successful sync: ${DeviceStatusHelper.formatRelativeTime(localPrefs.lastSuccessfulSyncMs)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Background Tracking & Battery Settings
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = MaterialTheme.shapes.large
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Background Location & Telemetry", style = MaterialTheme.typography.titleMedium)
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Background Location Service", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                text = "Runs a persistent notification while sharing with approved friends.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = localPrefs.backgroundTrackingEnabled,
                            onCheckedChange = { wantEnable ->
                                if (!wantEnable) {
                                    onToggleBackgroundTracking(false)
                                } else {
                                    val hasFine = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.ACCESS_FINE_LOCATION
                                    ) == PackageManager.PERMISSION_GRANTED
                                    val hasBg = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
                                        ContextCompat.checkSelfPermission(
                                            context,
                                            Manifest.permission.ACCESS_BACKGROUND_LOCATION
                                        ) == PackageManager.PERMISSION_GRANTED
                                    if (hasFine && hasBg) {
                                        onToggleBackgroundTracking(true)
                                    } else {
                                        showBgDisclosure = true
                                    }
                                }
                            },
                            modifier = Modifier.testTag("background_tracking_switch")
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Share Battery Level", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                text = "Lets connected friends see your battery % and low-battery warnings.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = localPrefs.batterySharingEnabled,
                            onCheckedChange = onToggleBatterySharing
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = {
                            val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                            runCatching { context.startActivity(intent) }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.BatteryChargingFull, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Battery Optimization Settings")
                    }
                }
            }
        }

        // Emergency Contacts & Safety Check-In
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = MaterialTheme.shapes.large
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Emergency Contacts (${emergencyContacts.size})",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { showAddContact = true }) {
                            Icon(Icons.Default.Add, contentDescription = null)
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Add")
                        }
                    }
                    if (emergencyContacts.isEmpty()) {
                        Text(
                            text = "No emergency contacts configured. SOS alerts will notify your approved friends by default.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        emergencyContacts.forEach { contact ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(contact.name, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = listOfNotNull(contact.phone.takeIf { it.isNotBlank() }, contact.relationship)
                                            .joinToString(" • ")
                                            .ifBlank { "Waypoint Friend" },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = { onDeleteEmergencyContact(contact.id) }) {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = "Delete contact")
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))
                    Text("Safety Check-In Timer", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0 to "Off", 30 to "30m", 60 to "1h", 120 to "2h").forEach { (mins, label) ->
                            FilterChip(
                                selected = localPrefs.checkInIntervalMinutes == mins,
                                onClick = { onSetCheckInInterval(mins) },
                                label = { Text(label) }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(
                        onClick = onConfirmSafeCheckIn,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.VerifiedUser, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Check In Safe Now (${checkIns.size} logged)")
                    }
                }
            }
        }

        // Theme & Privacy Controls
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = MaterialTheme.shapes.large
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Appearance", style = MaterialTheme.typography.titleMedium)
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemePreference.entries.forEach { pref ->
                            FilterChip(
                                selected = localPrefs.themePreference == pref,
                                onClick = { onSetTheme(pref) },
                                label = { Text(pref.name.lowercase().replaceFirstChar { it.uppercase() }) }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                    Text("Privacy & Account", style = MaterialTheme.typography.titleMedium)
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { onUpdateSharingMode(SharingMode.OFF, null, false) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Stop All Location Sharing Now")
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(
                        onClick = { showDeleteAccountDialog = true },
                        colors = ButtonDefaults.buttonColors(containerColor = SosCrimson),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("delete_account_button")
                    ) {
                        Icon(Icons.Default.DeleteForever, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Delete Account & All Data")
                    }
                }
            }
        }
    }

    if (showBgDisclosure) {
        AlertDialog(
            onDismissRequest = { showBgDisclosure = false },
            title = { Text("Background Location Disclosure") },
            text = {
                Text(
                    "Waypoint collects location data in the background only when you explicitly turn on Continuous or Temporary live sharing, so connected friends can see your location and SOS coordinates even when the screen is off. You can stop sharing anytime from the notification or Settings."
                )
            },
            confirmButton = {
                Button(onClick = {
                    showBgDisclosure = false
                    val hasFine = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.ACCESS_FINE_LOCATION
                    ) == PackageManager.PERMISSION_GRANTED
                    if (!hasFine) {
                        fineLocationLauncher.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION
                            )
                        )
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        bgPermissionLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                    } else {
                        onToggleBackgroundTracking(true)
                    }
                }) {
                    Text("Continue")
                }
            },
            dismissButton = {
                TextButton(onClick = { showBgDisclosure = false }) { Text("Cancel") }
            }
        )
    }

    if (showAddContact) {
        AddEmergencyContactDialog(
            friends = connectedFriends,
            onAdd = { name, phone, friendUid, rel ->
                onAddEmergencyContact(name, phone, friendUid, rel)
                showAddContact = false
            },
            onDismiss = { showAddContact = false }
        )
    }

    if (showDeleteAccountDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteAccountDialog = false },
            title = { Text("Delete Waypoint Account?") },
            text = {
                Text("This permanently deletes your profile, friend connections, SOS alerts, and local location history.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteAccountDialog = false
                        onDeleteAccount()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SosCrimson)
                ) {
                    Text("Delete Forever")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteAccountDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun AddEmergencyContactDialog(
    friends: List<ConnectedFriendUi>,
    onAdd: (String, String, String?, String?) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var relationship by remember { mutableStateOf("") }
    var selectedFriendUid by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Emergency Contact") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text("Phone Number (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = relationship,
                    onValueChange = { relationship = it },
                    label = { Text("Relationship (e.g., Family)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (friends.isNotEmpty()) {
                    Text("Link Waypoint Friend (for instant SOS):", style = MaterialTheme.typography.labelMedium)
                    friends.take(4).forEach { friend ->
                        FilterChip(
                            selected = selectedFriendUid == friend.friendUid,
                            onClick = {
                                if (selectedFriendUid == friend.friendUid) {
                                    selectedFriendUid = null
                                } else {
                                    selectedFriendUid = friend.friendUid
                                    if (name.isBlank()) name = friend.displayName
                                }
                            },
                            label = { Text(friend.displayName) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onAdd(name, phone, selectedFriendUid, relationship) },
                enabled = name.trim().isNotEmpty()
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
