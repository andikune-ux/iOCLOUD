package dev.andikune.iocloud.data.storage

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dev.andikune.iocloud.data.telegram.TelegramEngine
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Runs periodically even when the UI is closed. Telegram remains the source of truth:
 * local index entries are removed only after Telegram confirms DeleteMessages.
 */
class TrashCleanupWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        TelegramEngine.connect(applicationContext)

        val completed = withTimeoutOrNull(CONNECTION_TIMEOUT_MILLIS) {
            while (true) {
                val state = TelegramEngine.state.value
                if (state.stage == TelegramEngine.AuthStage.ERROR ||
                    state.stage == TelegramEngine.AuthStage.NOT_CONFIGURED
                ) return@withTimeoutOrNull false

                if (state.stage == TelegramEngine.AuthStage.READY &&
                    state.channelConnected && state.channelChatId != null
                ) break
                delay(POLL_INTERVAL_MILLIS)
            }

            val expiredIds = TelegramEngine.expiredTrashFileIds()
            if (expiredIds.isEmpty()) return@withTimeoutOrNull true

            TelegramEngine.processExpiredTrash()
            while (expiredIds.any { id ->
                    TelegramEngine.state.value.channelFiles.any { it.id == id }
                }
            ) {
                // Do not mark the work complete while Telegram still retains an expired file.
                delay(POLL_INTERVAL_MILLIS)
            }
            true
        }

        return if (completed == true) Result.success() else Result.retry()
    }

    private companion object {
        const val CONNECTION_TIMEOUT_MILLIS = 7L * 60L * 1000L
        const val POLL_INTERVAL_MILLIS = 2_000L
    }
}
