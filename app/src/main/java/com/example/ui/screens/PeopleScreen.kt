package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.QrCode
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.FriendRequest
import com.example.data.model.FriendRequestStatus
import com.example.data.model.LocationFreshness
import com.example.data.model.PrivateGroup
import com.example.data.model.UserProfile
import com.example.location.DeviceStatusHelper
import com.example.ui.components.FreshnessChip
import com.example.ui.components.MyQrCodeDialog
import com.example.ui.components.QrScannerDialog
import com.example.ui.components.TelemetryChipRow
import com.example.ui.components.UserAvatar
import com.example.ui.theme.SosCrimson
import com.example.ui.theme.StatusDelayed
import com.example.ui.theme.StatusLive
import com.example.ui.theme.StatusOffline
import com.example.ui.viewmodel.ConnectedFriendUi
import com.example.ui.viewmodel.CurrentFix

private enum class PeopleTab(val label: String) {
    CONNECTIONS("Connections"),
    REQUESTS("Requests"),
    GROUPS("Groups")
}

@Composable
fun PeopleScreen(
    currentUserId: String,
    userProfile: UserProfile?,
    myFix: CurrentFix,
    connectedFriends: List<ConnectedFriendUi>,
    friendRequests: List<FriendRequest>,
    groups: List<PrivateGroup>,
    onAddFriendByCode: (String) -> Unit,
    onRespondToRequest: (FriendRequest, FriendRequestStatus) -> Unit,
    onToggleFriendVisibility: (ConnectedFriendUi, Boolean) -> Unit,
    onBlockOrRemoveFriend: (ConnectedFriendUi, Boolean) -> Unit,
    onCreateGroup: (String, String?, List<String>) -> Unit,
    onDeleteGroup: (String) -> Unit
) {
    val context = LocalContext.current
    var selectedTab by remember { mutableStateOf(PeopleTab.CONNECTIONS) }
    var codeInput by remember { mutableStateOf("") }
    var showMyQr by remember { mutableStateOf(false) }
    var showScanner by remember { mutableStateOf(false) }
    var showCreateGroup by remember { mutableStateOf(false) }

    val pendingRequests = remember(friendRequests) {
        friendRequests.filter { FriendRequestStatus.fromRaw(it.status) == FriendRequestStatus.PENDING }
    }
    val myCode = userProfile?.publicCode.orEmpty()
    val myName = userProfile?.displayName ?: "Waypoint User"

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        item {
            Text(
                text = "People & Circles",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
        }

        // My Unique Waypoint ID Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = MaterialTheme.shapes.large
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Your Unique Waypoint ID",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = myCode.ifBlank { "Generating..." },
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = {
                            if (myCode.isNotBlank()) {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("Waypoint ID", myCode))
                            }
                        }) {
                            Icon(Icons.Default.ContentCopy, contentDescription = "Copy Waypoint ID")
                        }
                        IconButton(onClick = { showMyQr = true }) {
                            Icon(Icons.Default.QrCode, contentDescription = "Show my QR code")
                        }
                        IconButton(onClick = {
                            if (myCode.isNotBlank()) {
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(
                                        Intent.EXTRA_TEXT,
                                        "Connect with me on Waypoint using my ID: $myCode"
                                    )
                                }
                                context.startActivity(Intent.createChooser(intent, "Share Waypoint ID"))
                            }
                        }) {
                            Icon(Icons.Default.Share, contentDescription = "Share Waypoint ID")
                        }
                    }
                }
            }
        }

        // Add Friend by Unique ID or QR Scanner
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = MaterialTheme.shapes.large
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Connect with Friends",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = codeInput,
                            onValueChange = { codeInput = it.uppercase() },
                            placeholder = { Text("WPT-XXXX-XXXX") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("friend_code_input")
                        )
                        IconButton(
                            onClick = { showScanner = true },
                            modifier = Modifier.testTag("scan_qr_button")
                        ) {
                            Icon(Icons.Default.QrCodeScanner, contentDescription = "Scan friend QR")
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = {
                            if (codeInput.isNotBlank()) {
                                onAddFriendByCode(codeInput)
                                codeInput = ""
                            }
                        },
                        enabled = codeInput.trim().length >= 4,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("send_friend_request_button")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Send Connection Request")
                    }
                }
            }
        }

        // Sub-navigation Tabs
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PeopleTab.entries.forEach { tab ->
                    val label = when (tab) {
                        PeopleTab.CONNECTIONS -> "Friends (${connectedFriends.size})"
                        PeopleTab.REQUESTS -> "Requests (${pendingRequests.size})"
                        PeopleTab.GROUPS -> "Groups (${groups.size})"
                    }
                    FilterChip(
                        selected = selectedTab == tab,
                        onClick = { selectedTab = tab },
                        label = { Text(label) }
                    )
                }
            }
        }

        when (selectedTab) {
            PeopleTab.CONNECTIONS -> {
                if (connectedFriends.isEmpty()) {
                    item {
                        EmptyPeopleCard(
                            title = "No approved connections yet",
                            subtitle = "Add a friend using their Waypoint ID or scan their QR code to share live locations privately."
                        )
                    }
                } else {
                    items(connectedFriends, key = { it.friendUid }) { friend ->
                        FriendConnectionCard(
                            friend = friend,
                            myFix = myFix,
                            onToggleVisibility = { canSee -> onToggleFriendVisibility(friend, canSee) },
                            onRemove = { onBlockOrRemoveFriend(friend, false) },
                            onBlock = { onBlockOrRemoveFriend(friend, true) }
                        )
                    }
                }
            }

            PeopleTab.REQUESTS -> {
                if (pendingRequests.isEmpty()) {
                    item {
                        EmptyPeopleCard(
                            title = "No pending requests",
                            subtitle = "Incoming and outgoing connection requests appear here."
                        )
                    }
                } else {
                    items(pendingRequests, key = { it.id }) { req ->
                        val isIncoming = req.toUid == currentUserId
                        val peerName = if (isIncoming) req.fromName else req.toName
                        val peerCode = if (isIncoming) req.fromCode else req.toCode
                        val peerPhoto = if (isIncoming) req.fromPhotoUrl else req.toPhotoUrl
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            shape = MaterialTheme.shapes.medium
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp)
                            ) {
                                UserAvatar(name = peerName, photoUrl = peerPhoto, size = 44.dp)
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(peerName, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = if (isIncoming) "Incoming • $peerCode" else "Pending approval • $peerCode",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (isIncoming) {
                                    IconButton(onClick = { onRespondToRequest(req, FriendRequestStatus.ACCEPTED) }) {
                                        Icon(Icons.Default.Check, contentDescription = "Accept", tint = StatusLive)
                                    }
                                    IconButton(onClick = { onRespondToRequest(req, FriendRequestStatus.DECLINED) }) {
                                        Icon(Icons.Default.Close, contentDescription = "Decline", tint = SosCrimson)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            PeopleTab.GROUPS -> {
                item {
                    OutlinedButton(
                        onClick = { showCreateGroup = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("create_group_button")
                    ) {
                        Icon(Icons.Default.GroupAdd, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Create Private Group")
                    }
                }
                if (groups.isEmpty()) {
                    item {
                        EmptyPeopleCard(
                            title = "No private groups",
                            subtitle = "Organize family, hiking partners, or travel companions into private circles."
                        )
                    }
                } else {
                    items(groups, key = { it.id }) { group ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            shape = MaterialTheme.shapes.medium
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(group.name, style = MaterialTheme.typography.titleMedium)
                                    if (!group.description.isNullOrBlank()) {
                                        Text(
                                            text = group.description,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text(
                                        text = "${group.memberUids.size} members",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                if (group.ownerId == currentUserId) {
                                    IconButton(onClick = { onDeleteGroup(group.id) }) {
                                        Icon(Icons.Default.DeleteOutline, contentDescription = "Delete group")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showMyQr && myCode.isNotBlank()) {
        MyQrCodeDialog(
            publicCode = myCode,
            displayName = myName,
            onDismiss = { showMyQr = false }
        )
    }

    if (showScanner) {
        QrScannerDialog(
            onCodeScanned = { scanned ->
                showScanner = false
                onAddFriendByCode(scanned)
            },
            onDismiss = { showScanner = false }
        )
    }

    if (showCreateGroup) {
        CreateGroupDialog(
            friends = connectedFriends,
            onCreate = { name, desc, members ->
                onCreateGroup(name, desc, members)
                showCreateGroup = false
            },
            onDismiss = { showCreateGroup = false }
        )
    }
}

@Composable
private fun FriendConnectionCard(
    friend: ConnectedFriendUi,
    myFix: CurrentFix,
    onToggleVisibility: (Boolean) -> Unit,
    onRemove: () -> Unit,
    onBlock: () -> Unit
) {
    val live = friend.liveLocation
    val freshness = live?.freshness() ?: LocationFreshness.UNAVAILABLE
    val ringColor = when (freshness) {
        LocationFreshness.LIVE -> StatusLive
        LocationFreshness.DELAYED -> StatusDelayed
        else -> StatusOffline
    }
    val distance = if (live != null && myFix.hasFix && (live.latitude != 0.0 || live.longitude != 0.0)) {
        DeviceStatusHelper.formatDistance(
            DeviceStatusHelper.haversineMeters(myFix.latitude, myFix.longitude, live.latitude, live.longitude)
        )
    } else null

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = MaterialTheme.shapes.large
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                UserAvatar(
                    name = friend.displayName,
                    photoUrl = friend.photoUrl,
                    size = 48.dp,
                    ringColor = ringColor
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = friend.displayName,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        FreshnessChip(freshness)
                    }
                    Text(
                        text = buildString {
                            append(friend.publicCode)
                            if (distance != null) append(" • $distance away")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (live != null) {
                        Text(
                            text = "Updated ${DeviceStatusHelper.formatRelativeTime(live.locationCapturedAtMs)} • Synced ${DeviceStatusHelper.formatRelativeTime(live.lastSyncedAtMs)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (live != null) {
                Spacer(modifier = Modifier.height(10.dp))
                TelemetryChipRow(
                    batteryPercent = live.batteryPercent.toInt(),
                    batteryLow = live.batteryLow,
                    batteryShared = live.batterySharingEnabled,
                    online = live.online,
                    gpsAvailable = live.gpsAvailable,
                    accuracyMeters = live.accuracyMeters
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Can see my live location",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = friend.canSeeMyLocation && !friend.blocked,
                    onCheckedChange = onToggleVisibility
                )
                IconButton(onClick = onBlock) {
                    Icon(Icons.Default.Block, contentDescription = "Block user", tint = SosCrimson)
                }
                IconButton(onClick = onRemove) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = "Remove connection")
                }
            }
        }
    }
}

@Composable
private fun EmptyPeopleCard(title: String, subtitle: String) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = MaterialTheme.shapes.large
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun CreateGroupDialog(
    friends: List<ConnectedFriendUi>,
    onCreate: (String, String?, List<String>) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    val selectedUids = remember { mutableStateListOf<String>() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create Private Group") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Group Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (friends.isNotEmpty()) {
                    Text("Select Members", style = MaterialTheme.typography.labelLarge)
                    friends.forEach { friend ->
                        val checked = friend.friendUid in selectedUids
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { isChecked ->
                                    if (isChecked) selectedUids.add(friend.friendUid)
                                    else selectedUids.remove(friend.friendUid)
                                }
                            )
                            Text(friend.displayName, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(name, description, selectedUids.toList()) },
                enabled = name.trim().isNotEmpty()
            ) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
