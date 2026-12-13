package dev.andikune.iocloud.data.telegram

import android.content.Context

/**
 * Stores the next older-message cursor independently for each verified Telegram channel.
 * A zero cursor means a fresh scan from the newest message.
 */
internal class HistorySyncCursorStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(
        "iocloud_history_sync_v1",
        Context.MODE_PRIVATE
    )

    @Synchronized
    fun load(chatId: Long): Long {
        require(chatId != 0L) { "ID channel tidak valid." }
        return preferences.getLong(key(chatId), 0L).coerceAtLeast(0L)
    }

    @Synchronized
    fun save(chatId: Long, cursorMessageId: Long) {
        require(chatId != 0L) { "ID channel tidak valid." }
        require(cursorMessageId > 0L) { "Cursor riwayat harus lebih besar dari nol." }
        check(preferences.edit().putLong(key(chatId), cursorMessageId).commit()) {
            "Posisi sinkronisasi riwayat gagal disimpan."
        }
    }

    @Synchronized
    fun clear(chatId: Long) {
        require(chatId != 0L) { "ID channel tidak valid." }
        check(preferences.edit().remove(key(chatId)).commit()) {
            "Posisi sinkronisasi riwayat gagal dibersihkan."
        }
    }

    private fun key(chatId: Long) = "cursor_$chatId"
}
