package dev.andikune.iocloud.data.telegram

/** Pagination must continue on every non-empty partial page, not only full 100-message pages. */
internal object HistorySyncPaging {
    fun shouldContinue(
        returnedMessageCount: Int,
        currentCursor: Long,
        nextCursor: Long,
        processedMessages: Int,
        maxMessages: Int
    ): Boolean {
        val cursorAdvanced = nextCursor > 0L &&
            (currentCursor == 0L || nextCursor < currentCursor)
        return returnedMessageCount > 0 &&
            cursorAdvanced &&
            processedMessages < maxMessages
    }
}
