package dev.andikune.iocloud.data.transfer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import dev.andikune.iocloud.R
import dev.andikune.iocloud.data.telegram.TelegramEngine

/**
 * Keeps Telegram file transfers alive while the user navigates elsewhere or backgrounds iOCLOUD.
 * TDLib owns the partial download; stopping this service is only done after completion or pause.
 */
class TransferForegroundService : Service() {
    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        createNotificationChannel()
    }

    override fun onDestroy() {
        if (activeInstance === this) activeInstance = null
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopTransfer()
            return START_NOT_STICKY
        }
        val name = intent?.getStringExtra(EXTRA_NAME) ?: "File iOCLOUD"
        val progress = intent?.getIntExtra(EXTRA_PROGRESS, 0) ?: 0
        val speed = intent?.getLongExtra(EXTRA_SPEED, 0L) ?: 0L
        val eta = intent?.getLongExtra(EXTRA_ETA, -1L) ?: -1L
        val direction = intent?.getStringExtra(EXTRA_DIRECTION) ?: "Mengunduh"
        showNotification(name, progress, speed, eta, direction)
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onTimeout(startId: Int, fgsType: Int) {
        TelegramEngine.pauseTransfersForSystemLimit()
        stopForeground(true)
        stopSelf(startId)
    }

    private fun showNotification(name: String, progress: Int, speed: Long, eta: Long, direction: String) {
        mainHandler.post { startForeground(NOTIFICATION_ID, buildNotification(name, progress, speed, eta, direction)) }
    }

    private fun stopTransfer() {
        mainHandler.post {
            stopForeground(true)
            stopSelf()
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID, "Transfer iOCLOUD", NotificationManager.IMPORTANCE_LOW
            ).apply { description = "Status unduhan dan unggahan iOCLOUD." }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(name: String, progress: Int, speed: Long, eta: Long, direction: String): Notification {
        val speedText = if (speed > 0L) " · ${formatBytes(speed)}/s" else ""
        val etaText = if (eta >= 0L) " · sisa ${eta}s" else ""
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("$direction: $name")
            .setContentText("$progress%$speedText$etaText")
            .setProgress(100, progress.coerceIn(0, 100), false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .build()
    }

    private fun formatBytes(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val units = listOf("KB", "MB", "GB", "TB")
        var value = bytes.toDouble()
        var index = -1
        while (value >= 1024.0 && index < units.lastIndex) { value /= 1024.0; index++ }
        return String.format(java.util.Locale.US, "%.1f %s", value, units[index])
    }

    companion object {
        private const val CHANNEL_ID = "iocloud_transfers"
        private const val NOTIFICATION_ID = 7104
        private const val ACTION_STOP = "dev.andikune.iocloud.transfer.STOP"
        private const val EXTRA_NAME = "file_name"
        private const val EXTRA_PROGRESS = "progress"
        private const val EXTRA_SPEED = "speed"
        private const val EXTRA_ETA = "eta"
        private const val EXTRA_DIRECTION = "direction"
        private val mainHandler = Handler(Looper.getMainLooper())
        @Volatile private var activeInstance: TransferForegroundService? = null

        fun start(context: Context, name: String, progress: Int, speed: Long, eta: Long?, direction: String = "Mengunduh") {
            val existing = activeInstance
            if (existing != null) {
                existing.showNotification(name, progress, speed, eta ?: -1L, direction)
                return
            }
            val intent = Intent(context, TransferForegroundService::class.java).apply {
                putExtra(EXTRA_NAME, name)
                putExtra(EXTRA_PROGRESS, progress)
                putExtra(EXTRA_SPEED, speed)
                putExtra(EXTRA_ETA, eta ?: -1L)
                putExtra(EXTRA_DIRECTION, direction)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val existing = activeInstance
            if (existing != null) existing.stopTransfer()
            else {
                val intent = Intent(context, TransferForegroundService::class.java).setAction(ACTION_STOP)
                runCatching { context.startService(intent) }
            }
        }
    }
}
