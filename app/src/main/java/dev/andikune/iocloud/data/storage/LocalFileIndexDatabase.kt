package dev.andikune.iocloud.data.storage

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Durable local index. The old SharedPreferences JSON is imported once by LocalFileIndex.
 * No external database dependency is required, preserving Android API 23 support.
 */
internal class LocalFileIndexDatabase(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DATABASE_NAME, null, DATABASE_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE cloud_files (
                id TEXT PRIMARY KEY NOT NULL,
                message_id INTEGER NOT NULL UNIQUE,
                name TEXT NOT NULL,
                mime_type TEXT NOT NULL,
                size_bytes INTEGER NOT NULL,
                file_id INTEGER NOT NULL,
                thumbnail_file_id INTEGER,
                duration_seconds INTEGER,
                folder_id TEXT,
                deleted_at INTEGER,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX index_cloud_files_folder_id ON cloud_files(folder_id)")
        db.execSQL("CREATE INDEX index_cloud_files_deleted_at ON cloud_files(deleted_at)")
        db.execSQL(
            """
            CREATE TABLE virtual_folders (
                id TEXT PRIMARY KEY NOT NULL,
                name TEXT NOT NULL,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Schema changes must be additive and preserve user data.
    }

    fun readFiles(): MutableList<CloudFileRecord> {
        val result = mutableListOf<CloudFileRecord>()
        readableDatabase.query(
            "cloud_files", null, null, null, null, null, "created_at DESC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result += CloudFileRecord(
                    id = cursor.getString(cursor.getColumnIndexOrThrow("id")),
                    telegramMessageId = cursor.getLong(cursor.getColumnIndexOrThrow("message_id")),
                    fileName = cursor.getString(cursor.getColumnIndexOrThrow("name")),
                    mimeType = cursor.getString(cursor.getColumnIndexOrThrow("mime_type")),
                    sizeBytes = cursor.getLong(cursor.getColumnIndexOrThrow("size_bytes")),
                    telegramFileId = cursor.getInt(cursor.getColumnIndexOrThrow("file_id")),
                    thumbnailFileId = cursor.getInt(cursor.getColumnIndexOrThrow("thumbnail_file_id")).takeIf { !cursor.isNull(cursor.getColumnIndexOrThrow("thumbnail_file_id")) },
                    durationSeconds = cursor.getInt(cursor.getColumnIndexOrThrow("duration_seconds")).takeIf { !cursor.isNull(cursor.getColumnIndexOrThrow("duration_seconds")) },
                    folderId = cursor.getString(cursor.getColumnIndexOrThrow("folder_id")),
                    deletedAt = cursor.getLong(cursor.getColumnIndexOrThrow("deleted_at")).takeIf { !cursor.isNull(cursor.getColumnIndexOrThrow("deleted_at")) },
                    createdAt = cursor.getLong(cursor.getColumnIndexOrThrow("created_at"))
                )
            }
        }
        return result
    }

    fun readFolders(): List<VirtualFolder> {
        val result = mutableListOf<VirtualFolder>()
        readableDatabase.query(
            "virtual_folders", null, null, null, null, null, "name COLLATE NOCASE ASC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result += VirtualFolder(
                    id = cursor.getString(cursor.getColumnIndexOrThrow("id")),
                    name = cursor.getString(cursor.getColumnIndexOrThrow("name")),
                    createdAt = cursor.getLong(cursor.getColumnIndexOrThrow("created_at"))
                )
            }
        }
        return result
    }

    fun replaceFiles(records: List<CloudFileRecord>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("cloud_files", null, null)
            records.forEach { record ->
                check(db.insertOrThrow("cloud_files", null, record.toValues()) != -1L)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun replaceFolders(folders: List<VirtualFolder>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("virtual_folders", null, null)
            folders.forEach { folder ->
                val values = ContentValues().apply {
                    put("id", folder.id)
                    put("name", folder.name)
                    put("created_at", folder.createdAt)
                }
                check(db.insertOrThrow("virtual_folders", null, values) != -1L)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun importLegacy(records: List<CloudFileRecord>, folders: List<VirtualFolder>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            records.forEach { record ->
                db.insertWithOnConflict("cloud_files", null, record.toValues(), SQLiteDatabase.CONFLICT_IGNORE)
            }
            folders.forEach { folder ->
                val values = ContentValues().apply {
                    put("id", folder.id)
                    put("name", folder.name)
                    put("created_at", folder.createdAt)
                }
                db.insertWithOnConflict("virtual_folders", null, values, SQLiteDatabase.CONFLICT_IGNORE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun CloudFileRecord.toValues() = ContentValues().apply {
        put("id", id)
        put("message_id", telegramMessageId)
        put("name", fileName)
        put("mime_type", mimeType)
        put("size_bytes", sizeBytes)
        put("file_id", telegramFileId)
        if (thumbnailFileId == null) putNull("thumbnail_file_id") else put("thumbnail_file_id", thumbnailFileId)
        if (durationSeconds == null) putNull("duration_seconds") else put("duration_seconds", durationSeconds)
        if (folderId == null) putNull("folder_id") else put("folder_id", folderId)
        if (deletedAt == null) putNull("deleted_at") else put("deleted_at", deletedAt)
        put("created_at", createdAt)
    }

    companion object {
        private const val DATABASE_NAME = "iocloud_file_index.db"
        private const val DATABASE_VERSION = 1
    }
}
