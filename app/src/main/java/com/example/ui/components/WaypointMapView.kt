package com.example.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.model.LiveLocation
import com.example.data.model.LocationFreshness
import com.example.data.offline.OfflineMapManager
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.location.modes.CameraMode
import org.maplibre.android.location.modes.RenderMode
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import org.maplibre.geojson.Polygon

data class MapBoundsPreview(
    val north: Double,
    val south: Double,
    val east: Double,
    val west: Double
)

@SuppressLint("MissingPermission")
@Composable
fun WaypointMapView(
    modifier: Modifier = Modifier,
    styleUrl: String = OfflineMapManager.OFFLINE_COMPATIBLE_STYLE_URL,
    hasLocationPermission: Boolean = false,
    userLat: Double? = null,
    userLng: Double? = null,
    friends: List<LiveLocation> = emptyList(),
    routePoints: List<Pair<Double, Double>> = emptyList(),
    boundsPreview: MapBoundsPreview? = null,
    cameraTarget: Triple<Double, Double, Double>? = null, // lat, lng, zoom
    onFriendMarkerClick: (LiveLocation) -> Unit = {},
    onMapReady: (MapLibreMap) -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val mapView = remember {
        MapView(context).apply {
            onCreate(Bundle())
        }
    }
    var mapLibreMap by remember { mutableStateOf<MapLibreMap?>(null) }
    var loadedStyle by remember { mutableStateOf<Style?>(null) }

    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                Lifecycle.Event.ON_DESTROY -> mapView.onDestroy()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onDestroy()
        }
    }

    LaunchedEffect(styleUrl, mapLibreMap) {
        val map = mapLibreMap ?: return@LaunchedEffect
        map.setStyle(styleUrl) { style ->
            loadedStyle = style
            if (hasLocationPermission) {
                enableUserLocationComponent(context, map, style)
            }
            updateOverlays(
                style = style,
                userLat = userLat,
                userLng = userLng,
                friends = friends,
                routePoints = routePoints,
                boundsPreview = boundsPreview
            )
        }
    }

    LaunchedEffect(hasLocationPermission, mapLibreMap, loadedStyle) {
        val map = mapLibreMap ?: return@LaunchedEffect
        val style = loadedStyle ?: return@LaunchedEffect
        if (hasLocationPermission) {
            enableUserLocationComponent(context, map, style)
        }
    }

    LaunchedEffect(userLat, userLng, friends, routePoints, boundsPreview, loadedStyle) {
        val style = loadedStyle ?: return@LaunchedEffect
        updateOverlays(
            style = style,
            userLat = userLat,
            userLng = userLng,
            friends = friends,
            routePoints = routePoints,
            boundsPreview = boundsPreview
        )
    }

    LaunchedEffect(cameraTarget, mapLibreMap) {
        val map = mapLibreMap ?: return@LaunchedEffect
        val target = cameraTarget ?: return@LaunchedEffect
        map.animateCamera(
            CameraUpdateFactory.newLatLngZoom(LatLng(target.first, target.second), target.third),
            650
        )
    }

    LaunchedEffect(boundsPreview, mapLibreMap) {
        val map = mapLibreMap ?: return@LaunchedEffect
        val preview = boundsPreview ?: return@LaunchedEffect
        val bounds = LatLngBounds.Builder()
            .include(LatLng(preview.north, preview.east))
            .include(LatLng(preview.south, preview.west))
            .build()
        map.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, 64), 600)
    }

    AndroidView(
        factory = {
            mapView.apply {
                getMapAsync { map ->
                    mapLibreMap = map
                    map.uiSettings.isCompassEnabled = true
                    map.uiSettings.isAttributionEnabled = false
                    map.uiSettings.isLogoEnabled = false
                    map.addOnMapClickListener { latLng ->
                        val screenPoint = map.projection.toScreenLocation(latLng)
                        val hitFeatures = map.queryRenderedFeatures(screenPoint, LAYER_FRIENDS)
                        val tappedUid = hitFeatures.firstOrNull()?.getStringProperty("uid")
                        if (tappedUid != null) {
                            friends.firstOrNull { it.userId == tappedUid }?.let(onFriendMarkerClick)
                            true
                        } else {
                            false
                        }
                    }
                    map.setStyle(styleUrl) { style ->
                        loadedStyle = style
                        if (hasLocationPermission) {
                            enableUserLocationComponent(context, map, style)
                        }
                        updateOverlays(
                            style = style,
                            userLat = userLat,
                            userLng = userLng,
                            friends = friends,
                            routePoints = routePoints,
                            boundsPreview = boundsPreview
                        )
                    }
                    onMapReady(map)
                }
            }
        },
        modifier = modifier
    )
}

