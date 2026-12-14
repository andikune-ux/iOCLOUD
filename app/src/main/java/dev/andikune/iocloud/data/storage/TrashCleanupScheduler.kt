package dev.andikune.iocloud.data.storage

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

object TrashCleanupScheduler {
    private const val UNIQUE_WORK_NAME = "iocloud_trash_cleanup_30_days"

    fun ensureScheduled(context: Context) {
        val request = PeriodicWorkRequestBuilder<TrashCleanupWorker>(
            15, TimeUnit.MINUTES
        ).build()

        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }
}
