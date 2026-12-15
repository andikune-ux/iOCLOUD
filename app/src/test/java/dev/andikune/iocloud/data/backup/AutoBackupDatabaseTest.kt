package dev.andikune.iocloud.data.backup

import android.content.Context
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AutoBackupDatabaseTest {
    private val context get() = RuntimeEnvironment.getApplication() as Context
    private var database: AutoBackupDatabase? = null

    @Before
    fun setUp() {
        database?.close()
        context.deleteDatabase("iocloud_auto_backup.db")
        database = AutoBackupDatabase(context)
    }

    @After
    fun tearDown() {
        database?.close()
        database = null
    }

    @Test
    fun persistsSettingsAndManualStopState() {
        val db = requireNotNull(database)
        db.saveSettings(AutoBackupDatabase.Settings(
            enabled = true,
            allNetworks = true,
            quality = AutoBackupDatabase.QUALITY_ORIGINAL,
            stoppedByUser = true
        ))

        val restored = AutoBackupDatabase(context)
        try {
            assertEquals(true, restored.settings().enabled)
            assertEquals(true, restored.settings().allNetworks)
            assertEquals(AutoBackupDatabase.QUALITY_ORIGINAL, restored.settings().quality)
            assertEquals(true, restored.settings().stoppedByUser)
        } finally {
            restored.close()
        }
    }

    @Test
    fun firstHashUsesInitialVersionAndUnchangedHashDoesNotCreateVersion() {
        val db = requireNotNull(database)
        db.registerSource("image:1", "content://media/1", 10L, 100L, "image/jpeg")

        val first = "a".repeat(64)
        assertEquals(1L, db.updateContentHash("image:1", first))
        assertEquals(1L, db.updateContentHash("image:1", first))
        assertEquals(first, db.getRecord("image:1")?.sha256)
        assertEquals(AutoBackupDatabase.STATUS_PENDING, db.getRecord("image:1")?.status)
    }

    @Test
    fun changedContentCreatesNewVersionAndResetsRetryAndTelegramIdentity() {
        val db = requireNotNull(database)
        db.registerSource("video:2", "content://media/2", 20L, 200L, "video/mp4")
        db.updateContentHash("video:2", "b".repeat(64))
        db.updateState(
            "video:2",
            AutoBackupDatabase.STATUS_UPLOADING,
            retryCount = 2,
            telegramMessageId = 9876L,
            transferHistoryId = "transfer-123"
        )
        assertEquals("transfer-123", db.getRecord("video:2")?.transferHistoryId)

        assertEquals(2L, db.updateContentHash("video:2", "c".repeat(64)))
        val changed = requireNotNull(db.getRecord("video:2"))
        assertEquals(2L, changed.version)
        assertEquals(0, changed.retryCount)
        assertNull(changed.telegramMessageId)
        assertNull(changed.transferHistoryId)
        assertEquals(AutoBackupDatabase.STATUS_PENDING, changed.status)
    }

    @Test
    fun failedRecordRemainsFailedWhenSameSourceIsScannedAgain() {
        val db = requireNotNull(database)
        db.registerSource("image:3", "content://media/3", 30L, 300L, "image/png")
        db.updateContentHash("image:3", "d".repeat(64))
        db.updateState("image:3", AutoBackupDatabase.STATUS_FAILED, retryCount = 3)

        db.registerSource("image:3", "content://media/3", 31L, 300L, "image/png")
        db.updateContentHash("image:3", "d".repeat(64))

        assertEquals(AutoBackupDatabase.STATUS_FAILED, db.getRecord("image:3")?.status)
        assertEquals(3, db.getRecord("image:3")?.retryCount)
    }


    @Test
    fun upgradingVersionOnePreservesRowsAndAddsTransferIdentity() {
        val path = context.getDatabasePath("iocloud_auto_backup.db")
        path.parentFile?.mkdirs()
        val legacy = android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(path, null)
        legacy.execSQL(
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
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        legacy.execSQL(
            "INSERT INTO backup_media(source_id, source_uri, mime_type, updated_at) VALUES('image:9', 'content://media/9', 'image/jpeg', 1)"
        )
        legacy.version = 1
        legacy.close()

        val migrated = AutoBackupDatabase(context)
        try {
            assertEquals("content://media/9", migrated.getRecord("image:9")?.sourceUri)
            migrated.updateState(
                "image:9",
                AutoBackupDatabase.STATUS_UPLOADING,
                transferHistoryId = "restored-transfer"
            )
            assertEquals("restored-transfer", migrated.getRecord("image:9")?.transferHistoryId)
        } finally {
            migrated.close()
        }
    }

    @Test
    fun completedCloudCopyIsRetainedWhenSourceRecordIsNotRescanned() {
        val db = requireNotNull(database)
        db.registerSource("image:4", "content://media/4", 40L, 400L, "image/jpeg")
        db.updateContentHash("image:4", "e".repeat(64))
        db.updateState("image:4", AutoBackupDatabase.STATUS_COMPLETED, telegramMessageId = 123L)

        assertNotEquals(null, db.getRecord("image:4"))
        assertEquals(1, db.counts()[AutoBackupDatabase.STATUS_COMPLETED])
        assertTrue(db.recordsWithStatus(AutoBackupDatabase.STATUS_PENDING).isEmpty())
    }
}
