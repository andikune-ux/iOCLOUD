package dev.andikune.iocloud.data.telegram

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.io.IOException
import java.io.InterruptedIOException
import kotlin.math.min

/** Media3 upstream that asks TDLib for bounded byte ranges only. */
@UnstableApi
internal class TelegramTdlibDataSource(
    private val identityResolver: (Long, Long, Int) -> Int = { chatId, messageId, fileId ->
        TelegramEngine.resolvePlaybackFileIdBlocking(chatId, messageId, fileId)
    },
    private val fileSizeProvider: (Int) -> Long = { TelegramEngine.getFileBlocking(it).size },
    private val rangeReader: (Int, Long, Long) -> ByteArray = { id, offset, limit ->
        TelegramEngine.readFileRangeBlocking(id, offset, limit)
    }
) : DataSource {
    private var currentUri: Uri? = null
    private var fileId = 0
    private var position = 0L
    private var bytesRemaining = 0L
    private var totalLength = C.LENGTH_UNSET.toLong()
    private var chunk = ByteArray(0)
    private var chunkPosition = 0
    private var chunkLength = 0
    @Volatile private var closed = true
    @Volatile private var activeReadThread: Thread? = null

    override fun addTransferListener(transferListener: TransferListener) = Unit

    override fun open(dataSpec: DataSpec): Long {
        closed = false
        try {
            currentUri = dataSpec.uri
            val uri = dataSpec.uri
            if (!uri.scheme.equals("telegram", true) || !uri.host.equals("media", true)) {
                throw IOException("Alamat internal media Telegram tidak valid.")
            }
            val parts = uri.pathSegments
            if (parts.size != 3) throw IOException("Identitas pesan Telegram tidak valid.")
            val chatId = parts[0].toLongOrNull() ?: throw IOException("Chat Telegram tidak valid.")
            val messageId = parts[1].toLongOrNull()?.takeIf { it > 0L } ?: throw IOException("Pesan Telegram tidak valid.")
            val expectedFileId = parts[2].substringBefore('.').toIntOrNull()?.takeIf { it > 0 }
                ?: throw IOException("ID file Telegram tidak valid.")
            if (chatId == 0L || messageId <= 0L) throw IOException("Identitas media Telegram tidak valid.")
            fileId = identityResolver(chatId, messageId, expectedFileId).takeIf { it > 0 }
                ?: throw IOException("TDLib tidak memberikan ID file Telegram yang valid.")
            position = dataSpec.position
            if (position < 0L) throw IOException("Posisi baca tidak valid.")
            val size = fileSizeProvider(fileId)
            totalLength = size.takeIf { it > 0L } ?: C.LENGTH_UNSET.toLong()
            if (totalLength != C.LENGTH_UNSET.toLong() && position > totalLength) {
                throw IOException("Posisi baca melewati ukuran file Telegram.")
            }
            val remaining = if (totalLength == C.LENGTH_UNSET.toLong()) Long.MAX_VALUE else (totalLength - position).coerceAtLeast(0L)
            bytesRemaining = when {
                dataSpec.length == C.LENGTH_UNSET.toLong() -> remaining
                remaining == Long.MAX_VALUE -> dataSpec.length
                else -> min(dataSpec.length, remaining)
            }
            return if (bytesRemaining == Long.MAX_VALUE) C.LENGTH_UNSET.toLong() else bytesRemaining
        } catch (error: Exception) {
            closed = true
            throw error
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (closed) throw IOException("Pembacaan video Telegram sudah ditutup.")
        if (length == 0) return 0
        if (bytesRemaining == 0L || (totalLength != C.LENGTH_UNSET.toLong() && position >= totalLength)) return C.RESULT_END_OF_INPUT
        if (chunkPosition >= chunkLength) loadNextChunk()
        if (chunkLength <= 0) return C.RESULT_END_OF_INPUT
        val count = min(length, chunkLength - chunkPosition)
            .let { if (bytesRemaining == Long.MAX_VALUE) it else min(it.toLong(), bytesRemaining).toInt() }
        System.arraycopy(chunk, chunkPosition, buffer, offset, count)
        chunkPosition += count
        position += count
        if (bytesRemaining != Long.MAX_VALUE) bytesRemaining -= count
        return count
    }

    private fun loadNextChunk() {
        val wanted = if (bytesRemaining == Long.MAX_VALUE) CHUNK_BYTES.toLong() else min(CHUNK_BYTES.toLong(), bytesRemaining)
        if (wanted <= 0L) { chunkLength = 0; return }
        val reader = Thread.currentThread()
        activeReadThread = reader
        chunk = try {
            rangeReader(fileId, position, wanted).also {
                if (closed || reader.isInterrupted) throw IOException("Pembacaan video Telegram dibatalkan.")
            }
        } catch (error: Exception) {
            var cause: Throwable? = error
            var interrupted = false
            while (cause != null) {
                if (cause is InterruptedException || cause is InterruptedIOException) { interrupted = true; break }
                cause = cause.cause
            }
            if (closed || interrupted || reader.isInterrupted) {
                throw InterruptedIOException("Pembacaan rentang Telegram dibatalkan.")
            }
            throw IOException("Gagal mengambil rentang video Telegram pada byte $position: ${error.message}", error)
        } finally {
            if (activeReadThread === reader) activeReadThread = null
        }
        if (chunk.isEmpty()) {
            if (totalLength != C.LENGTH_UNSET.toLong() && position >= totalLength) { chunkLength = 0; return }
            throw IOException("TDLib mengembalikan rentang kosong sebelum akhir file (byte $position).")
        }
        chunkPosition = 0
        chunkLength = chunk.size
    }

    override fun getUri(): Uri? = currentUri
    override fun getResponseHeaders(): Map<String, List<String>> = emptyMap()

    override fun close() {
        closed = true
        activeReadThread?.interrupt()
        activeReadThread = null
        currentUri = null
        fileId = 0
        position = 0L
        bytesRemaining = 0L
        totalLength = C.LENGTH_UNSET.toLong()
        chunk = ByteArray(0)
        chunkPosition = 0
        chunkLength = 0
    }

    internal class Factory : DataSource.Factory {
        override fun createDataSource(): DataSource = TelegramTdlibDataSource()
    }

    companion object {
        private const val CHUNK_BYTES = 512 * 1024
        fun cacheIdentity(uri: Uri): String? {
            if (!uri.scheme.equals("telegram", true) || !uri.host.equals("media", true)) return null
            val parts = uri.pathSegments
            if (parts.size != 3) return null
            val chatId = parts[0].toLongOrNull() ?: return null
            val messageId = parts[1].toLongOrNull()?.takeIf { it > 0L } ?: return null
            val fileId = parts[2].substringBefore('.').toIntOrNull()?.takeIf { it > 0 } ?: return null
            return "telegram:$chatId:$messageId:$fileId"
        }
    }
}
