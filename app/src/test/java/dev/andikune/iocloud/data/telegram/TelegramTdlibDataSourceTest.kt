package dev.andikune.iocloud.data.telegram

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream

@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TelegramTdlibDataSourceTest {
    private val uri = Uri.parse("telegram://media/-100123/456/789.mp4")

    @Test
    fun readsOnlyRequestedRangesAndSupportsSeekPositions() {
        val bytes = ByteArray(2048) { (it % 251).toByte() }
        val requests = mutableListOf<Pair<Long, Long>>()
        val source = TelegramTdlibDataSource(
            identityResolver = { chat, message, file -> 
                assertEquals(-100123L, chat)
                assertEquals(456L, message)
                assertEquals(789, file)
                987
            },
            fileSizeProvider = { id -> assertEquals(987, id); bytes.size.toLong() },
            rangeReader = { id, offset, limit ->
                assertEquals(987, id)
                requests += offset to limit
                bytes.copyOfRange(offset.toInt(), minOf(bytes.size.toLong(), offset + limit).toInt())
            }
        )
        try {
            source.open(DataSpec.Builder().setUri(uri).setPosition(0L).setLength(120L).build())
            val first = ByteArray(120)
            assertEquals(120, source.read(first, 0, first.size))
            assertArrayEquals(bytes.copyOfRange(0, 120), first)
            assertEquals(C.RESULT_END_OF_INPUT, source.read(first, 0, first.size))
            source.close()

            source.open(DataSpec.Builder().setUri(uri).setPosition(900L).setLength(80L).build())
            val second = ByteArray(80)
            assertEquals(80, source.read(second, 0, second.size))
            assertArrayEquals(bytes.copyOfRange(900, 980), second)
            assertEquals(listOf(0L to 120L, 900L to 80L), requests)
        } finally {
            source.close()
        }
    }

    @Test
    fun rejectsInvalidTelegramUriBeforeReadingRanges() {
        var requested = false
        val source = TelegramTdlibDataSource(
            identityResolver = { _, _, _ -> 789 },
            fileSizeProvider = { 10L },
            rangeReader = { _, _, _ -> requested = true; byteArrayOf(1) }
        )
        try {
            try {
                source.open(DataSpec.Builder().setUri(Uri.parse("https://example.com/video.mp4")).build())
                throw AssertionError("Non-Telegram URI must be rejected")
            } catch (expected: java.io.IOException) {
                assertEquals(false, requested)
            }
        } finally {
            source.close()
        }
    }

    @Test
    fun cacheIdentityContainsChatMessageAndFileIdentity() {
        assertEquals(
            "telegram:-100123:456:789",
            TelegramTdlibDataSource.cacheIdentity(uri)
        )
        assertEquals(null, TelegramTdlibDataSource.cacheIdentity(Uri.parse("telegram://media/invalid/456/789.mp4")))
    }
}
