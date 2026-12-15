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
            AutoBackupDatabase.STATUS_COMPLETED,
            retryCount = 2,
            telegramMessageId = 9876L
        )

        assertEquals(2L, db.updateContentHash("video:2", "c".repeat(64)))
        val changed = requireNotNull(db.getRecord("video:2"))
        assertEquals(2L, changed.version)
        assertEquals(0, changed.retryCount)
        assertNull(changed.telegramMessageId)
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
