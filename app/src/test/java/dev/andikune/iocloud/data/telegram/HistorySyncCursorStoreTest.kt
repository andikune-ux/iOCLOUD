package dev.andikune.iocloud.data.telegram

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HistorySyncCursorStoreTest {
    private val context get() = RuntimeEnvironment.getApplication() as Context

    @Before
    fun clearPreferences() {
        context.getSharedPreferences("iocloud_history_sync_v1", Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    @Test
    fun cursorIsPersistedPerChannel() {
        val store = HistorySyncCursorStore(context)
        store.save(-100123L, 987654L)
        store.save(-100456L, 123456L)

        assertEquals(987654L, HistorySyncCursorStore(context).load(-100123L))
        assertEquals(123456L, store.load(-100456L))
    }

    @Test
    fun clearResetsOnlySelectedChannel() {
        val store = HistorySyncCursorStore(context)
        store.save(-100123L, 987654L)
        store.save(-100456L, 123456L)

        store.clear(-100123L)

        assertEquals(0L, store.load(-100123L))
        assertEquals(123456L, store.load(-100456L))
    }

    @Test
    fun invalidCursorCannotBeSaved() {
        val result = runCatching { HistorySyncCursorStore(context).save(-100123L, 0L) }
        assertTrue(result.isFailure)
    }
}
