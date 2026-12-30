package dev.andikune.iocloud.data.telegram

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Persistent mapping between source Telegram messages and their copies.
 * A changed source message replaces its previously copied destination message.
 */
internal class TelegramDuplicateDatabase(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    "iocloud_duplicate.db",
    null,
    1
) {
    data class Record(
        val sourceChatId: Long,
        val sourceMessageId: Long,
        val destinationChatId: Long,
        val destinationMessageId: Long,
        val editDate: Int,
        val albumId: Long
    )

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE duplicate_messages (
                source_chat_id INTEGER NOT NULL,
                source_message_id INTEGER NOT NULL,
                destination_chat_id INTEGER NOT NULL,
                destination_message_id INTEGER NOT NULL,
                edit_date INTEGER NOT NULL DEFAULT 0,
                album_id INTEGER NOT NULL DEFAULT 0,
                updated_at INTEGER NOT NULL,
                PRIMARY KEY(source_chat_id, source_message_id, destination_chat_id)
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_duplicate_destination ON duplicate_messages(destination_chat_id)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    @Synchronized
    fun get(sourceChatId: Long, sourceMessageId: Long, destinationChatId: Long): Record? =
        readableDatabase.query(
            "duplicate_messages", null,
            "source_chat_id=? AND source_message_id=? AND destination_chat_id=?",
            arrayOf(sourceChatId.toString(), sourceMessageId.toString(), destinationChatId.toString()),
            null, null, null, "1"
        ).use { cursor -> if (cursor.moveToFirst()) cursor.toRecord() else null }

    @Synchronized
    fun upsert(record: Record) {
        val values = ContentValues().apply {
            put("source_chat_id", record.sourceChatId)
            put("source_message_id", record.sourceMessageId)
            put("destination_chat_id", record.destinationChatId)
            put("destination_message_id", record.destinationMessageId)
            put("edit_date", record.editDate)
            put("album_id", record.albumId)
            put("updated_at", System.currentTimeMillis())
        }
        writableDatabase.insertWithOnConflict(
            "duplicate_messages", null, values, SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    @Synchronized
    fun upsertAll(records: List<Record>) {
        if (records.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            records.forEach { record ->
                val values = ContentValues().apply {
                    put("source_chat_id", record.sourceChatId)
                    put("source_message_id", record.sourceMessageId)
                    put("destination_chat_id", record.destinationChatId)
                    put("destination_message_id", record.destinationMessageId)
                    put("edit_date", record.editDate)
                    put("album_id", record.albumId)
                    put("updated_at", System.currentTimeMillis())
                }
                check(db.insertWithOnConflict(
                    "duplicate_messages", null, values, SQLiteDatabase.CONFLICT_REPLACE
                ) != -1L) { "Pemetaan pesan duplikat gagal ditulis." }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    fun remove(sourceChatId: Long, sourceMessageId: Long, destinationChatId: Long) {
        writableDatabase.delete(
            "duplicate_messages",
            "source_chat_id=? AND source_message_id=? AND destination_chat_id=?",
            arrayOf(sourceChatId.toString(), sourceMessageId.toString(), destinationChatId.toString())
        )
    }

    private fun android.database.Cursor.toRecord() = Record(
        sourceChatId = getLong(getColumnIndexOrThrow("source_chat_id")),
        sourceMessageId = getLong(getColumnIndexOrThrow("source_message_id")),
        destinationChatId = getLong(getColumnIndexOrThrow("destination_chat_id")),
        destinationMessageId = getLong(getColumnIndexOrThrow("destination_message_id")),
        editDate = getInt(getColumnIndexOrThrow("edit_date")),
        albumId = getLong(getColumnIndexOrThrow("album_id"))
    )
}
