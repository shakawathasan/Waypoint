package com.example.ui.screens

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Lock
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.local.LocationHistoryEntity
import com.example.location.DeviceStatusHelper
import com.example.ui.components.WaypointMapView
import com.example.ui.theme.SosCrimson
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HistoryScreen(
    allHistoryPoints: List<LocationHistoryEntity>,
    availableDays: List<String>,
    selectedDay: String,
    retentionDays: Int,
    onSelectDay: (String) -> Unit,
    onDeletePoint: (Long) -> Unit,
    onClearAll: () -> Unit,
    onSetRetentionDays: (Int) -> Unit
) {
    val dayPoints = remember(allHistoryPoints, selectedDay) {
        allHistoryPoints.filter { it.dayKey == selectedDay }.sortedBy { it.capturedAtMs }
    }
    val totalDistanceMeters = remember(dayPoints) {
        if (dayPoints.size < 2) 0.0
        else dayPoints.zipWithNext { a, b ->
            DeviceStatusHelper.haversineMeters(a.latitude, a.longitude, b.latitude, b.longitude)
        }.sum()
    }
    val durationMs = remember(dayPoints) {
        if (dayPoints.size < 2) 0L
        else (dayPoints.last().capturedAtMs - dayPoints.first().capturedAtMs).coerceAtLeast(0L)
    }
    val routeCoords = remember(dayPoints) {
        dayPoints.map { it.latitude to it.longitude }
    }
    val cameraTarget = remember(dayPoints) {
        dayPoints.lastOrNull()?.let { Triple(it.latitude, it.longitude, 14.0) }
    }

    var showClearDialog by remember { mutableStateOf(false) }
    var showRetentionDialog by remember { mutableStateOf(false) }
    val timeFormatter = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Location History",
                        style = MaterialTheme.typography.headlineMedium
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = "Private",
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = " Private on-device • Retention: ${retentionDays}d",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                TextButton(onClick = { showRetentionDialog = true }) {
                    Text("Retention")
                }
                IconButton(
                    onClick = { showClearDialog = true },
                    modifier = Modifier.testTag("clear_history_button")
                ) {
                    Icon(Icons.Default.DeleteSweep, contentDescription = "Clear all history", tint = SosCrimson)
                }
            }
        }

        if (availableDays.isNotEmpty()) {
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(availableDays) { day ->
                        FilterChip(
                            selected = day == selectedDay,
                            onClick = { onSelectDay(day) },
                            label = { Text(day) }
                        )
                    }
                }
            }
        }

        // Route Map Preview
        item {
            Surface(
                shape = MaterialTheme.shapes.large,
                tonalElevation = 2.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(230.dp)
                    .clip(MaterialTheme.shapes.large)
            ) {
                WaypointMapView(
                    modifier = Modifier.fillMaxSize(),
                    userLat = dayPoints.lastOrNull()?.latitude,
                    userLng = dayPoints.lastOrNull()?.longitude,
                    routePoints = routeCoords,
                    cameraTarget = cameraTarget
                )
            }
        }

        // Travel Stats Row
        item {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                StatCard(
                    label = "Distance",
                    value = DeviceStatusHelper.formatDistance(totalDistanceMeters),
                    modifier = Modifier.weight(1f)
                )
                StatCard(
                    label = "Duration",
                    value = DeviceStatusHelper.formatDuration(durationMs),
                    modifier = Modifier.weight(1f)
                )
                StatCard(
                    label = "Waypoints",
                    value = "${dayPoints.size}",
                    modifier = Modifier.weight(1f)
                )
            }
        }

        if (dayPoints.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    shape = MaterialTheme.shapes.large
                ) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Text("No records for $selectedDay", style = MaterialTheme.typography.titleMedium)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "GPS points recorded while using the map or background tracking appear here privately.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(dayPoints.reversed(), key = { it.id }) { point ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = timeFormatter.format(Date(point.capturedAtMs)),
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "%.5f, %.5f • ±%dm",
                                    point.latitude,
                                    point.longitude,
                                    point.accuracyMeters.toInt()
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { onDeletePoint(point.id) }) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = "Delete record")
                        }
                    }
                }
            }
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("Clear Entire Location History?") },
            text = { Text("All locally stored location history records will be permanently removed.") },
            confirmButton = {
                Button(
                    onClick = {
                        onClearAll()
                        showClearDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SosCrimson)
                ) {
                    Text("Clear All")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showRetentionDialog) {
        AlertDialog(
            onDismissRequest = { showRetentionDialog = false },
            title = { Text("History Retention Window") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(7, 30, 90, 365).forEach { days ->
                        OutlinedButton(
                            onClick = {
                                onSetRetentionDays(days)
                                showRetentionDialog = false
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Keep $days days")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showRetentionDialog = false }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun StatCard(label: String, value: String, modifier: Modifier = Modifier) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = MaterialTheme.shapes.medium,
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium
            )
        }
    }
}
