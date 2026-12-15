package dev.andikune.iocloud.data.backup

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Persistent, local-only state for iOGaleri automatic backups.
 *
 * A source URI identifies a MediaStore item; SHA-256 identifies its actual content.
 * Uploaded rows are retained when the local source is deleted so cloud copies are
 * never removed as a side effect of a gallery scan.
 */
class AutoBackupDatabase(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    DATABASE_NAME,
    null,
    DATABASE_VERSION
) {
    data class Record(
        val sourceId: String,
        val sourceUri: String,
        val sha256: String?,
        val version: Long,
        val status: String,
        val retryCount: Int,
        val telegramMessageId: Long?,
        val modifiedAt: Long,
        val sizeBytes: Long,
        val mimeType: String,
        val temporaryPath: String?,
        val transferHistoryId: String?,
        val updatedAt: Long
    )

    data class Settings(
        val enabled: Boolean = false,
        val allNetworks: Boolean = false,
        val quality: String = QUALITY_MEDIUM,
        val stoppedByUser: Boolean = false
    )

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE backup_media (
                source_id TEXT PRIMARY KEY NOT NULL,
                source_uri TEXT NOT NULL,
                sha256 TEXT,
                version INTEGER NOT NULL DEFAULT 1,
                status TEXT NOT NULL DEFAULT 'PENDING',
                retry_count INTEGER NOT NULL DEFAULT 0,
                telegram_message_id INTEGER,
                modified_at INTEGER NOT NULL DEFAULT 0,
                size_bytes INTEGER NOT NULL DEFAULT 0,
                mime_type TEXT NOT NULL,
                temporary_path TEXT,
                transfer_history_id TEXT,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_backup_media_status ON backup_media(status, updated_at)")
        db.execSQL(
            """
            CREATE TABLE backup_settings (
                id INTEGER PRIMARY KEY CHECK(id = 1),
                enabled INTEGER NOT NULL DEFAULT 0,
                all_networks INTEGER NOT NULL DEFAULT 0,
                quality TEXT NOT NULL DEFAULT '$QUALITY_MEDIUM',
                stopped_by_user INTEGER NOT NULL DEFAULT 0,
                last_scan_at INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("INSERT INTO backup_settings(id) VALUES(1)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE backup_media ADD COLUMN transfer_history_id TEXT")
        }
    }

    @Synchronized
    fun settings(): Settings {
        readableDatabase.rawQuery(
            "SELECT enabled, all_networks, quality, stopped_by_user FROM backup_settings WHERE id=1",
            null
        ).use { cursor ->
            if (!cursor.moveToFirst()) return Settings()
            return Settings(
                enabled = cursor.getInt(0) == 1,
                allNetworks = cursor.getInt(1) == 1,
                quality = cursor.getString(2).takeIf { it == QUALITY_ORIGINAL } ?: QUALITY_MEDIUM,
                stoppedByUser = cursor.getInt(3) == 1
            )
        }
    }

    @Synchronized
    fun saveSettings(settings: Settings) {
        val values = ContentValues().apply {
            put("enabled", if (settings.enabled) 1 else 0)
            put("all_networks", if (settings.allNetworks) 1 else 0)
            put("quality", if (settings.quality == QUALITY_ORIGINAL) QUALITY_ORIGINAL else QUALITY_MEDIUM)
            put("stopped_by_user", if (settings.stoppedByUser) 1 else 0)
        }
        writableDatabase.update("backup_settings", values, "id=1", null)
    }

    @Synchronized
    fun markScanCompleted(atMillis: Long = System.currentTimeMillis()) {
        writableDatabase.execSQL("UPDATE backup_settings SET last_scan_at=? WHERE id=1", arrayOf(atMillis))
    }

    @Synchronized
    fun lastScanAt(): Long =
        readableDatabase.rawQuery("SELECT last_scan_at FROM backup_settings WHERE id=1", null).use {
            if (it.moveToFirst()) it.getLong(0) else 0L
        }

    /**
     * Registers the latest source snapshot. An already uploaded content version
     * is preserved; changed content creates a new pending version when hashed.
     */
    @Synchronized
    fun registerSource(
        sourceId: String,
        sourceUri: String,
        modifiedAt: Long,
        sizeBytes: Long,
        mimeType: String
    ) {
        require(sourceId.isNotBlank() && sourceUri.isNotBlank() && mimeType.isNotBlank())
        val db = writableDatabase
        val existing = getRecord(sourceId)
        val values = ContentValues().apply {
            put("source_id", sourceId)
            put("source_uri", sourceUri)
            put("modified_at", modifiedAt)
            put("size_bytes", sizeBytes.coerceAtLeast(0L))
            put("mime_type", mimeType)
            put("updated_at", System.currentTimeMillis())
            if (existing == null) {
                put("version", 1L)
                put("status", STATUS_PENDING)
                put("retry_count", 0)
            } else {
                put("sha256", existing.sha256)
                put("version", existing.version)
                put("status", existing.status)
                put("retry_count", existing.retryCount)
                existing.telegramMessageId?.let { put("telegram_message_id", it) }
                existing.temporaryPath?.let { put("temporary_path", it) }
                existing.transferHistoryId?.let { put("transfer_history_id", it) }
            }
        }
        db.insertWithOnConflict("backup_media", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    /** Finds a previously verified cloud copy of identical content from another source. */
    @Synchronized
    fun completedRecordWithHash(sha256: String, excludingSourceId: String): Record? {
        if (!sha256.matches(Regex("[a-fA-F0-9]{64}"))) return null
        readableDatabase.rawQuery(
            "SELECT * FROM backup_media WHERE status=? AND lower(sha256)=? AND source_id<>? AND telegram_message_id IS NOT NULL ORDER BY updated_at DESC LIMIT 1",
            arrayOf(STATUS_COMPLETED, sha256.lowercase(), excludingSourceId)
        ).use { cursor ->
            return if (cursor.moveToFirst()) cursor.toRecord() else null
        }
    }

    @Synchronized
    fun updateContentHash(sourceId: String, sha256: String): Long {
        require(sha256.matches(Regex("[a-fA-F0-9]{64}"))) { "SHA-256 tidak valid." }
        val current = getRecord(sourceId) ?: error("Media belum terdaftar.")
        if (current.sha256.equals(sha256, ignoreCase = true)) return current.version
        val nextVersion = if (current.sha256.isNullOrBlank()) current.version else current.version + 1L
        val values = ContentValues().apply {
            put("sha256", sha256.lowercase())
            put("version", nextVersion)
            put("status", STATUS_PENDING)
            put("retry_count", 0)
            putNull("telegram_message_id")
            putNull("temporary_path")
            putNull("transfer_history_id")
            put("updated_at", System.currentTimeMillis())
        }
        writableDatabase.update("backup_media", values, "source_id=?", arrayOf(sourceId))
        return nextVersion
    }

    @Synchronized
    fun updateState(
        sourceId: String,
        status: String,
        retryCount: Int? = null,
        telegramMessageId: Long? = null,
        temporaryPath: String? = null,
        transferHistoryId: String? = null
    ) {
        require(status in ALL_STATUSES) { "Status backup tidak dikenal." }
        val values = ContentValues().apply {
            put("status", status)
            put("updated_at", System.currentTimeMillis())
            retryCount?.let { put("retry_count", it.coerceAtLeast(0)) }
            if (telegramMessageId != null) put("telegram_message_id", telegramMessageId)
            if (temporaryPath != null) put("temporary_path", temporaryPath)
            if (transferHistoryId != null) put("transfer_history_id", transferHistoryId)
        }
        writableDatabase.update("backup_media", values, "source_id=?", arrayOf(sourceId))
    }

    @Synchronized
    fun getRecord(sourceId: String): Record? =
        readableDatabase.query(
            "backup_media",
            null,
            "source_id=?",
            arrayOf(sourceId),
            null,
            null,
            null,
            "1"
        ).use { cursor -> if (cursor.moveToFirst()) cursor.toRecord() else null }

    @Synchronized
    fun recordsWithStatus(vararg statuses: String): List<Record> {
        if (statuses.isEmpty()) return emptyList()
        val placeholders = statuses.joinToString(",") { "?" }
        return readableDatabase.query(
            "backup_media",
            null,
            "status IN ($placeholders)",
            statuses,
            null,
            null,
            "updated_at ASC"
        ).use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.toRecord()) }
        }
    }

    /**
     * Explicitly retries one item that exhausted its automatic attempts.
     * Other failed items remain untouched.
     */
    @Synchronized
    fun retryFailed(sourceId: String): Boolean {
        val current = getRecord(sourceId) ?: return false
        if (current.status != STATUS_FAILED) return false
        updateState(
            sourceId,
            STATUS_PENDING,
            retryCount = 0,
            temporaryPath = "",
            transferHistoryId = ""
        )
        return true
    }

    @Synchronized
    fun counts(): Map<String, Int> {
        val result = linkedMapOf<String, Int>()
        readableDatabase.rawQuery(
            "SELECT status, COUNT(*) FROM backup_media GROUP BY status",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) result[cursor.getString(0)] = cursor.getInt(1)
        }
        return result
    }

    private fun android.database.Cursor.toRecord() = Record(
        sourceId = getString(getColumnIndexOrThrow("source_id")),
        sourceUri = getString(getColumnIndexOrThrow("source_uri")),
        sha256 = getString(getColumnIndexOrThrow("sha256")),
        version = getLong(getColumnIndexOrThrow("version")),
        status = getString(getColumnIndexOrThrow("status")),
        retryCount = getInt(getColumnIndexOrThrow("retry_count")),
        telegramMessageId = getColumnIndexOrThrow("telegram_message_id")
            .let { if (isNull(it)) null else getLong(it) },
        modifiedAt = getLong(getColumnIndexOrThrow("modified_at")),
        sizeBytes = getLong(getColumnIndexOrThrow("size_bytes")),
        mimeType = getString(getColumnIndexOrThrow("mime_type")),
        temporaryPath = getString(getColumnIndexOrThrow("temporary_path")),
        transferHistoryId = getColumnIndex("transfer_history_id").takeIf { it >= 0 && !isNull(it) }?.let { getString(it) },
        updatedAt = getLong(getColumnIndexOrThrow("updated_at"))
    )

    companion object {
        private const val DATABASE_NAME = "iocloud_auto_backup.db"
        private const val DATABASE_VERSION = 2

        const val QUALITY_ORIGINAL = "ORIGINAL"
        const val QUALITY_MEDIUM = "MEDIUM"

        const val STATUS_PENDING = "PENDING"
        const val STATUS_PREPARING = "PREPARING"
        const val STATUS_UPLOADING = "UPLOADING"
        const val STATUS_COMPLETED = "COMPLETED"
        const val STATUS_FAILED = "FAILED"
        const val STATUS_WAITING = "WAITING"
        const val STATUS_STOPPED = "STOPPED"

        private val ALL_STATUSES = setOf(
            STATUS_PENDING, STATUS_PREPARING, STATUS_UPLOADING,
            STATUS_COMPLETED, STATUS_FAILED, STATUS_WAITING, STATUS_STOPPED
        )
    }
}
