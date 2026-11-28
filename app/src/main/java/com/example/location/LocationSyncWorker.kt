package com.example.location

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

class LocationSyncWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val coordinator = LocationSyncCoordinator(applicationContext)
        val ok = coordinator.flushPendingSync()
        return if (ok) Result.success() else Result.retry()
    }
}
