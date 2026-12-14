package dev.andikune.iocloud.data.telegram

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HistorySyncPagingTest {
    @Test
    fun continuesWhenTdlibReturnsPartialPageAndOlderCursorExists() {
        assertTrue(
            HistorySyncPaging.shouldContinue(
                returnedMessageCount = 1,
                currentCursor = 900L,
                nextCursor = 899L,
                processedMessages = 1,
                maxMessages = Int.MAX_VALUE
            )
        )
    }

    @Test
    fun continuesFromNewestPageEvenWhenTdlibReturnsFewerThanHundredMessages() {
        assertTrue(
            HistorySyncPaging.shouldContinue(
                returnedMessageCount = 7,
                currentCursor = 0L,
                nextCursor = 700L,
                processedMessages = 7,
                maxMessages = Int.MAX_VALUE
            )
        )
    }

    @Test
    fun stopsOnlyWhenPageIsEmptyCursorDoesNotAdvanceOrLimitIsReached() {
        assertFalse(HistorySyncPaging.shouldContinue(0, 900L, 0L, 100, Int.MAX_VALUE))
        assertFalse(HistorySyncPaging.shouldContinue(4, 900L, 900L, 104, Int.MAX_VALUE))
        assertFalse(HistorySyncPaging.shouldContinue(4, 900L, 899L, 100, 100))
    }
}
