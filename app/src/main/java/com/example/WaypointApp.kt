package com.example

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import com.example.location.LocationSyncCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.maplibre.android.MapLibre

class WaypointApp : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    companion object {
        const val CHANNEL_TRACKING = "waypoint_tracking_channel"
        const val CHANNEL_SOS = "waypoint_sos_channel"
    }

    override fun onCreate() {
        super.onCreate()
        MapLibre.getInstance(this)
        createNotificationChannels()
        registerNetworkReconnectSync()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val trackingChannel = NotificationChannel(
                CHANNEL_TRACKING,
                "Background Location Sharing",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Persistent notification while Waypoint shares your live location."
            }
            val sosChannel = NotificationChannel(
                CHANNEL_SOS,
                "Emergency SOS & Check-Ins",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Critical alerts for SOS deliveries and safety check-in reminders."
            }
            nm.createNotificationChannel(trackingChannel)
            nm.createNotificationChannel(sosChannel)
        }
    }

    private fun registerNetworkReconnectSync() {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        cm.registerNetworkCallback(request, object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                appScope.launch {
                    LocationSyncCoordinator(this@WaypointApp).flushPendingSync()
                }
            }
        })
    }
}
