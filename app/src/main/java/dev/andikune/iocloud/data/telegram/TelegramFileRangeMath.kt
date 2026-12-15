package dev.andikune.iocloud.data.telegram

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/** Correct mapping of TDLib's sparse local file and its absolute byte offsets. */
internal object TelegramFileRangeMath {
    fun availablePrefix(downloadedPrefixSize: Long, pathLength: Long, downloadCompleted: Boolean): Long =
        if (downloadCompleted) maxOf(downloadedPrefixSize.coerceAtLeast(0L), pathLength.coerceAtLeast(0L))
        else downloadedPrefixSize.coerceAtLeast(0L)

    fun rangeStart(downloadOffset: Long, downloadCompleted: Boolean): Long =
        if (downloadCompleted) 0L else downloadOffset.coerceAtLeast(0L)

    fun contains(offset: Long, downloadOffset: Long, availablePrefix: Long, pathLength: Long, downloadCompleted: Boolean = false): Boolean {
        if (offset < 0L || pathLength <= 0L) return false
        val start = rangeStart(downloadOffset, downloadCompleted)
        if (offset < start) return false
        val effectivePrefix = if (downloadCompleted) pathLength else availablePrefix
        if (effectivePrefix <= 0L) return false
        val end = start + effectivePrefix.coerceAtMost(Long.MAX_VALUE - start)
        return offset < end && offset < pathLength
    }

    fun readAvailableRange(path: File, offset: Long, downloadOffset: Long, availablePrefix: Long, limit: Long, downloadCompleted: Boolean = false): ByteArray {
        if (!path.isFile) throw IOException("File lokal TDLib tidak tersedia.")
        if (!contains(offset, downloadOffset, availablePrefix, path.length(), downloadCompleted)) {
            throw IOException("Rentang byte belum tersedia secara lokal.")
        }
        val start = rangeStart(downloadOffset, downloadCompleted)
        val effectivePrefix = if (downloadCompleted) path.length() else availablePrefix
        val logicalEnd = start + effectivePrefix.coerceAtMost(Long.MAX_VALUE - start)
        val logicalAvailable = (logicalEnd - offset).coerceAtLeast(0L)
        val physicalAvailable = (path.length() - offset).coerceAtLeast(0L)
        val count = minOf(limit, logicalAvailable, physicalAvailable, Int.MAX_VALUE.toLong()).toInt()
        if (count <= 0) throw IOException("Tidak ada byte yang dapat dibaca pada rentang ini.")
        return RandomAccessFile(path, "r").use { input ->
            input.seek(offset)
            ByteArray(count).also(input::readFully)
        }
    }
}
