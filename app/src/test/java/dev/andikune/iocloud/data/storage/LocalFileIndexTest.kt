package dev.andikune.iocloud.data.storage

import android.content.Context
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LocalFileIndexTest {
    private val context get() = RuntimeEnvironment.getApplication() as Context

    @Before
    fun clearIndexBeforeTest() {
        context.getSharedPreferences("iocloud_file_index_v1", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun newIndex() = LocalFileIndex(context)

    private fun record(
        folderId: String? = null,
        deletedAt: Long? = null,
        thumbnailFileId: Int? = 71,
        durationSeconds: Int? = 125
    ) = CloudFileRecord(
        id = "telegram:1:10",
        telegramMessageId = 10L,
        fileName = "contoh.jpg",
        mimeType = "image/jpeg",
        sizeBytes = 1024L,
        telegramFileId = 70,
        thumbnailFileId = thumbnailFileId,
        durationSeconds = durationSeconds,
        folderId = folderId,
        deletedAt = deletedAt,
        createdAt = 100L
    )

    @Test
    fun persistsThumbnailAndVirtualFolderMetadata() {
        val index = newIndex()
        val folder = index.createFolder("Dokumen")
        index.upsert(record(folderId = folder.id))

        val restored = index.all().single()
        assertEquals(folder.id, restored.folderId)
        assertEquals(71, restored.thumbnailFileId)
        assertEquals(125, restored.durationSeconds)
        assertEquals("Dokumen", index.folders().single().name)
    }

    @Test
    fun historyRefreshPreservesLocalFolderAndTrashDecisions() {
        val index = newIndex()
        val folder = index.createFolder("Arsip")
        index.upsert(record(folderId = folder.id))
        index.moveToTrash("telegram:1:10", deletedAt = 500L)
        index.upsert(record(folderId = null, deletedAt = null, thumbnailFileId = 72))

        val refreshed = index.all(includeTrash = true).single()
        assertEquals(folder.id, refreshed.folderId)
        assertEquals(500L, refreshed.deletedAt)
        assertEquals(72, refreshed.thumbnailFileId)
        assertTrue(index.trash().isNotEmpty())
        assertTrue(index.all().isEmpty())
    }

    @Test
    fun restoreAndPermanentDeleteUpdateIndex() {
        val index = newIndex()
        index.upsert(record(deletedAt = 500L))
        index.restore("telegram:1:10")
        assertNull(index.all().single().deletedAt)
        index.moveToTrash("telegram:1:10")
        index.permanentlyDelete("telegram:1:10")
        assertTrue(index.all(includeTrash = true).isEmpty())
    }

    @Test
    fun folderCannotBeDeletedWhileAnyFileReferencesIt() {
        val index = newIndex()
        val folder = index.createFolder("Penting")
        index.upsert(record(folderId = folder.id, deletedAt = 500L))

        val result = runCatching { index.deleteFolder(folder.id) }
        assertTrue(result.isFailure)
        assertEquals(folder.id, index.folders().single().id)
    }

    @Test
    fun deletingUnusedFolderSucceeds() {
        val index = newIndex()
        val folder = index.createFolder("Kosong")
        index.deleteFolder(folder.id)
        assertFalse(index.folders().any { it.id == folder.id })
    }

    @Test
    fun reconciliationRemovesOnlyMessagesMissingFromCompleteChannelHistory() {
        val index = newIndex()
        val folder = index.createFolder("Arsip")
        index.upsert(record(folderId = folder.id))
        index.upsert(record().copy(
            id = "telegram:1:11",
            telegramMessageId = 11L,
            fileName = "lama.pdf",
            telegramFileId = 72
        ))

        val removed = index.removeMessagesMissingFromChannel(setOf(10L))

        assertEquals(1, removed)
        assertEquals(listOf("telegram:1:10"), index.all(includeTrash = true).map { it.id })
        assertEquals(folder.id, index.all().single().folderId)
    }

    @Test
    fun reconciliationKeepsAllRecordsWhenAllTelegramMessagesStillExist() {
        val index = newIndex()
        index.upsert(record())
        index.upsert(record().copy(
            id = "telegram:1:11",
            telegramMessageId = 11L,
            fileName = "kedua.pdf",
            telegramFileId = 72
        ))

        val removed = index.removeMessagesMissingFromChannel(setOf(10L, 11L))

        assertEquals(0, removed)
        assertEquals(2, index.all(includeTrash = true).size)
    }
}