@SuppressLint("MissingPermission")
private fun enableUserLocationComponent(context: Context, map: MapLibreMap, style: Style) {
    runCatching {
        val lc = map.locationComponent
        if (!lc.isLocationComponentActivated) {
            val options = LocationComponentActivationOptions.builder(context, style)
                .useDefaultLocationEngine(true)
                .build()
            lc.activateLocationComponent(options)
        }
        lc.isLocationComponentEnabled = true
        lc.cameraMode = CameraMode.NONE
        lc.renderMode = RenderMode.COMPASS
    }
}

private const val SRC_USER = "wp-user-src"
private const val LAYER_USER_GLOW = "wp-user-glow"
private const val LAYER_USER_DOT = "wp-user-dot"
private const val SRC_FRIENDS = "wp-friends-src"
private const val LAYER_FRIENDS = "wp-friends-layer"
private const val SRC_ROUTE = "wp-route-src"
private const val LAYER_ROUTE = "wp-route-layer"
private const val SRC_BOUNDS = "wp-bounds-src"
private const val LAYER_BOUNDS_FILL = "wp-bounds-fill"
private const val LAYER_BOUNDS_LINE = "wp-bounds-line"

private fun updateOverlays(
    style: Style,
    userLat: Double?,
    userLng: Double?,
    friends: List<LiveLocation>,
    routePoints: List<Pair<Double, Double>>,
    boundsPreview: MapBoundsPreview?
) {
    // 1. Offline region bounding box preview
    val boundsFeatures = if (boundsPreview != null) {
        val ring = listOf(
            Point.fromLngLat(boundsPreview.west, boundsPreview.north),
            Point.fromLngLat(boundsPreview.east, boundsPreview.north),
            Point.fromLngLat(boundsPreview.east, boundsPreview.south),
            Point.fromLngLat(boundsPreview.west, boundsPreview.south),
            Point.fromLngLat(boundsPreview.west, boundsPreview.north)
        )
        FeatureCollection.fromFeatures(arrayOf(Feature.fromGeometry(Polygon.fromLngLats(listOf(ring)))))
    } else {
        FeatureCollection.fromFeatures(emptyArray())
    }
    val existingBoundsSrc = style.getSourceAs<GeoJsonSource>(SRC_BOUNDS)
    if (existingBoundsSrc == null) {
        style.addSource(GeoJsonSource(SRC_BOUNDS, boundsFeatures))
        style.addLayer(
            FillLayer(LAYER_BOUNDS_FILL, SRC_BOUNDS).withProperties(
                PropertyFactory.fillColor("#14B8A6"),
                PropertyFactory.fillOpacity(0.18f)
            )
        )
        style.addLayer(
            LineLayer(LAYER_BOUNDS_LINE, SRC_BOUNDS).withProperties(
                PropertyFactory.lineColor("#0D9488"),
                PropertyFactory.lineWidth(2.5f)
            )
        )
    } else {
        existingBoundsSrc.setGeoJson(boundsFeatures)
    }

    // 2. Route polyline for location history
    val routeFeatures = if (routePoints.size >= 2) {
        val pts = routePoints.map { Point.fromLngLat(it.second, it.first) }
        FeatureCollection.fromFeatures(arrayOf(Feature.fromGeometry(LineString.fromLngLats(pts))))
    } else {
        FeatureCollection.fromFeatures(emptyArray())
    }
    val existingRouteSrc = style.getSourceAs<GeoJsonSource>(SRC_ROUTE)
    if (existingRouteSrc == null) {
        style.addSource(GeoJsonSource(SRC_ROUTE, routeFeatures))
        style.addLayer(
            LineLayer(LAYER_ROUTE, SRC_ROUTE).withProperties(
                PropertyFactory.lineColor("#0D9488"),
                PropertyFactory.lineWidth(4.5f),
                PropertyFactory.lineOpacity(0.9f)
            )
        )
    } else {
        existingRouteSrc.setGeoJson(routeFeatures)
    }

    // 3. User fallback GPS puck (guarantees visibility even without LocationEngine in offline mode)
    val userCollection = if (userLat != null && userLng != null && (userLat != 0.0 || userLng != 0.0)) {
        FeatureCollection.fromFeatures(
            arrayOf(Feature.fromGeometry(Point.fromLngLat(userLng, userLat)))
        )
    } else {
        FeatureCollection.fromFeatures(emptyArray())
    }
    val existingUserSrc = style.getSourceAs<GeoJsonSource>(SRC_USER)
    if (existingUserSrc == null) {
        style.addSource(GeoJsonSource(SRC_USER, userCollection))
        style.addLayer(
            CircleLayer(LAYER_USER_GLOW, SRC_USER).withProperties(
                PropertyFactory.circleRadius(14f),
                PropertyFactory.circleColor("#2DD4BF"),
                PropertyFactory.circleOpacity(0.28f)
            )
        )
        style.addLayer(
            CircleLayer(LAYER_USER_DOT, SRC_USER).withProperties(
                PropertyFactory.circleRadius(7f),
                PropertyFactory.circleColor("#0D9488"),
                PropertyFactory.circleStrokeWidth(2.5f),
                PropertyFactory.circleStrokeColor("#FFFFFF")
            )
        )
    } else {
        existingUserSrc.setGeoJson(userCollection)
    }

    // 4. Connected Friend Markers with initials + freshness status ring
    val now = System.currentTimeMillis()
    val friendFeatures = friends.filter { it.latitude != 0.0 || it.longitude != 0.0 }.map { friend ->
        val freshness = friend.freshness(now)
        val iconKey = "friend_${friend.userId}_${freshness.name}"
        if (style.getImage(iconKey) == null) {
            style.addImage(iconKey, createFriendMarkerBitmap(friend.displayName, freshness))
        }
        Feature.fromGeometry(Point.fromLngLat(friend.longitude, friend.latitude)).apply {
            addStringProperty("uid", friend.userId)
            addStringProperty("icon", iconKey)
        }
    }
    val friendsCollection = FeatureCollection.fromFeatures(friendFeatures)
    val existingFriendsSrc = style.getSourceAs<GeoJsonSource>(SRC_FRIENDS)
    if (existingFriendsSrc == null) {
        style.addSource(GeoJsonSource(SRC_FRIENDS, friendsCollection))
        style.addLayer(
            SymbolLayer(LAYER_FRIENDS, SRC_FRIENDS).withProperties(
                PropertyFactory.iconImage("{icon}"),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true),
                PropertyFactory.iconAnchor("bottom")
            )
        )
    } else {
        existingFriendsSrc.setGeoJson(friendsCollection)
    }
}

