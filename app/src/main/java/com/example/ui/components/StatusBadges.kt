package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Battery2Bar
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.GpsOff
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.data.model.LocationFreshness
import com.example.ui.theme.StatusDelayed
import com.example.ui.theme.StatusLive
import com.example.ui.theme.StatusOffline

@Composable
fun UserAvatar(
    name: String,
    photoUrl: String?,
    size: Dp = 44.dp,
    ringColor: Color? = null
) {
    val initials = name.trim().split(" ")
        .mapNotNull { it.firstOrNull()?.uppercaseChar() }
        .take(2)
        .joinToString("")
        .ifBlank { "W" }

    val borderMod = if (ringColor != null) {
        Modifier.border(2.5.dp, ringColor, CircleShape)
    } else Modifier

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primaryContainer)
            .then(borderMod)
    ) {
        if (!photoUrl.isNullOrBlank()) {
            AsyncImage(
                model = photoUrl,
                contentDescription = "$name avatar",
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(size).clip(CircleShape)
            )
        } else {
            Text(
                text = initials,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
    }
}

@Composable
fun FreshnessChip(freshness: LocationFreshness) {
    val (label, color) = when (freshness) {
        LocationFreshness.LIVE -> "LIVE" to StatusLive
        LocationFreshness.DELAYED -> "DELAYED" to StatusDelayed
        LocationFreshness.PAUSED -> "PAUSED" to StatusOffline
        LocationFreshness.UNAVAILABLE -> "UNAVAILABLE" to StatusOffline
    }
    Surface(
        color = color.copy(alpha = 0.16f),
        shape = CircleShape
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(color)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = color
            )
        }
    }
}

@Composable
fun TelemetryChipRow(
    batteryPercent: Int,
    batteryLow: Boolean,
    batteryShared: Boolean,
    online: Boolean,
    gpsAvailable: Boolean,
    accuracyMeters: Double?
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            color = if (online) StatusLive.copy(alpha = 0.14f) else StatusOffline.copy(alpha = 0.16f),
            shape = CircleShape
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
            ) {
                Icon(
                    imageVector = if (online) Icons.Default.Wifi else Icons.Default.CloudOff,
                    contentDescription = if (online) "Online" else "Offline",
                    tint = if (online) StatusLive else StatusOffline,
                    modifier = Modifier.size(13.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = if (online) "Online" else "Offline",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (online) StatusLive else StatusOffline
                )
            }
        }

        if (batteryShared && batteryPercent >= 0) {
            val bColor = if (batteryLow) StatusDelayed else MaterialTheme.colorScheme.onSurfaceVariant
            Surface(
                color = if (batteryLow) StatusDelayed.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant,
                shape = CircleShape
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                ) {
                    Icon(
                        imageVector = if (batteryLow) Icons.Default.Battery2Bar else Icons.Default.BatteryFull,
                        contentDescription = "Battery $batteryPercent%",
                        tint = bColor,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = if (batteryLow) "$batteryPercent% Low" else "$batteryPercent%",
                        style = MaterialTheme.typography.labelSmall,
                        color = bColor
                    )
                }
            }
        }

        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = CircleShape
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
            ) {
                Icon(
                    imageVector = if (gpsAvailable) Icons.Default.GpsFixed else Icons.Default.GpsOff,
                    contentDescription = if (gpsAvailable) "GPS active" else "GPS unavailable",
                    tint = if (gpsAvailable) MaterialTheme.colorScheme.primary else StatusOffline,
                    modifier = Modifier.size(13.dp)
                )
                if (accuracyMeters != null && accuracyMeters > 0.0) {
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = "±${accuracyMeters.toInt()}m",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
