package dev.andikune.iocloud.data.telegram

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile

class TelegramFileRangeMathTest {
    @Test
    fun partialRangeUsesAbsoluteOffsetInsideSparseTdlibFile() {
        val file = File.createTempFile("tdlib-range", ".bin")
        try {
            RandomAccessFile(file, "rw").use { output ->
                output.setLength(4096L)
                output.seek(1024L)
                output.write(ByteArray(128) { (it + 10).toByte() })
            }
            assertTrue(TelegramFileRangeMath.contains(1024L, 1024L, 128L, file.length()))
            assertFalse(TelegramFileRangeMath.contains(1000L, 1024L, 128L, file.length()))
            assertArrayEquals(
                ByteArray(64) { (it + 10).toByte() },
                TelegramFileRangeMath.readAvailableRange(file, 1024L, 1024L, 128L, 64L)
            )
        } finally {
            file.delete()
        }
    }

    @Test
    fun completedFileCanBeReadFromZeroEvenIfLastPartialOffsetRemains() {
        val file = File.createTempFile("tdlib-complete", ".bin")
        val bytes = ByteArray(256) { it.toByte() }
        try {
            file.writeBytes(bytes)
            assertEquals(0L, TelegramFileRangeMath.rangeStart(192L, true))
            assertArrayEquals(
                bytes.copyOfRange(32, 96),
                TelegramFileRangeMath.readAvailableRange(file, 32L, 192L, 64L, 64L, true)
            )
        } finally {
            file.delete()
        }
    }

    @Test
    fun rejectsOffsetOutsideDownloadedPrefix() {
        val file = File.createTempFile("tdlib-outside", ".bin")
        try {
            file.writeBytes(ByteArray(512))
            assertFalse(TelegramFileRangeMath.contains(200L, 256L, 128L, file.length()))
        } finally {
            file.delete()
        }
    }
}
