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
    @Volatile private var requestedLimit = 0L
    private val rangeSize = 1024L * 1024L

    fun update(file: TdApi.File) {
        if (file.id != fileId) return
        synchronized(lock) {
            latestFile = file
            val local = file.local
            if (local != null && !local.canBeDownloaded && !local.isDownloadingActive &&
                !local.isDownloadingCompleted && local.downloadedPrefixSize <= 0L
            ) {
                failure = "TDLib menolak akses ke bagian video (file tidak dapat diunduh)."
            }
            if (local != null && requestedOffset >= 0L) {
                val rangeReady = local.isDownloadingCompleted ||
                    (requestedOffset >= local.downloadOffset &&
                     requestedOffset + requestedLimit <= local.downloadOffset + local.downloadedPrefixSize)
                if (rangeReady || (!local.isDownloadingActive && local.downloadedPrefixSize > 0L)) {
                    requestedOffset = -1L
                    requestedLimit = 0L
                }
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

            val rangeEnd = requestedOffset + requestedLimit
            val requestAlreadyCoversPosition = requestedOffset >= 0L &&
                position >= requestedOffset && position < rangeEnd
            if (!requestAlreadyCoversPosition && local?.isDownloadingActive != true) {
                val alignedOffset = (position / rangeSize) * rangeSize
                val limit = minOf(rangeSize, fileSize - alignedOffset).coerceAtLeast(1L)
                requestedOffset = alignedOffset
                requestedLimit = limit
                requestRange(alignedOffset, limit)
            } else if (!requestAlreadyCoversPosition && requestedOffset < 0L) {
                val alignedOffset = (position / rangeSize) * rangeSize
                val limit = minOf(rangeSize, fileSize - alignedOffset).coerceAtLeast(1L)
                requestedOffset = alignedOffset
                requestedLimit = limit
                requestRange(alignedOffset, limit)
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
