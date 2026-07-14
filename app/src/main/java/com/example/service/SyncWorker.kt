package com.example.service

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.MyApplication

class SyncWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as MyApplication).container
        val syncRepo = container.syncRepository

        if (container.preferencesManager.mqttEnabled && container.preferencesManager.mqttDualMode) {
            try {
                syncRepo.forwardPendingMqtt()
            } catch (e: Exception) {
                android.util.Log.e("SyncWorker", "Failed to forward MQTT readings: ${e.message}")
            }
        }

        val result = syncRepo.syncPendingReadings()
        
        val intervalSecs = container.preferencesManager.syncIntervalSecs
        try {
            val syncWorkRequest = androidx.work.OneTimeWorkRequestBuilder<SyncWorker>()
                    .setConstraints(androidx.work.Constraints.Builder().setRequiredNetworkType(androidx.work.NetworkType.CONNECTED).build())
                    .setInitialDelay(intervalSecs.toLong(), java.util.concurrent.TimeUnit.SECONDS)
                    .build()

            androidx.work.WorkManager.getInstance(applicationContext).enqueueUniqueWork(
                "EdgeSyncWorker_Periodic",
                androidx.work.ExistingWorkPolicy.REPLACE,
                syncWorkRequest
            )
        } catch (e: Exception) {
            android.util.Log.e("SyncWorker", "Failed to schedule next periodic sync: ${e.message}")
        }
        
        return if (result == "Sync successful" || result == "Nothing to sync") {
            Result.success()
        } else {
            Result.retry()
        }
    }
    
    companion object {
        fun enqueue(context: Context) {
            try {
                val constraints = androidx.work.Constraints.Builder()
                    .setRequiredNetworkType(androidx.work.NetworkType.CONNECTED)
                    .build()

                val workRequest = androidx.work.OneTimeWorkRequestBuilder<SyncWorker>()
                    .setConstraints(constraints)
                    .setBackoffCriteria(
                        androidx.work.BackoffPolicy.EXPONENTIAL,
                        2,
                        java.util.concurrent.TimeUnit.SECONDS
                    )
                    .build()

                androidx.work.WorkManager.getInstance(context).enqueueUniqueWork(
                    "SyncWorker",
                    androidx.work.ExistingWorkPolicy.KEEP,
                    workRequest
                )
            } catch (e: Exception) {
                android.util.Log.e("SyncWorker", "Failed to enqueue initial SyncWorker: ${e.message}")
            }
        }
    }
}
