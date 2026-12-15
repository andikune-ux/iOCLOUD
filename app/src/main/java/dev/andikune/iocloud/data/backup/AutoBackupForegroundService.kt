package dev.andikune.iocloud.data.backup

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat

/**
 * Own foreground notification for automatic gallery backups.
 * STOP only records the user's choice; the queue finishes its current media first.
 */
class AutoBackupForegroundService : Service() {

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                val database = AutoBackupDatabase(applicationContext)
                val activeAutoUpload = try {
                    val settings = database.settings()
                    database.saveSettings(settings.copy(stoppedByUser = true))
                    database.recordsWithStatus(AutoBackupDatabase.STATUS_PREPARING, AutoBackupDatabase.STATUS_UPLOADING).isNotEmpty()
                } finally {
                    database.close()
                }
                if (activeAutoUpload) {
                    updateNotification("Menghentikan setelah file aktif selesai…", 0, false)
                    stopSelf()
                } else {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                    } else {
                        @Suppress("DEPRECATION")
                        stopForeground(true)
                    }
                    stopSelf()
                }
            }
            ACTION_FINISH -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                } else {
                    @Suppress("DEPRECATION")
                    stopForeground(true)
                }
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                val text = intent?.getStringExtra(EXTRA_TEXT) ?: "Menyiapkan pencadangan…"
                val progress = intent?.getIntExtra(EXTRA_PROGRESS, 0) ?: 0
                startForeground(NOTIFICATION_ID, buildNotification(text, progress, true))
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun updateNotification(text: String, progress: Int, allowStop: Boolean) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification(text, progress, allowStop))
    }

    private fun buildNotification(text: String, progress: Int, allowStop: Boolean): Notification =
        notification(this, text, progress, allowStop)

    private fun createChannel() {
        createNotificationChannel(this)
    }

    companion object {
        private const val CHANNEL_ID = "iocloud_auto_backup"
        const val NOTIFICATION_ID = 7302
        private const val STOP_REQUEST_CODE = 7303
        private const val ACTION_STOP = "dev.andikune.iocloud.backup.STOP"
        private const val ACTION_FINISH = "dev.andikune.iocloud.backup.FINISH"
        private const val EXTRA_TEXT = "text"
        private const val EXTRA_PROGRESS = "progress"

        fun notification(
            context: Context,
            text: String,
            progress: Int,
            allowStop: Boolean = true
        ): Notification {
            createNotificationChannel(context)
            val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_upload)
                .setContentTitle("iOCLOUD · Auto Backup")
                .setContentText(text)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .setProgress(100, progress.coerceIn(0, 100), progress <= 0)
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            if (allowStop) {
                val stopIntent = Intent(context, AutoBackupForegroundService::class.java).setAction(ACTION_STOP)
                val pending = PendingIntent.getService(
                    context, STOP_REQUEST_CODE, stopIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                builder.addAction(android.R.drawable.ic_media_pause, "Hentikan", pending)
            }
            return builder.build()
        }

        private fun createNotificationChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Auto Backup iOGaleri", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Status pencadangan otomatis foto dan video iOGaleri."
                }
            )
        }

        fun start(context: Context, text: String = "Menyiapkan pencadangan…", progress: Int = 0) {
            val intent = Intent(context, AutoBackupForegroundService::class.java)
                .putExtra(EXTRA_TEXT, text)
                .putExtra(EXTRA_PROGRESS, progress)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun update(context: Context, text: String, progress: Int) {
            val intent = Intent(context, AutoBackupForegroundService::class.java)
                .putExtra(EXTRA_TEXT, text)
                .putExtra(EXTRA_PROGRESS, progress)
            runCatching { context.startService(intent) }
        }

        fun finish(context: Context) {
            val intent = Intent(context, AutoBackupForegroundService::class.java).setAction(ACTION_FINISH)
            runCatching { context.startService(intent) }
        }
    }
}
