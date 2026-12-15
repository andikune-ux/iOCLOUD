package dev.andikune.iocloud.data.telegram

import android.content.Context
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.common.util.UnstableApi
import java.io.File

/** Dedicated bounded cache for Telegram preview byte ranges. */
@UnstableApi
internal object TelegramVideoCache {
    private const val MAX_CACHE_BYTES = 256L * 1024L * 1024L
    @Volatile private var instance: SimpleCache? = null

    @Synchronized
    fun get(context: Context): SimpleCache {
        instance?.let { return it }
        val directory = File(context.cacheDir, "iocloud/telegram-video-cache")
        if (!directory.exists()) directory.mkdirs()
        return SimpleCache(
            directory,
            LeastRecentlyUsedCacheEvictor(MAX_CACHE_BYTES),
            StandaloneDatabaseProvider(context.applicationContext)
        ).also { instance = it }
    }
}
