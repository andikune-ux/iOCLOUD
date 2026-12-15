package dev.andikune.iocloud.data.telegram

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import dev.andikune.iocloud.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/**
 * Keeps the TDLib owner process alive while a saved Telegram session is active.
 * The notification reflects TDLib's real connection state; it does not simulate connectivity.
 */
class TelegramConnectionService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, notification("Memulihkan sesi Telegram…"))
        serviceScope.launch {
            TelegramEngine.state.collect { state ->
                val status = when {
                    state.stage == TelegramEngine.AuthStage.READY && state.networkConnected ->
                        "Telegram terhubung · sinkronisasi aktif"
                    state.stage == TelegramEngine.AuthStage.READY ->
                        "Koneksi Telegram terputus · menunggu pemulihan"
                    state.stage == TelegramEngine.AuthStage.INITIALIZING ->
                        "Menginisialisasi koneksi Telegram…"
                    state.stage == TelegramEngine.AuthStage.ERROR ->
                        "Koneksi Telegram perlu diperiksa"
                    else -> "Menjaga sesi Telegram"
                }
                getSystemService(NotificationManager::class.java)
                    .notify(NOTIFICATION_ID, notification(status))
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopForegroundCompat()
            stopSelf()
            return START_NOT_STICKY
        }
        // Also recovers the session after Android recreates this sticky service/process.
        TelegramEngine.connect(applicationContext)
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Koneksi Telegram iOCLOUD", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Menjaga sesi Telegram dan sinkronisasi channel iOCLOUD."
                }
            )
        }
    }

    private fun notification(status: String): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("iOCLOUD · Telegram")
            .setContentText(status)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .build()

    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) stopForeground(STOP_FOREGROUND_REMOVE)
        else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    companion object {
        private const val CHANNEL_ID = "iocloud_telegram_connection"
        private const val NOTIFICATION_ID = 7106
        private const val ACTION_STOP = "dev.andikune.iocloud.telegram.STOP"

        fun start(context: Context) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, TelegramConnectionService::class.java)
            )
        }

        fun stop(context: Context) {
            context.startService(
                Intent(context, TelegramConnectionService::class.java).setAction(ACTION_STOP)
            )
        }
    }
}
