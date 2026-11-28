package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        LocationHistoryEntity::class,
        PendingLocationSyncEntity::class,
        PendingSosEntity::class,
        CachedFriendLocationEntity::class,
        OfflineMapRegionMetaEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class WaypointDatabase : RoomDatabase() {
    abstract fun locationHistoryDao(): LocationHistoryDao
    abstract fun syncQueueDao(): SyncQueueDao
    abstract fun cachedFriendDao(): CachedFriendDao
    abstract fun offlineMapMetaDao(): OfflineMapMetaDao

    companion object {
        @Volatile
        private var instance: WaypointDatabase? = null

        fun getInstance(context: Context): WaypointDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    WaypointDatabase::class.java,
                    "waypoint_local.db"
                ).fallbackToDestructiveMigration(dropAllTables = true).build().also { instance = it }
            }
    }
}
