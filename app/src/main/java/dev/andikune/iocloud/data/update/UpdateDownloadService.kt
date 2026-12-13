package dev.andikune.iocloud.data.update

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dev.andikune.iocloud.R
import dev.andikune.iocloud.data.storage.DownloadLocationManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipFile
import java.util.concurrent.atomic.AtomicBoolean

data class UpdateDownloadState(
    val status: String = "idle",
    val name: String = "",
    val progress: Int = 0,
    val downloaded: Long = 0,
    val total: Long = -1,
    val speed: Long = 0,
    val etaSeconds: Long = -1,
    val uri: Uri? = null,
    val error: String? = null
)

class UpdateDownloadService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var cancelled = false
    @Volatile private var activeConnection: HttpURLConnection? = null
    private val downloadRunning = AtomicBoolean(false)

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            cancelled = true
            activeConnection?.disconnect()
            stopForegroundCompat(remove = true)
            stopSelf()
            mutableState.value = mutableState.value.copy(status = "paused", error = "Unduhan dijeda.")
            return START_NOT_STICKY
        }
        val url = intent?.getStringExtra(EXTRA_URL) ?: return START_NOT_STICKY
        val name = intent.getStringExtra(EXTRA_NAME) ?: "iOCLOUD.apk"
        val hash = intent.getStringExtra(EXTRA_HASH) ?: return START_NOT_STICKY
        val expectedSize = intent.getLongExtra(EXTRA_SIZE, -1L)
        val build = intent.getLongExtra(EXTRA_BUILD, -1L)
        val abi = intent.getStringExtra(EXTRA_ABI) ?: return START_NOT_STICKY
        if (!downloadRunning.compareAndSet(false, true)) {
            mutableState.value = mutableState.value.copy(error = "Unduhan pembaruan sedang berjalan. Tunggu proses saat ini selesai.")
            return START_NOT_STICKY
        }
        cancelled = false
        startForeground(NOTIFICATION_ID, notification(name, 0, 0, -1))
        mutableState.value = mutableState.value.copy(status = "downloading", name = name, error = null)
        serviceScope.launch {
            try {
                val uri = downloadAndValidate(url, name, hash, expectedSize, build, abi)
                mutableState.value = mutableState.value.copy(status = "completed", progress = 100, downloaded = expectedSize, total = expectedSize, speed = 0, etaSeconds = 0, uri = uri, error = null)
                updateNotification(name, 100, 0, 0, false)
            } catch (e: Exception) {
                if (!cancelled) {
                    mutableState.value = mutableState.value.copy(status = "failed", speed = 0, error = e.message ?: "Unduhan gagal.")
                    updateNotification(name, mutableState.value.progress, 0, -1, false)
                }
            } finally {
                downloadRunning.set(false)
                stopForegroundCompat(remove = false)
                stopSelf(startId)
            }
        }
        return START_NOT_STICKY
    }

    private fun stopForegroundCompat(remove: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(if (remove) STOP_FOREGROUND_REMOVE else STOP_FOREGROUND_DETACH)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(remove)
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        cancelled = true
        mutableState.value = mutableState.value.copy(
            status = "paused",
            speed = 0L,
            etaSeconds = -1L,
            error = "Unduhan dijeda oleh batas waktu layanan Android. Tekan Lanjutkan."
        )
        stopForeground(true)
        stopSelf(startId)
    }

    private fun downloadAndValidate(url: String, name: String, hash: String, expectedSize: Long, build: Long, abi: String): Uri {
        val dir = File(cacheDir, "app-updates").apply { mkdirs() }
        val part = File(dir, name + ".part")
        var offset = part.takeIf { it.exists() }?.length() ?: 0L
        if (expectedSize > 0 && offset > expectedSize) { part.delete(); offset = 0L }
        val connection = URL(url).openConnection() as HttpURLConnection
        activeConnection = connection
        connection.connectTimeout = 20000
        connection.readTimeout = 30000
        connection.instanceFollowRedirects = true
        if (offset > 0) connection.setRequestProperty("Range", "bytes=$offset-")
        try {
            val code = connection.responseCode
            if (offset > 0 && code == 200) {
                part.delete()
                offset = 0L
            } else if (offset > 0 && code != 206) {
                error("Server tidak menerima resume (HTTP $code). Coba lanjutkan lagi.")
            } else check(code == 200 || code == 206) { "Unduhan gagal HTTP $code." }
            val responseTotal = if (code == 206) {
                connection.getHeaderField("Content-Range")?.substringAfterLast('/')?.toLongOrNull() ?: expectedSize
            } else {
                connection.getHeaderField("Content-Length")?.toLongOrNull()?.takeIf { it > 0L } ?: expectedSize
            }
            val total = expectedSize.takeIf { it > 0 } ?: responseTotal
            var downloaded = offset
            var lastBytes = downloaded
            var lastTime = System.currentTimeMillis()
            connection.inputStream.use { input ->
                RandomAccessFile(part, "rw").use { output ->
                    output.seek(offset)
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        if (cancelled || Thread.currentThread().isInterrupted) error("Unduhan dijeda.")
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        downloaded += count
                        val now = System.currentTimeMillis()
                        val elapsed = (now - lastTime).coerceAtLeast(1)
                        val speed = ((downloaded - lastBytes) * 1000L / elapsed).coerceAtLeast(0)
                        val progress = if (total > 0) ((downloaded * 100L) / total).toInt().coerceIn(0, 99) else 0
                        val eta = if (speed > 0 && total > downloaded) (total - downloaded) / speed else -1L
                        mutableState.value = UpdateDownloadState("downloading", name, progress, downloaded, total, speed, eta)
                        updateNotification(name, progress, speed, eta, true)
                        if (elapsed >= 700) { lastBytes = downloaded; lastTime = now }
                    }
                }
            }
            check(expectedSize <= 0 || part.length() == expectedSize) { "Ukuran APK belum lengkap. Tekan Lanjutkan untuk meneruskan." }
            check(sha256(part) == hash.lowercase(Locale.ROOT)) { "Checksum SHA-256 tidak cocok. APK ditolak." }
            val archive = packageManager.getPackageArchiveInfo(part.absolutePath, signingFlags()) ?: error("APK tidak valid.")
            check(archive.packageName == packageName) { "Package ID APK tidak cocok." }
            val version = if (Build.VERSION.SDK_INT >= 28) archive.longVersionCode else {
                @Suppress("DEPRECATION") archive.versionCode.toLong()
            }
            check(version == build) { "Nomor build APK tidak cocok dengan rilis." }
            val containsAbi = ZipFile(part).use { zip -> zip.entries().asSequence().any { it.name.startsWith("lib/$abi/") && it.name.endsWith(".so") } }
            check(containsAbi) { "Isi APK bukan varian $abi." }
            val installed = packageManager.getPackageInfo(packageName, signingFlags())
            check(signers(archive) == signers(installed)) { "Sertifikat APK berbeda dari aplikasi terpasang." }
            val destination = DownloadLocationManager.createDestination(this, name, "application/vnd.android.package-archive")
            try {
                val output = contentResolver.openOutputStream(destination, "w") ?: error("Folder Pembaruan Aplikasi tidak dapat ditulis.")
                part.inputStream().use { input -> output.use { input.copyTo(it) } }
                DownloadLocationManager.publish(this, destination)
            } catch (e: Exception) {
                DownloadLocationManager.discard(this, destination)
                throw e
            }
            part.delete()
            return destination
        } finally {
            activeConnection = null
            connection.disconnect()
        }
    }

    @Suppress("DEPRECATION")
    private fun signingFlags(): Int = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES

    private fun signers(info: android.content.pm.PackageInfo): Set<String> {
        val signatures = if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners?.toList().orEmpty() else {
            @Suppress("DEPRECATION") info.signatures?.toList().orEmpty()
        }
        check(signatures.isNotEmpty()) { "Sertifikat APK tidak terbaca." }
        return signatures.map { sha256(it.toByteArray()) }.toSet()
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(128 * 1024)
            while (true) { val n = input.read(buffer); if (n < 0) break; digest.update(buffer, 0, n) }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Pembaruan iOCLOUD", NotificationManager.IMPORTANCE_LOW))
    }

    private fun notification(name: String, progress: Int, speed: Long, eta: Long): android.app.Notification =
        NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Mengunduh $name")
            .setContentText("$progress% • ${format(speed)}/s" + if (eta >= 0) " • sisa ${eta}s" else "")
            .setProgress(100, progress, false).setOngoing(true).setOnlyAlertOnce(true).build()

    @SuppressLint("MissingPermission")
    private fun updateNotification(name: String, progress: Int, speed: Long, eta: Long, ongoing: Boolean) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        if (!NotificationManagerCompat.from(this).areNotificationsEnabled()) return
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(name, progress, speed, eta).let {
            if (ongoing) it else NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(if (progress == 100) "Pembaruan siap dipasang" else "Unduhan gagal")
                .setContentText(if (progress == 100) name else mutableState.value.error ?: "Unduhan gagal")
                .setProgress(0, 0, false).setOngoing(false).build()
        })
    }

    private fun format(value: Long): String = if (value < 1024) "$value B" else String.format(Locale.US, "%.1f MB", value / 1048576.0)

    override fun onBind(intent: Intent?): IBinder? = null
    override fun onDestroy() { cancelled = true; activeConnection?.disconnect(); serviceScope.cancel(); super.onDestroy() }

    companion object {
        private const val CHANNEL = "iocloud_app_updates"
        private const val NOTIFICATION_ID = 7105
        private const val EXTRA_URL = "url"
        private const val EXTRA_NAME = "name"
        private const val EXTRA_HASH = "hash"
        private const val EXTRA_SIZE = "size"
        private const val EXTRA_BUILD = "build"
        private const val EXTRA_ABI = "abi"
        private const val ACTION_CANCEL = "dev.andikune.iocloud.update.CANCEL"
        private val mutableState = MutableStateFlow(UpdateDownloadState())
        val state: StateFlow<UpdateDownloadState> = mutableState

        fun start(context: Context, url: String, name: String, hash: String, size: Long, build: Long, abi: String) {
            val intent = Intent(context, UpdateDownloadService::class.java).apply {
                putExtra(EXTRA_URL, url); putExtra(EXTRA_NAME, name); putExtra(EXTRA_HASH, hash)
                putExtra(EXTRA_SIZE, size); putExtra(EXTRA_BUILD, build); putExtra(EXTRA_ABI, abi)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun pause(context: Context) {
            context.startService(Intent(context, UpdateDownloadService::class.java).setAction(ACTION_CANCEL))
        }
    }
}