private fun createFriendMarkerBitmap(name: String, freshness: LocationFreshness): Bitmap {
    val width = 180
    val height = 148
    val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)

    val ringColor = when (freshness) {
        LocationFreshness.LIVE -> android.graphics.Color.parseColor("#10B981")
        LocationFreshness.DELAYED -> android.graphics.Color.parseColor("#F59E0B")
        LocationFreshness.PAUSED -> android.graphics.Color.parseColor("#64748B")
        LocationFreshness.UNAVAILABLE -> android.graphics.Color.parseColor("#64748B")
    }

    val cx = width / 2f
    val cy = 46f
    val outerRadius = 34f

    // Shadow/Outer Ring
    val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ringColor }
    canvas.drawCircle(cx, cy, outerRadius, ringPaint)

    // Inner Avatar Circle
    val innerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.parseColor("#0F172A")
    }
    canvas.drawCircle(cx, cy, outerRadius - 5f, innerPaint)

    // Initials
    val initials = name.trim().split(" ")
        .mapNotNull { it.firstOrNull()?.uppercaseChar() }
        .take(2)
        .joinToString("")
        .ifBlank { "?" }
    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        textSize = 26f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    val textY = cy - (textPaint.descent() + textPaint.ascent()) / 2f
    canvas.drawText(initials, cx, textY, textPaint)

    // Pointer triangle
    val path = android.graphics.Path().apply {
        moveTo(cx - 10f, cy + outerRadius - 4f)
        lineTo(cx + 10f, cy + outerRadius - 4f)
        lineTo(cx, cy + outerRadius + 12f)
        close()
    }
    canvas.drawPath(path, ringPaint)

    // Name pill below pin
    val shortName = name.trim().take(12)
    val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        textSize = 21f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    val labelWidth = labelPaint.measureText(shortName) + 24f
    val pillRect = RectF(cx - labelWidth / 2f, 98f, cx + labelWidth / 2f, 134f)
    val pillBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.parseColor("#E60F172A")
    }
    canvas.drawRoundRect(pillRect, 14f, 14f, pillBg)
    val labelY = pillRect.centerY() - (labelPaint.descent() + labelPaint.ascent()) / 2f
    canvas.drawText(shortName, cx, labelY, labelPaint)

    return bmp
}
