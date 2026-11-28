package com.example.data.offline

import android.content.Context
import android.util.Log
import com.example.data.local.OfflineMapMetaDao
import com.example.data.local.OfflineMapRegionMetaEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.maplibre.android.MapLibre
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.offline.OfflineRegion
import org.maplibre.android.offline.OfflineRegionError
import org.maplibre.android.offline.OfflineRegionStatus
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition

class OfflineMapManager(
    context: Context,
    private val metaDao: OfflineMapMetaDao
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    companion object {
        const val OFFLINE_COMPATIBLE_STYLE_URL = "https://tiles.openfreemap.org/styles/liberty"
        private const val TAG = "OfflineMapManager"
    }

    init {
        MapLibre.getInstance(appContext)
    }

    private val offlineManager: OfflineManager by lazy {
        OfflineManager.getInstance(appContext).apply {
            setOfflineMapboxTileCountLimit(6000L)
        }
    }

    val regions: Flow<List<OfflineMapRegionMetaEntity>> = metaDao.observeRegions()

    fun syncRegionsFromNativeDb() {
        offlineManager.listOfflineRegions(object : OfflineManager.ListOfflineRegionsCallback {
            override fun onList(offlineRegions: Array<OfflineRegion>?) {
                val list = offlineRegions ?: return
                list.forEach { region ->
                    val def = region.definition as? OfflineTilePyramidRegionDefinition ?: return@forEach
                    val bounds = def.bounds ?: return@forEach
                    val name = parseRegionName(region.metadata) ?: "Offline Area #${region.id}"
                    region.getStatus(object : OfflineRegion.OfflineRegionStatusCallback {
                        override fun onStatus(status: OfflineRegionStatus?) {
                            val stateStr = when {
                                status == null -> "PAUSED"
                                status.isComplete -> "COMPLETE"
                                status.downloadState == OfflineRegion.STATE_ACTIVE -> "DOWNLOADING"
                                else -> "PAUSED"
                            }
                            scope.launch {
                                metaDao.upsertRegion(
                                    OfflineMapRegionMetaEntity(
                                        regionId = region.id,
                                        name = name,
                                        styleUrl = def.styleURL ?: OFFLINE_COMPATIBLE_STYLE_URL,
                                        north = bounds.latitudeNorth,
                                        south = bounds.latitudeSouth,
                                        east = bounds.longitudeEast,
                                        west = bounds.longitudeWest,
                                        minZoom = def.minZoom,
                                        maxZoom = def.maxZoom,
                                        completedResources = status?.completedResourceCount ?: 0L,
                                        requiredResources = status?.requiredResourceCount ?: 0L,
                                        sizeBytes = status?.completedResourceSize ?: 0L,
                                        downloadState = stateStr,
                                        createdAtMs = System.currentTimeMillis()
                                    )
                                )
                            }
                        }

                        override fun onError(error: String?) {
                            Log.w(TAG, "Status read error: $error")
                        }
                    })
                }
            }

            override fun onError(error: String) {
                Log.e(TAG, "Failed to list offline regions: $error")
            }
        })
    }

    fun downloadRegion(
        name: String,
        north: Double,
        south: Double,
        east: Double,
        west: Double,
        minZoom: Double = 10.0,
        maxZoom: Double = 14.0,
        onStarted: (Result<Long>) -> Unit = {}
    ) {
        val cleanName = name.trim().ifBlank { "Saved Area" }
        val safeNorth = maxOf(north, south).coerceIn(-85.0, 85.0)
        val safeSouth = minOf(north, south).coerceIn(-85.0, 85.0)
        val safeEast = maxOf(east, west).coerceIn(-179.9, 179.9)
        val safeWest = minOf(east, west).coerceIn(-179.9, 179.9)

        val bounds = LatLngBounds.Builder()
            .include(LatLng(safeNorth, safeEast))
            .include(LatLng(safeSouth, safeWest))
            .build()

        val definition = OfflineTilePyramidRegionDefinition(
            OFFLINE_COMPATIBLE_STYLE_URL,
            bounds,
            minZoom.coerceIn(6.0, 15.0),
            maxZoom.coerceIn(minZoom, 15.0),
            appContext.resources.displayMetrics.density,
            false
        )

        val metadata = JSONObject().apply {
            put("name", cleanName)
        }.toString().toByteArray(Charsets.UTF_8)

        offlineManager.createOfflineRegion(
            definition,
            metadata,
            object : OfflineManager.CreateOfflineRegionCallback {
                override fun onCreate(offlineRegion: OfflineRegion) {
                    val createdAt = System.currentTimeMillis()
                    scope.launch {
                        metaDao.upsertRegion(
                            OfflineMapRegionMetaEntity(
                                regionId = offlineRegion.id,
                                name = cleanName,
                                styleUrl = OFFLINE_COMPATIBLE_STYLE_URL,
                                north = safeNorth,
                                south = safeSouth,
                                east = safeEast,
                                west = safeWest,
                                minZoom = definition.minZoom,
                                maxZoom = definition.maxZoom,
                                completedResources = 0L,
                                requiredResources = 1L,
                                sizeBytes = 0L,
                                downloadState = "DOWNLOADING",
                                createdAtMs = createdAt
                            )
                        )
                    }
                    observeAndStartRegion(offlineRegion, cleanName, definition, safeNorth, safeSouth, safeEast, safeWest, createdAt)
                    onStarted(Result.success(offlineRegion.id))
                }

                override fun onError(error: String) {
                    Log.e(TAG, "createOfflineRegion error: $error")
                    onStarted(Result.failure(IllegalStateException(error)))
                }
            }
        )
    }

    private fun observeAndStartRegion(
        offlineRegion: OfflineRegion,
        name: String,
        definition: OfflineTilePyramidRegionDefinition,
        north: Double,
        south: Double,
        east: Double,
        west: Double,
        createdAt: Long
    ) {
        offlineRegion.setObserver(object : OfflineRegion.OfflineRegionObserver {
            override fun onStatusChanged(status: OfflineRegionStatus) {
                val stateStr = when {
                    status.isComplete -> "COMPLETE"
                    status.downloadState == OfflineRegion.STATE_ACTIVE -> "DOWNLOADING"
                    else -> "PAUSED"
                }
                scope.launch {
                    metaDao.upsertRegion(
                        OfflineMapRegionMetaEntity(
                            regionId = offlineRegion.id,
                            name = name,
                            styleUrl = definition.styleURL ?: OFFLINE_COMPATIBLE_STYLE_URL,
                            north = north,
                            south = south,
                            east = east,
                            west = west,
                            minZoom = definition.minZoom,
                            maxZoom = definition.maxZoom,
                            completedResources = status.completedResourceCount,
                            requiredResources = status.requiredResourceCount,
                            sizeBytes = status.completedResourceSize,
                            downloadState = stateStr,
                            createdAtMs = createdAt
                        )
                    )
                }
                if (status.isComplete) {
                    offlineRegion.setDownloadState(OfflineRegion.STATE_INACTIVE)
                    offlineRegion.setObserver(null)
                }
            }

            override fun onError(error: OfflineRegionError) {
                Log.e(TAG, "OfflineRegion error: ${error.reason} ${error.message}")
                scope.launch {
                    metaDao.upsertRegion(
                        OfflineMapRegionMetaEntity(
                            regionId = offlineRegion.id,
                            name = name,
                            styleUrl = definition.styleURL ?: OFFLINE_COMPATIBLE_STYLE_URL,
                            north = north,
                            south = south,
                            east = east,
                            west = west,
                            minZoom = definition.minZoom,
                            maxZoom = definition.maxZoom,
                            completedResources = 0L,
                            requiredResources = 1L,
                            sizeBytes = 0L,
                            downloadState = "ERROR",
                            createdAtMs = createdAt
                        )
                    )
                }
            }

            override fun mapboxTileCountLimitExceeded(limit: Long) {
                Log.w(TAG, "Tile limit exceeded: $limit")
                offlineRegion.setDownloadState(OfflineRegion.STATE_INACTIVE)
            }
        })
        offlineRegion.setDownloadState(OfflineRegion.STATE_ACTIVE)
    }

    fun renameRegion(regionId: Long, newName: String) {
        val clean = newName.trim().ifBlank { return }
        scope.launch { metaDao.renameRegion(regionId, clean) }
        offlineManager.listOfflineRegions(object : OfflineManager.ListOfflineRegionsCallback {
            override fun onList(offlineRegions: Array<OfflineRegion>?) {
                val target = offlineRegions?.firstOrNull { it.id == regionId } ?: return
                val bytes = JSONObject().apply { put("name", clean) }.toString().toByteArray(Charsets.UTF_8)
                target.updateMetadata(bytes, object : OfflineRegion.OfflineRegionUpdateMetadataCallback {
                    override fun onUpdate(metadata: ByteArray) = Unit
                    override fun onError(error: String) {
                        Log.w(TAG, "Rename metadata error: $error")
                    }
                })
            }

            override fun onError(error: String) = Unit
        })
    }

    fun deleteRegion(regionId: Long) {
        scope.launch { metaDao.deleteRegion(regionId) }
        offlineManager.listOfflineRegions(object : OfflineManager.ListOfflineRegionsCallback {
            override fun onList(offlineRegions: Array<OfflineRegion>?) {
                val target = offlineRegions?.firstOrNull { it.id == regionId } ?: return
                target.setDownloadState(OfflineRegion.STATE_INACTIVE)
                target.delete(object : OfflineRegion.OfflineRegionDeleteCallback {
                    override fun onDelete() = Unit
                    override fun onError(error: String) {
                        Log.w(TAG, "Delete region error: $error")
                    }
                })
            }

            override fun onError(error: String) = Unit
        })
    }

    private fun parseRegionName(metadata: ByteArray?): String? {
        if (metadata == null || metadata.isEmpty()) return null
        return runCatching {
            JSONObject(String(metadata, Charsets.UTF_8)).optString("name").takeIf { it.isNotBlank() }
        }.getOrNull()
    }
}
