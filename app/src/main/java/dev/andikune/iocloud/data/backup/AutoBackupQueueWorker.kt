package dev.andikune.iocloud.data.backup

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.andikune.iocloud.data.telegram.TelegramEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Sequentially uploads gallery items through TelegramEngine's verified iOCLOUD
 * channel pipeline. Failed items are capped at three automatic attempts.
 */
class AutoBackupQueueWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val database = AutoBackupDatabase(applicationContext)
        try {
            var settings = database.settings()
            if (!settings.enabled || settings.stoppedByUser) return@withContext Result.success()
            if (!hasFullGalleryPermission(applicationContext)) return@withContext Result.success()

            // Reconnect only from credentials already stored by the user.
            TelegramEngine.connect(applicationContext)
            val readyDeadline = System.currentTimeMillis() + READY_TIMEOUT_MS
            while (System.currentTimeMillis() < readyDeadline) {
                settings = database.settings()
                if (!settings.enabled || settings.stoppedByUser) return@withContext Result.success()
                val state = TelegramEngine.state.value
                if (state.stage == TelegramEngine.AuthStage.READY && state.channelConnected) break
                if (state.stage == TelegramEngine.AuthStage.ERROR ||
                    state.stage == TelegramEngine.AuthStage.NOT_CONFIGURED
                ) return@withContext Result.retry()
                delay(POLL_INTERVAL_MS)
            }
            val ready = TelegramEngine.state.value
            if (ready.stage != TelegramEngine.AuthStage.READY || !ready.channelConnected) {
                return@withContext Result.retry()
            }

            while (!isStopped) {
                settings = database.settings()
                if (!settings.enabled || settings.stoppedByUser) return@withContext Result.success()

                // Never overlap the user's manual upload/download queue.
                if (TelegramEngine.hasActiveTransfers()) {
                    val manualWaitDeadline = System.currentTimeMillis() + TRANSFER_TIMEOUT_MS
                    while (TelegramEngine.hasActiveTransfers() && !isStopped &&
                        System.currentTimeMillis() < manualWaitDeadline
                    ) {
                        delay(POLL_INTERVAL_MS)
                        settings = database.settings()
                        if (!settings.enabled || settings.stoppedByUser) return@withContext Result.success()
                    }
                    if (TelegramEngine.hasActiveTransfers()) return@withContext Result.retry()
                    continue
                }

                val record = database.recordsWithStatus(
                    AutoBackupDatabase.STATUS_PENDING,
                    AutoBackupDatabase.STATUS_WAITING,
                    AutoBackupDatabase.STATUS_UPLOADING
                ).firstOrNull() ?: return@withContext Result.success()

                if (record.sha256.isNullOrBlank()) {
                    database.updateState(record.sourceId, AutoBackupDatabase.STATUS_WAITING)
                    return@withContext Result.retry()
                }

                val uri = runCatching { Uri.parse(record.sourceUri) }.getOrNull()
                if (uri == null) {
                    failAttempt(database, record)
                    continue
                }

                // Re-hash at the head of the queue. If the source changed while waiting,
                // upload the latest bytes as a new version, preserving old Telegram copies.
                val latestHash = hashContent(uri)
                if (latestHash == null) {
                    failAttempt(database, record)
                    continue
                }
                database.updateContentHash(record.sourceId, latestHash)
                val latest = database.getRecord(record.sourceId) ?: continue
                val currentSettings = database.settings()
                if (!currentSettings.enabled || currentSettings.stoppedByUser) {
                    return@withContext Result.success()
                }

                val priorTransferId = latest.transferHistoryId?.takeIf { it.isNotBlank() }
                if (priorTransferId != null) {
                    AutoBackupForegroundService.start(applicationContext, "Memulihkan upload ${latest.sourceId}", 0)
                    val history = TelegramEngine.state.value.transferHistory.firstOrNull { it.id == priorTransferId }
                    when (history?.status) {
                        "COMPLETED" -> {
                            database.updateState(
                                latest.sourceId,
                                AutoBackupDatabase.STATUS_COMPLETED,
                                telegramMessageId = history.cloudFileId?.substringAfterLast(':')?.toLongOrNull()
                            )
                            continue
                        }
                        "RUNNING" -> {
                            waitForTransfer(priorTransferId)
                            val finished = TelegramEngine.state.value.transferHistory.firstOrNull { it.id == priorTransferId }
                            if (finished?.status == "COMPLETED") {
                                database.updateState(
                                    latest.sourceId,
                                    AutoBackupDatabase.STATUS_COMPLETED,
                                    telegramMessageId = finished.cloudFileId?.substringAfterLast(':')?.toLongOrNull()
                                )
                                continue
                            }
                            if (finished?.status == "FAILED") {
                                failAttempt(database, latest)
                                continue
                            }
                            database.updateState(latest.sourceId, AutoBackupDatabase.STATUS_WAITING)
                            return@withContext Result.retry()
                        }
                        "PAUSED" -> {
                            if (!TelegramEngine.retryUpload(priorTransferId)) {
                                database.updateState(latest.sourceId, AutoBackupDatabase.STATUS_WAITING)
                                return@withContext Result.retry()
                            }
                        }
                        "FAILED", "CANCELLED" -> {
                            failAttempt(database, latest)
                            continue
                        }
                        else -> {
                            // History may not have loaded yet after process recovery.
                            database.updateState(latest.sourceId, AutoBackupDatabase.STATUS_WAITING)
                            return@withContext Result.retry()
                        }
                    }
                    val resumed = waitForTransfer(priorTransferId)
                    when (resumed?.status) {
                        "COMPLETED" -> {
                            database.updateState(
                                latest.sourceId,
                                AutoBackupDatabase.STATUS_COMPLETED,
                                telegramMessageId = resumed.cloudFileId?.substringAfterLast(':')?.toLongOrNull()
                            )
                            continue
                        }
                        "FAILED" -> {
                            failAttempt(database, latest)
                            continue
                        }
                        else -> {
                            database.updateState(latest.sourceId, AutoBackupDatabase.STATUS_WAITING)
                            return@withContext Result.retry()
                        }
                    }
                }

                // Wait for any manual transfer that started while this item was prepared.
                if (TelegramEngine.hasActiveTransfers()) continue
                val caption = buildString {
                    append("iOGaleri Auto Backup")
                    append("\\nSumber: ").append(latest.sourceId)
                    append("\\nVersi: ").append(latest.version)
                    append("\\nSHA-256: ").append(latest.sha256)
                }
                database.updateState(latest.sourceId, AutoBackupDatabase.STATUS_UPLOADING)
                AutoBackupForegroundService.start(applicationContext, "Mengunggah ${latest.sourceId}", 0)
                val transferId = TelegramEngine.uploadAutoBackupFile(uri, caption)
                if (transferId.isNullOrBlank()) {
                    database.updateState(latest.sourceId, AutoBackupDatabase.STATUS_WAITING)
                    return@withContext Result.retry()
                }
                database.updateState(
                    latest.sourceId,
                    AutoBackupDatabase.STATUS_UPLOADING,
                    transferHistoryId = transferId
                )

                val result = waitForTransfer(transferId)
                when (result?.status) {
                    "COMPLETED" -> database.updateState(
                        latest.sourceId,
                        AutoBackupDatabase.STATUS_COMPLETED,
                        telegramMessageId = result.cloudFileId?.substringAfterLast(':')?.toLongOrNull()
                    )
                    "FAILED", "CANCELLED" -> failAttempt(database, latest)
                    else -> {
                        database.updateState(latest.sourceId, AutoBackupDatabase.STATUS_WAITING)
                        return@withContext Result.retry()
                    }
                }
            }
            Result.retry()
        } catch (_: SecurityException) {
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        } finally {
            val finalSettings = runCatching { database.settings() }.getOrNull()
            val remaining = runCatching {
                database.recordsWithStatus(
                    AutoBackupDatabase.STATUS_PENDING,
                    AutoBackupDatabase.STATUS_WAITING,
                    AutoBackupDatabase.STATUS_UPLOADING
                ).isNotEmpty()
            }.getOrDefault(true)
            if (finalSettings?.enabled == false || finalSettings?.stoppedByUser == true || !remaining) {
                AutoBackupForegroundService.finish(applicationContext)
            }
            database.close()
        }
    }

    private suspend fun waitForTransfer(historyId: String): TelegramEngine.TransferHistoryItem? {
        val deadline = System.currentTimeMillis() + TRANSFER_TIMEOUT_MS
        while (!isStopped && System.currentTimeMillis() < deadline) {
            val item = TelegramEngine.state.value.transferHistory.firstOrNull { it.id == historyId }
            if (item != null && item.status == "RUNNING") {
                AutoBackupForegroundService.update(applicationContext, "${item.fileName} · ${item.progress}%", item.progress)
            }
            if (item != null && item.status !in setOf("RUNNING")) return item
            delay(POLL_INTERVAL_MS)
        }
        return TelegramEngine.state.value.transferHistory.firstOrNull { it.id == historyId }
    }

    private fun failAttempt(database: AutoBackupDatabase, record: AutoBackupDatabase.Record) {
        val nextCount = record.retryCount + 1
        database.updateState(
            record.sourceId,
            if (nextCount >= MAX_ATTEMPTS) AutoBackupDatabase.STATUS_FAILED
            else AutoBackupDatabase.STATUS_PENDING,
            retryCount = nextCount,
            transferHistoryId = ""
        )
    }

    private fun hashContent(uri: Uri): String? {
        val digest = MessageDigest.getInstance("SHA-256")
        applicationContext.contentResolver.openInputStream(uri)?.use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE * 4)
            while (!isStopped) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
            if (isStopped) return null
        } ?: return null
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun hasFullGalleryPermission(context: Context): Boolean {
        fun granted(permission: String) =
            ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
        return if (Build.VERSION.SDK_INT >= 33) {
            granted(Manifest.permission.READ_MEDIA_IMAGES) &&
                granted(Manifest.permission.READ_MEDIA_VIDEO)
        } else {
            granted(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }

    companion object {
        private const val READY_TIMEOUT_MS = 90_000L
        private const val TRANSFER_TIMEOUT_MS = 8 * 60_000L
        private const val POLL_INTERVAL_MS = 1_000L
        private const val MAX_ATTEMPTS = 3
    }
}

object AutoBackupQueueScheduler {
    private const val UNIQUE_WORK_NAME = "iocloud_auto_backup_upload_queue"

    fun enqueue(context: Context) {
        val database = AutoBackupDatabase(context)
        val settings = try {
            database.settings()
        } finally {
            database.close()
        }
        if (!settings.enabled || settings.stoppedByUser) return

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(
                if (settings.allNetworks) NetworkType.CONNECTED else NetworkType.UNMETERED
            )
            .build()
        val request = OneTimeWorkRequestBuilder<AutoBackupQueueWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(
                androidx.work.BackoffPolicy.EXPONENTIAL,
                30,
                TimeUnit.SECONDS
            )
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            UNIQUE_WORK_NAME,
            ExistingWorkPolicy.KEEP,
            request
        )
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(UNIQUE_WORK_NAME)
    }
}
