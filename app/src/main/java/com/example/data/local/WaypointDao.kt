package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface LocationHistoryDao {
    @Query("SELECT * FROM location_history_points WHERE userId = :userId ORDER BY capturedAtMs DESC")
    fun observeAllHistory(userId: String): Flow<List<LocationHistoryEntity>>

    @Query("SELECT * FROM location_history_points WHERE userId = :userId AND dayKey = :dayKey ORDER BY capturedAtMs ASC")
    fun observeHistoryByDay(userId: String, dayKey: String): Flow<List<LocationHistoryEntity>>

    @Query("SELECT DISTINCT dayKey FROM location_history_points WHERE userId = :userId ORDER BY dayKey DESC")
    fun observeAvailableDays(userId: String): Flow<List<String>>

    @Query("SELECT * FROM location_history_points WHERE userId = :userId ORDER BY capturedAtMs DESC LIMIT 1")
    suspend fun getLatestPoint(userId: String): LocationHistoryEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPoint(point: LocationHistoryEntity): Long

    @Query("DELETE FROM location_history_points WHERE userId = :userId AND id = :pointId")
    suspend fun deletePoint(userId: String, pointId: Long)

    @Query("DELETE FROM location_history_points WHERE userId = :userId")
    suspend fun clearAllForUser(userId: String)

    @Query("DELETE FROM location_history_points WHERE userId = :userId AND capturedAtMs < :cutoffMs")
    suspend fun deleteOlderThan(userId: String, cutoffMs: Long)
}

@Dao
interface SyncQueueDao {
    @Query("SELECT COUNT(*) FROM pending_location_sync WHERE userId = :userId")
    fun observePendingLocationCount(userId: String): Flow<Int>

    @Query("SELECT * FROM pending_location_sync WHERE userId = :userId ORDER BY capturedAtMs ASC")
    suspend fun getPendingLocations(userId: String): List<PendingLocationSyncEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun enqueueLocation(item: PendingLocationSyncEntity): Long

    @Query("DELETE FROM pending_location_sync WHERE id IN (:ids)")
    suspend fun deleteSyncedLocations(ids: List<Long>)

    @Query("UPDATE pending_location_sync SET retryCount = retryCount + 1 WHERE id = :id")
    suspend fun incrementRetry(id: Long)

    @Query("SELECT * FROM pending_sos_queue WHERE senderUid = :userId ORDER BY createdAtMs DESC")
    fun observePendingSos(userId: String): Flow<List<PendingSosEntity>>

    @Query("SELECT * FROM pending_sos_queue WHERE senderUid = :userId AND deliveryState IN ('QUEUED_OFFLINE', 'SENDING', 'FAILED')")
    suspend fun getUnsentSos(userId: String): List<PendingSosEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSos(item: PendingSosEntity)

    @Query("UPDATE pending_sos_queue SET deliveryState = :state, deliveredAtMs = :deliveredAtMs, lastError = :lastError WHERE alertId = :alertId")
    suspend fun updateSosState(alertId: String, state: String, deliveredAtMs: Long?, lastError: String?)

    @Query("DELETE FROM pending_location_sync WHERE userId = :userId")
    suspend fun clearLocationsForUser(userId: String)

    @Query("DELETE FROM pending_sos_queue WHERE senderUid = :userId")
    suspend fun clearSosForUser(userId: String)
}

@Dao
interface CachedFriendDao {
    @Query("SELECT * FROM cached_friend_locations WHERE ownerUid = :ownerUid ORDER BY displayName ASC")
    fun observeCachedFriends(ownerUid: String): Flow<List<CachedFriendLocationEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<CachedFriendLocationEntity>)

    @Query("DELETE FROM cached_friend_locations WHERE ownerUid = :ownerUid")
    suspend fun clearForOwner(ownerUid: String)
}

@Dao
interface OfflineMapMetaDao {
    @Query("SELECT * FROM offline_map_regions ORDER BY createdAtMs DESC")
    fun observeRegions(): Flow<List<OfflineMapRegionMetaEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRegion(region: OfflineMapRegionMetaEntity)

    @Query("UPDATE offline_map_regions SET name = :newName WHERE regionId = :regionId")
    suspend fun renameRegion(regionId: Long, newName: String)

    @Query("DELETE FROM offline_map_regions WHERE regionId = :regionId")
    suspend fun deleteRegion(regionId: Long)
}
