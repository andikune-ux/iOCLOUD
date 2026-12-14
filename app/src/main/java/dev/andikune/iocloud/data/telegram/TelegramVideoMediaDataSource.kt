package dev.andikune.iocloud.data.telegram

import android.media.MediaDataSource
import org.drinkless.tdlib.TdApi
import java.io.RandomAccessFile
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Random-access view of a Telegram file. TDLib downloads bounded ranges on demand;
 * only the currently requested range is exposed to MediaPlayer.
 */
internal class TelegramVideoMediaDataSource(
    private val fileId: Int,
    private val fileSize: Long,
    private val requestRange: (Long, Long) -> Unit,
    private val cancelRange: () -> Unit
) : MediaDataSource() {
    private val lock = Object()
    private val closed = AtomicBoolean(false)
    @Volatile private var latestFile: TdApi.File? = null
    @Volatile private var failure: String? = null
    @Volatile private var requestedOffset = -1L
    private val rangeSize = 1024L * 1024L

    fun update(file: TdApi.File) {
        if (file.id != fileId) return
        synchronized(lock) {
            latestFile = file
            val local = file.local
            if (local?.isDownloadingActive != true) requestedOffset = -1L
            if (local != null && !local.canBeDownloaded && !local.isDownloadingActive &&
                !local.isDownloadingCompleted
            ) {
                failure = "Telegram tidak menyediakan bagian video yang diminta."
            }
            lock.notifyAll()
        }
    }

    fun fail(message: String) {
        synchronized(lock) {
            failure = message
            lock.notifyAll()
        }
    }

    override fun getSize(): Long = fileSize

    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (closed.get()) return -1
        if (position < 0L || offset < 0 || size < 0 || offset + size > buffer.size) {
            throw IndexOutOfBoundsException("Rentang baca video tidak valid.")
        }
        if (position >= fileSize) return -1
        if (size == 0) return 0
        val wanted = minOf(size.toLong(), fileSize - position).toInt()
        val deadline = System.currentTimeMillis() + 45_000L
        while (!closed.get()) {
            failure?.let { throw java.io.IOException(it) }
            val file = latestFile
            val local = file?.local
            if (local != null && local.isDownloadingCompleted) {
                val path = local.path
                if (path.isNotBlank()) {
                    RandomAccessFile(path, "r").use { input ->
                        input.seek(position)
                        val count = input.read(buffer, offset, wanted)
                        if (count >= 0) return count
                    }
                }
            } else if (local != null && local.path.isNotBlank()) {
                val start = local.downloadOffset
                val available = local.downloadedPrefixSize
                if (position >= start && position < start + available) {
                    val count = minOf(wanted.toLong(), start + available - position).toInt()
                    RandomAccessFile(local.path, "r").use { input ->
                        input.seek(position - start)
                        val read = input.read(buffer, offset, count)
                        if (read > 0) return read
                    }
                }
            }

            val active = local?.isDownloadingActive == true
            if (!active || requestedOffset != position) {
                requestedOffset = position
                requestRange(position, minOf(rangeSize, fileSize - position).coerceAtLeast(1L))
            }
            val remaining = deadline - System.currentTimeMillis()
            if (remaining <= 0L) throw java.io.IOException("Waktu tunggu streaming Telegram habis.")
            synchronized(lock) { lock.wait(minOf(remaining, 500L)) }
        }
        return -1
    }

    override fun close() {
        if (closed.compareAndSet(false, true)) {
            cancelRange()
            synchronized(lock) { lock.notifyAll() }
        }
    }
}
