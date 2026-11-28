package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.local.OfflineMapRegionMetaEntity
import com.example.data.remote.PlaceSearchResult
import com.example.location.DeviceStatusHelper
import com.example.ui.components.MapBoundsPreview
import com.example.ui.components.WaypointMapView
import com.example.ui.theme.SosCrimson
import com.example.ui.theme.StatusDelayed
import com.example.ui.theme.StatusLive
import com.example.ui.viewmodel.CurrentFix

@Composable
fun OfflineMapsScreen(
    myFix: CurrentFix,
    searchResults: List<PlaceSearchResult>,
    isSearching: Boolean,
    downloadedRegions: List<OfflineMapRegionMetaEntity>,
    onSearchPlaces: (String) -> Unit,
    onDownloadRegion: (String, Double, Double, Double, Double, Double, Double) -> Unit,
    onRenameRegion: (Long, String) -> Unit,
    onDeleteRegion: (Long) -> Unit
) {
    val context = LocalContext.current
    val hasLocation = remember {
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
    }

    var searchQuery by remember { mutableStateOf("") }
    var selectedPlace by remember { mutableStateOf<PlaceSearchResult?>(null) }
    var customRegionName by remember { mutableStateOf("") }
    var maxZoom by remember { mutableDoubleStateOf(14.0) }

    var activeViewerRegion by remember { mutableStateOf<OfflineMapRegionMetaEntity?>(null) }
    var renameTarget by remember { mutableStateOf<OfflineMapRegionMetaEntity?>(null) }
    var renameText by remember { mutableStateOf("") }

    val totalStorageBytes = remember(downloadedRegions) {
        downloadedRegions.sumOf { it.sizeBytes }
    }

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
                    Text("Offline Maps", style = MaterialTheme.typography.headlineMedium)
                    Text(
                        text = "${downloadedRegions.size} saved areas • ${DeviceStatusHelper.formatBytes(totalStorageBytes)} used",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // City / Area Search Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = MaterialTheme.shapes.large
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Find an Area to Download", style = MaterialTheme.typography.titleMedium)
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Search city, trail, or district") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("offline_search_input")
                        )
                        Button(
                            onClick = { onSearchPlaces(searchQuery) },
                            enabled = searchQuery.trim().length >= 2 && !isSearching,
                            modifier = Modifier.testTag("offline_search_button")
                        ) {
                            if (isSearching) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Default.Search, contentDescription = "Search places")
                            }
                        }
                    }

                    if (myFix.hasFix) {
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = {
                                val delta = 0.045
                                selectedPlace = PlaceSearchResult(
                                    title = "Current GPS Area",
                                    subtitle = String.format("%.4f, %.4f", myFix.latitude, myFix.longitude),
                                    centerLat = myFix.latitude,
                                    centerLng = myFix.longitude,
                                    north = (myFix.latitude + delta).coerceIn(-85.0, 85.0),
                                    south = (myFix.latitude - delta).coerceIn(-85.0, 85.0),
                                    east = (myFix.longitude + delta).coerceIn(-179.9, 179.9),
                                    west = (myFix.longitude - delta).coerceIn(-179.9, 179.9)
                                )
                                customRegionName = "My Local Area"
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.MyLocation, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Select Current GPS Area")
                        }
                    }
                }
            }
        }

        // Search Results
        if (searchResults.isNotEmpty() && selectedPlace == null) {
            items(searchResults) { place ->
                Card(
                    onClick = {
                        selectedPlace = place
                        customRegionName = place.title
                    },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Map,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(place.title, style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = place.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text("Select", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }

        // Selected Region Preview & Download Card
        selectedPlace?.let { place ->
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
                            Text("Region Preview", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            IconButton(onClick = { selectedPlace = null }) {
                                Icon(Icons.Default.Close, contentDescription = "Close preview")
                            }
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(200.dp)
                                .clip(MaterialTheme.shapes.medium)
                        ) {
                            WaypointMapView(
                                modifier = Modifier.fillMaxSize(),
                                boundsPreview = MapBoundsPreview(
                                    north = place.north,
                                    south = place.south,
                                    east = place.east,
                                    west = place.west
                                )
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        OutlinedTextField(
                            value = customRegionName,
                            onValueChange = { customRegionName = it },
                            label = { Text("Map Name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text("Detail Level", style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = maxZoom == 13.0,
                                onClick = { maxZoom = 13.0 },
                                label = { Text("Overview (z13)") }
                            )
                            FilterChip(
                                selected = maxZoom == 14.0,
                                onClick = { maxZoom = 14.0 },
                                label = { Text("Standard (z14)") }
                            )
                            FilterChip(
                                selected = maxZoom == 15.0,
                                onClick = { maxZoom = 15.0 },
                                label = { Text("Detailed (z15)") }
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Button(
                            onClick = {
                                onDownloadRegion(
                                    customRegionName.ifBlank { place.title },
                                    place.north,
                                    place.south,
                                    place.east,
                                    place.west,
                                    10.0,
                                    maxZoom
                                )
                                selectedPlace = null
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("download_offline_region_button")
                        ) {
                            Icon(Icons.Default.CloudDownload, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Download for Offline Use")
                        }
                    }
                }
            }
        }

        // Downloaded Offline Maps List
        item {
            Text(
                text = "Downloaded Regions",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(top = 6.dp)
            )
        }

        if (downloadedRegions.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = MaterialTheme.shapes.large
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(20.dp)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.img_offline_empty),
                            contentDescription = "No offline maps saved",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp)
                                .clip(MaterialTheme.shapes.medium)
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Text("No Offline Maps Saved", style = MaterialTheme.typography.titleMedium)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Search a city or select your current GPS area above to store vector map tiles locally for zero-internet navigation.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(downloadedRegions, key = { it.regionId }) { region ->
                val progress = if (region.requiredResources > 0L) {
                    (region.completedResources.toFloat() / region.requiredResources.toFloat()).coerceIn(0f, 1f)
                } else 0f
                val pct = (progress * 100f).toInt()
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = MaterialTheme.shapes.large
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(region.name, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "${region.downloadState} • ${DeviceStatusHelper.formatBytes(region.sizeBytes)} • z${region.minZoom.toInt()}-${region.maxZoom.toInt()}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = when (region.downloadState) {
                                        "COMPLETE" -> StatusLive
                                        "ERROR" -> SosCrimson
                                        else -> StatusDelayed
                                    }
                                )
                            }
                            IconButton(onClick = {
                                renameTarget = region
                                renameText = region.name
                            }) {
                                Icon(Icons.Default.Edit, contentDescription = "Rename offline map")
                            }
                            IconButton(onClick = { onDeleteRegion(region.regionId) }) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = "Delete offline map", tint = SosCrimson)
                            }
                        }

                        if (region.downloadState == "DOWNLOADING") {
                            Spacer(modifier = Modifier.height(8.dp))
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "$pct% (${region.completedResources}/${region.requiredResources} resources)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Spacer(modifier = Modifier.height(10.dp))
                        Button(
                            onClick = { activeViewerRegion = region },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Open Offline Map")
                        }
                    }
                }
            }
        }
    }

    // Rename Dialog
    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename Offline Map") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRenameRegion(target.regionId, renameText)
                        renameTarget = null
                    },
                    enabled = renameText.trim().isNotEmpty()
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Cancel") }
            }
        )
    }

    // Full-screen Offline Map Viewer (works without internet!)
    activeViewerRegion?.let { region ->
        Dialog(
            onDismissRequest = { activeViewerRegion = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(modifier = Modifier.fillMaxSize()) {
                Box(modifier = Modifier.fillMaxSize()) {
                    WaypointMapView(
                        modifier = Modifier.fillMaxSize(),
                        styleUrl = region.styleUrl,
                        hasLocationPermission = hasLocation,
                        userLat = myFix.latitude.takeIf { myFix.hasFix },
                        userLng = myFix.longitude.takeIf { myFix.hasFix },
                        boundsPreview = MapBoundsPreview(
                            north = region.north,
                            south = region.south,
                            east = region.east,
                            west = region.west
                        )
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                        shape = MaterialTheme.shapes.large,
                        tonalElevation = 6.dp,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .statusBarsPadding()
                            .padding(14.dp)
                            .fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(region.name, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "Offline Viewer • ${DeviceStatusHelper.formatBytes(region.sizeBytes)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = StatusLive
                                )
                            }
                            IconButton(onClick = { activeViewerRegion = null }) {
                                Icon(Icons.Default.Close, contentDescription = "Close offline viewer")
                            }
                        }
                    }
                }
            }
        }
    }
}
