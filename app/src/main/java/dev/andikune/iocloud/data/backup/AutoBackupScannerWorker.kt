package dev.andikune.iocloud.data.backup

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Indexes accessible gallery media and records a content hash, then wakes the
 * dedicated sequential Telegram upload queue.
 */
class AutoBackupScannerWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val database = AutoBackupDatabase(applicationContext)
        try {
            val settings = database.settings()
            if (!settings.enabled || settings.stoppedByUser) return@withContext Result.success()

            // A partial Android 14+ selection is insufficient for a complete backup.
            if (!hasFullGalleryPermission(applicationContext)) return@withContext Result.success()

            scanCollection(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                "image",
                database
            )
            scanCollection(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                "video",
                database
            )
            database.markScanCompleted()
            AutoBackupQueueScheduler.enqueue(applicationContext)
            Result.success()
        } catch (_: SecurityException) {
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        } finally {
            database.close()
        }
    }

    private fun scanCollection(
        collection: Uri,
        mediaKind: String,
        database: AutoBackupDatabase
    ) {
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_MODIFIED
        )
        applicationContext.contentResolver.query(
            collection,
            projection,
            null,
            null,
            "${MediaStore.MediaColumns.DATE_MODIFIED} ASC"
        )?.use { cursor ->
            val idIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val mimeIndex = cursor.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
            val sizeIndex = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
            val modifiedIndex = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)

            while (cursor.moveToNext()) {
                if (isStopped) return
                val id = cursor.getLong(idIndex)
                val uri = ContentUris.withAppendedId(collection, id)
                val mime = mimeIndex.takeIf { it >= 0 }?.let { cursor.getString(it) }
                    ?: if (mediaKind == "video") "video/*" else "image/*"
                val size = sizeIndex.takeIf { it >= 0 }?.let { cursor.getLong(it) } ?: 0L
                val modified = modifiedIndex.takeIf { it >= 0 }?.let { cursor.getLong(it) } ?: 0L
                val sourceId = "$mediaKind:$id"

                database.registerSource(
                    sourceId = sourceId,
                    sourceUri = uri.toString(),
                    modifiedAt = modified,
                    sizeBytes = size,
                    mimeType = mime
                )

                val digest = hashContent(uri) ?: continue
                database.updateContentHash(sourceId, digest)
            }
        }
    }

    private fun hashContent(uri: Uri): String? {
        val digest = MessageDigest.getInstance("SHA-256")
        applicationContext.contentResolver.openInputStream(uri)?.use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE * 4)
            while (true) {
                if (isStopped) return null
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        } ?: return null
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun hasFullGalleryPermission(context: Context): Boolean {
        fun granted(permission: String): Boolean =
            ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

        return when {
            Build.VERSION.SDK_INT >= 34 ->
                granted(Manifest.permission.READ_MEDIA_IMAGES) &&
                    granted(Manifest.permission.READ_MEDIA_VIDEO)
            Build.VERSION.SDK_INT >= 33 ->
                granted(Manifest.permission.READ_MEDIA_IMAGES) &&
                    granted(Manifest.permission.READ_MEDIA_VIDEO)
            else -> granted(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }
}

object AutoBackupScheduler {
    private const val UNIQUE_WORK_NAME = "iocloud_auto_backup_scan"

    fun schedule(context: Context) {
        // Scanning and hashing are local operations; network policy belongs to the upload worker.
        val request = PeriodicWorkRequestBuilder<AutoBackupScannerWorker>(
            6, TimeUnit.HOURS
        ).build()

        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    fun scanNow(context: Context) {
        val request = androidx.work.OneTimeWorkRequestBuilder<AutoBackupScannerWorker>().build()
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            "iocloud_auto_backup_scan_now",
            androidx.work.ExistingWorkPolicy.KEEP,
            request
        )
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(UNIQUE_WORK_NAME)
    }
}
