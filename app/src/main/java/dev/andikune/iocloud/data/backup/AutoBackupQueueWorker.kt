package dev.andikune.iocloud.data.backup

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.Uri
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.io.File
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.andikune.iocloud.data.telegram.TelegramEngine
import dev.andikune.iocloud.data.storage.HighlightsGrouping
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Sequentially uploads gallery items through TelegramEngine's verified iOCLOUD
 * channel pipeline. Failed items are capped at three automatic attempts.
 */
@androidx.media3.common.util.UnstableApi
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
            publishForeground("Menyiapkan antrean Auto Backup", 0)
            if (!settings.allNetworks && !isWifiConnected(applicationContext)) {
                return@withContext Result.retry()
            }

            // Reconnect only from credentials already stored by the user.
            TelegramEngine.connect(applicationContext)
            val readyDeadline = System.currentTimeMillis() + READY_TIMEOUT_MS
            while (System.currentTimeMillis() < readyDeadline) {
                settings = database.settings()
                if (!settings.enabled || settings.stoppedByUser) return@withContext Result.success()
                val state = TelegramEngine.state.value
                if (state.stage == TelegramEngine.AuthStage.READY && state.channelConnected) break
                if (state.stage == TelegramEngine.AuthStage.NOT_CONFIGURED) {
                    return@withContext Result.success()
                }
                if (state.stage == TelegramEngine.AuthStage.ERROR) return@withContext Result.retry()
                delay(POLL_INTERVAL_MS)
            }
            val ready = TelegramEngine.state.value
            if (ready.stage != TelegramEngine.AuthStage.READY || !ready.channelConnected) {
                return@withContext Result.retry()
            }
            if (!settings.allNetworks && !isWifiConnected(applicationContext)) {
                return@withContext Result.retry()
            }

            while (!isStopped) {
                settings = database.settings()
                if (!settings.enabled || settings.stoppedByUser) return@withContext Result.success()
                if (!settings.allNetworks && !isWifiConnected(applicationContext)) {
                    return@withContext Result.retry()
                }
                // Let the full channel history finish indexing before comparing hashes.
                // Otherwise a prior backup outside the latest 100 messages could be missed.
                if (TelegramEngine.state.value.isBackgroundHistorySync) {
                    return@withContext Result.retry()
                }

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
                    AutoBackupDatabase.STATUS_PREPARING,
                    AutoBackupDatabase.STATUS_UPLOADING
                ).firstOrNull() ?: return@withContext Result.success()

                if (record.sha256.isNullOrBlank()) {
                    val nextAttempt = record.retryCount + 1
                    failAttempt(database, record)
                    if (nextAttempt >= MAX_ATTEMPTS) continue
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
                    val nextAttempt = record.retryCount + 1
                    failAttempt(database, record)
                    if (nextAttempt >= MAX_ATTEMPTS) continue
                    return@withContext Result.retry()
                }
                database.updateContentHash(record.sourceId, latestHash)
                val latest = database.getRecord(record.sourceId) ?: continue
                val currentSettings = database.settings()
                if (!currentSettings.enabled || currentSettings.stoppedByUser) {
                    return@withContext Result.success()
                }
                settings = currentSettings

                // Reuse a verified Telegram message for byte-identical content. This
                // prevents repeated gallery scans or copied MediaStore entries from
                // uploading the same bytes again.
                val identical = database.completedRecordWithHash(latest.sha256.orEmpty(), latest.sourceId)
                val identicalMessageId = identical?.telegramMessageId
                if (identicalMessageId != null && TelegramEngine.state.value.channelFiles.any {
                        it.telegramMessageId == identicalMessageId
                    }
                ) {
                    database.updateState(
                        latest.sourceId,
                        AutoBackupDatabase.STATUS_COMPLETED,
                        telegramMessageId = identicalMessageId,
                        temporaryPath = "",
                        transferHistoryId = ""
                    )
                    latest.temporaryPath?.takeIf { it.isNotBlank() }?.let { runCatching { File(it).delete() } }
                    continue
                }

                val caption = buildCaption(latest)
                val priorTransferId = latest.transferHistoryId?.takeIf { it.isNotBlank() }
                if (priorTransferId != null) {
                    publishForeground("Memulihkan upload ${latest.sourceId}", 0)
                    val history = TelegramEngine.state.value.transferHistory.firstOrNull { it.id == priorTransferId }
                    when (history?.status) {
                        "COMPLETED" -> {
                            markCompleted(database, latest, history)
                            continue
                        }
                        "RUNNING" -> {
                            waitForTransfer(priorTransferId)
                            val finished = TelegramEngine.state.value.transferHistory.firstOrNull { it.id == priorTransferId }
                            if (finished?.status == "COMPLETED") {
                                markCompleted(database, latest, finished)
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
                            if (!TelegramEngine.retryAutoBackupUpload(priorTransferId, caption)) {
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
                            markCompleted(database, latest, resumed)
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
                publishForeground("Mengompresi ${latest.sourceId}", 0)
                database.updateState(latest.sourceId, AutoBackupDatabase.STATUS_PREPARING)
                val existingTemporary = latest.temporaryPath?.let(::File)?.takeIf { it.isFile && it.length() > 0L }
                val prepared = if (existingTemporary != null && settings.quality == AutoBackupDatabase.QUALITY_MEDIUM) {
                    AutoBackupMediaCompressor.PreparedMedia(
                        AutoBackupMediaCompressor.uriForFile(applicationContext, existingTemporary),
                        existingTemporary
                    )
                } else {
                    AutoBackupMediaCompressor.prepare(
                        applicationContext,
                        uri,
                        latest.mimeType,
                        latest.sizeBytes,
                        settings.quality
                    )
                }
                val uploadRecord = latest.copy(temporaryPath = prepared.temporaryFile?.absolutePath ?: latest.temporaryPath)
                if (prepared.temporaryFile != null) {
                    database.updateState(
                        latest.sourceId,
                        AutoBackupDatabase.STATUS_PREPARING,
                        temporaryPath = prepared.temporaryFile.absolutePath
                    )
                }
                val afterPreparation = database.settings()
                if (!afterPreparation.enabled || afterPreparation.stoppedByUser || isStopped) {
                    database.updateState(latest.sourceId, AutoBackupDatabase.STATUS_WAITING)
                    return@withContext Result.success()
                }
                if (!afterPreparation.allNetworks && !isWifiConnected(applicationContext)) {
                    database.updateState(latest.sourceId, AutoBackupDatabase.STATUS_WAITING)
                    return@withContext Result.retry()
                }
                database.updateState(latest.sourceId, AutoBackupDatabase.STATUS_UPLOADING)
                publishForeground("Mengunggah ${latest.sourceId}", 0)
                val transferId = TelegramEngine.uploadAutoBackupFile(prepared.uri, caption)
                if (transferId.isNullOrBlank()) {
                    database.updateState(latest.sourceId, AutoBackupDatabase.STATUS_WAITING)
                    AutoBackupForegroundService.finish(applicationContext)
                    return@withContext Result.retry()
                }
                database.updateState(
                    latest.sourceId,
                    AutoBackupDatabase.STATUS_UPLOADING,
                    transferHistoryId = transferId
                )

                val result = waitForTransfer(transferId)
                when (result?.status) {
                    "COMPLETED" -> markCompleted(database, uploadRecord, result)
                    "FAILED", "CANCELLED" -> failAttempt(database, uploadRecord)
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
                    AutoBackupDatabase.STATUS_PREPARING,
                    AutoBackupDatabase.STATUS_UPLOADING
                ).isNotEmpty()
            }.getOrDefault(true)
            if (finalSettings?.enabled == false || finalSettings?.stoppedByUser == true || !remaining) {
                AutoBackupForegroundService.finish(applicationContext)
            }
            database.close()
        }
    }

    private suspend fun publishForeground(text: String, progress: Int) {
        val database = AutoBackupDatabase(applicationContext)
        val allowStop = try {
            !database.settings().stoppedByUser
        } finally {
            database.close()
        }
        val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        setForeground(
            ForegroundInfo(
                AutoBackupForegroundService.NOTIFICATION_ID,
                AutoBackupForegroundService.notification(applicationContext, text, progress, allowStop),
                serviceType
            )
        )
    }

    private suspend fun waitForTransfer(historyId: String): TelegramEngine.TransferHistoryItem? {
        val deadline = System.currentTimeMillis() + TRANSFER_TIMEOUT_MS
        while (!isStopped && System.currentTimeMillis() < deadline) {
            val item = TelegramEngine.state.value.transferHistory.firstOrNull { it.id == historyId }
            if (item != null && item.status == "RUNNING") {
                publishForeground("${item.fileName} · ${item.progress}%", item.progress)
            }
            if (item != null && item.status !in setOf("RUNNING")) return item
            delay(POLL_INTERVAL_MS)
        }
        return TelegramEngine.state.value.transferHistory.firstOrNull { it.id == historyId }
    }

    private fun buildCaption(record: AutoBackupDatabase.Record): String = buildString {
        append("iOGaleri Auto Backup")
        append("\nSumber: ").append(record.sourceId)
        append("\nVersi: ").append(record.version)
        append("\nSHA-256: ").append(record.sha256)
        HighlightsGrouping.readCaptureTime(applicationContext, record.sourceUri)?.let {
            append("\niOCLOUD_CAPTURE_TIME=").append(it)
        }
    }

    private fun markCompleted(
        database: AutoBackupDatabase,
        uploadedRecord: AutoBackupDatabase.Record,
        transfer: TelegramEngine.TransferHistoryItem
    ) {
        val current = database.getRecord(uploadedRecord.sourceId) ?: uploadedRecord
        uploadedRecord.temporaryPath?.takeIf { it.isNotBlank() }?.let { runCatching { File(it).delete() } }
        val sameVersion = current.sha256 == uploadedRecord.sha256 &&
            current.version == uploadedRecord.version
        if (sameVersion) {
            database.updateState(
                uploadedRecord.sourceId,
                AutoBackupDatabase.STATUS_COMPLETED,
                telegramMessageId = transfer.cloudFileId?.substringAfterLast(':')?.toLongOrNull(),
                temporaryPath = "",
                transferHistoryId = ""
            )
        } else {
            database.updateState(
                uploadedRecord.sourceId,
                AutoBackupDatabase.STATUS_PENDING,
                temporaryPath = "",
                transferHistoryId = ""
            )
        }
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

    private fun isWifiConnected(context: Context): Boolean {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = manager.activeNetwork ?: return false
        val capabilities = manager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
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
            val current = database.settings()
            val hasPending = database.recordsWithStatus(
                AutoBackupDatabase.STATUS_PENDING,
                AutoBackupDatabase.STATUS_WAITING,
                AutoBackupDatabase.STATUS_PREPARING,
                AutoBackupDatabase.STATUS_UPLOADING
            ).isNotEmpty()
            current to hasPending
        } finally {
            database.close()
        }
        val (currentSettings, hasPending) = settings
        if (!currentSettings.enabled || currentSettings.stoppedByUser || !hasPending) return

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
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
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            request
        )
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(UNIQUE_WORK_NAME)
    }
}
