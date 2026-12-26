package dev.andikune.iocloud.data.storage

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Cache-backed local index. File/folder metadata is recoverable from the verified
 * Telegram channel; the old SharedPreferences JSON is imported once by LocalFileIndex.
 * No external database dependency is required, preserving Android API 23 support.
 */
internal class LocalFileIndexDatabase private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, databasePath(context), null, DATABASE_VERSION) {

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
                created_at INTEGER NOT NULL,
                backup_source_id TEXT,
                backup_version INTEGER,
                backup_sha256 TEXT,
                remote_unique_id TEXT,
                captured_at INTEGER
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX index_cloud_files_folder_id ON cloud_files(folder_id)")
        db.execSQL("CREATE INDEX index_cloud_files_deleted_at ON cloud_files(deleted_at)")
        db.execSQL("CREATE INDEX index_cloud_files_backup_identity ON cloud_files(backup_source_id, backup_version, backup_sha256)")
        db.execSQL("CREATE INDEX index_cloud_files_remote_unique_id ON cloud_files(remote_unique_id)")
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
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE cloud_files ADD COLUMN backup_source_id TEXT")
            db.execSQL("ALTER TABLE cloud_files ADD COLUMN backup_version INTEGER")
            db.execSQL("ALTER TABLE cloud_files ADD COLUMN backup_sha256 TEXT")
            db.execSQL("CREATE INDEX index_cloud_files_backup_identity ON cloud_files(backup_source_id, backup_version, backup_sha256)")
        }
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE cloud_files ADD COLUMN remote_unique_id TEXT")
            db.execSQL("CREATE INDEX index_cloud_files_remote_unique_id ON cloud_files(remote_unique_id)")
        }
        if (oldVersion < 4) {
            db.execSQL("ALTER TABLE cloud_files ADD COLUMN captured_at INTEGER")
        }
    }

    fun readFiles(includeTrash: Boolean = false): MutableList<CloudFileRecord> =
        readFilesWhere(if (includeTrash) null else "deleted_at IS NULL", null)

    fun readFilesInFolder(folderId: String?): MutableList<CloudFileRecord> =
        if (folderId == null) readFilesWhere("folder_id IS NULL AND deleted_at IS NULL", null)
        else readFilesWhere("folder_id = ? AND deleted_at IS NULL", arrayOf(folderId))

    fun readTrash(): MutableList<CloudFileRecord> =
        readFilesWhere("deleted_at IS NOT NULL", null, "deleted_at DESC")

    private fun readFilesWhere(
        selection: String?,
        selectionArgs: Array<String>?,
        orderBy: String = "created_at DESC"
    ): MutableList<CloudFileRecord> {
        val result = mutableListOf<CloudFileRecord>()
        readableDatabase.query(
            "cloud_files", null, selection, selectionArgs, null, null, orderBy
        ).use { cursor ->
            val id = cursor.getColumnIndexOrThrow("id")
            val messageId = cursor.getColumnIndexOrThrow("message_id")
            val name = cursor.getColumnIndexOrThrow("name")
            val mime = cursor.getColumnIndexOrThrow("mime_type")
            val size = cursor.getColumnIndexOrThrow("size_bytes")
            val fileId = cursor.getColumnIndexOrThrow("file_id")
            val thumbnail = cursor.getColumnIndexOrThrow("thumbnail_file_id")
            val duration = cursor.getColumnIndexOrThrow("duration_seconds")
            val folder = cursor.getColumnIndexOrThrow("folder_id")
            val deleted = cursor.getColumnIndexOrThrow("deleted_at")
            val created = cursor.getColumnIndexOrThrow("created_at")
            while (cursor.moveToNext()) {
                result += CloudFileRecord(
                    id = cursor.getString(id),
                    telegramMessageId = cursor.getLong(messageId),
                    fileName = cursor.getString(name),
                    mimeType = cursor.getString(mime),
                    sizeBytes = cursor.getLong(size),
                    telegramFileId = cursor.getInt(fileId),
                    thumbnailFileId = cursor.getInt(thumbnail).takeUnless { cursor.isNull(thumbnail) },
                    durationSeconds = cursor.getInt(duration).takeUnless { cursor.isNull(duration) },
                    folderId = cursor.getString(folder),
                    deletedAt = cursor.getLong(deleted).takeUnless { cursor.isNull(deleted) },
                    createdAt = cursor.getLong(created),
                    capturedAt = cursor.getLong(cursor.getColumnIndexOrThrow("captured_at")).takeUnless {
                        cursor.isNull(cursor.getColumnIndexOrThrow("captured_at"))
                    },
                    backupSourceId = cursor.getString(cursor.getColumnIndexOrThrow("backup_source_id")),
                    backupVersion = cursor.getLong(cursor.getColumnIndexOrThrow("backup_version")).takeUnless {
                        cursor.isNull(cursor.getColumnIndexOrThrow("backup_version"))
                    },
                    backupSha256 = cursor.getString(cursor.getColumnIndexOrThrow("backup_sha256")),
                    remoteUniqueId = cursor.getString(cursor.getColumnIndexOrThrow("remote_unique_id"))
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
        capturedAt?.let { put("captured_at", it) }
        backupSourceId?.let { put("backup_source_id", it) }
        backupVersion?.let { put("backup_version", it) }
        backupSha256?.let { put("backup_sha256", it) }
        remoteUniqueId?.let { put("remote_unique_id", it) }
    }

    companion object {
        private const val DATABASE_NAME = "iocloud_file_index.db"
        private const val DATABASE_VERSION = 3

        // SQLiteOpenHelper coordinates opening only within one helper instance.
        // Reusing one helper per application context prevents parallel instances
        // from racing while SQLite applies PRAGMA journal_mode to the same file.
        @Volatile
        private var sharedInstance: LocalFileIndexDatabase? = null

        @Volatile
        private var sharedContext: Context? = null

        fun getInstance(context: Context): LocalFileIndexDatabase {
            val appContext = context.applicationContext
            return synchronized(this) {
                val current = sharedInstance
                if (current != null && sharedContext === appContext) {
                    current
                } else {
                    current?.close()
                    LocalFileIndexDatabase(appContext).also {
                        sharedContext = appContext
                        sharedInstance = it
                    }
                }
            }
        }

        /**
         * The local cloud index is a rebuildable cache: file/folder metadata is
         * synchronized from the verified iOCLOUD Telegram channel. Move the old
         * database once, preserving it if migration cannot be verified.
         */
        private fun databasePath(context: Context): String {
            val app = context.applicationContext
            val legacy = app.getDatabasePath(DATABASE_NAME)
            val cacheDirectory = java.io.File(app.cacheDir, "iocloud/index")
            if (!cacheDirectory.exists() && !cacheDirectory.mkdirs()) {
                return legacy.absolutePath
            }

            val target = java.io.File(cacheDirectory, DATABASE_NAME)
            fun isValid(databaseFile: java.io.File): Boolean {
                if (!databaseFile.isFile || databaseFile.length() == 0L) return false
                return runCatching {
                    val database = SQLiteDatabase.openDatabase(
                        databaseFile.absolutePath,
                        null,
                        SQLiteDatabase.OPEN_READONLY
                    )
                    try {
                        database.rawQuery("PRAGMA quick_check", null).use { cursor ->
                            cursor.moveToFirst() && cursor.getString(0).equals("ok", ignoreCase = true)
                        }
                    } finally {
                        database.close()
                    }
                }.getOrDefault(false)
            }

            if (isValid(target)) {
                legacy.delete()
                java.io.File(legacy.path + "-wal").delete()
                java.io.File(legacy.path + "-shm").delete()
                return target.absolutePath
            }

            if (target.exists()) target.delete()
            if (!legacy.isFile) return target.absolutePath

            val migrated = runCatching {
                val source = SQLiteDatabase.openDatabase(
                    legacy.absolutePath,
                    null,
                    SQLiteDatabase.OPEN_READWRITE
                )
                try {
                    val checkpointed = source.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { cursor ->
                        cursor.moveToFirst() &&
                            cursor.getInt(0) == 0 &&
                            cursor.getInt(2) >= cursor.getInt(1)
                    }
                    check(checkpointed) { "Database indeks masih memiliki transaksi yang belum aman dipindahkan." }
                } finally {
                    source.close()
                }

                val temporary = java.io.File(cacheDirectory, "$DATABASE_NAME.migrating")
                temporary.delete()
                java.io.FileInputStream(legacy).use { input ->
                    java.io.FileOutputStream(temporary).use { output ->
                        input.copyTo(output)
                        output.fd.sync()
                    }
                }
                check(temporary.renameTo(target)) { "Database indeks gagal dipindahkan ke cache." }
                check(isValid(target)) { "Database indeks hasil pemindahan tidak valid." }
                true
            }.getOrDefault(false)

            if (migrated) {
                legacy.delete()
                java.io.File(legacy.path + "-wal").delete()
                java.io.File(legacy.path + "-shm").delete()
                return target.absolutePath
            }

            target.delete()
            java.io.File(cacheDirectory, "$DATABASE_NAME.migrating").delete()
            // Never sacrifice the existing index if cache migration fails.
            return legacy.absolutePath
        }
    }
}
