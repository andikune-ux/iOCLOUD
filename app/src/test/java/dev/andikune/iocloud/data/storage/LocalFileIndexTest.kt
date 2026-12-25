package dev.andikune.iocloud.data.storage

import android.content.Context
import org.junit.After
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
    private val openIndexes = mutableListOf<LocalFileIndex>()

    @Before
    fun clearIndexBeforeTest() {
        closeIndexes()
        context.deleteDatabase("iocloud_file_index.db")
        context.getSharedPreferences("iocloud_file_index_v1", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After
    fun closeIndexesAfterTest() {
        closeIndexes()
    }

    private fun closeIndexes() {
        openIndexes.forEach { runCatching { it.close() } }
        openIndexes.clear()
    }

    private fun newIndex(): LocalFileIndex = LocalFileIndex(context).also(openIndexes::add)

    private fun record(
        folderId: String? = null,
        deletedAt: Long? = null,
        thumbnailFileId: Int? = 71,
        durationSeconds: Int? = 125,
        remoteUniqueId: String? = null
    ) = CloudFileRecord(
        id = "telegram:1:10",
        telegramMessageId = 10L,
        fileName = "contoh.jpg",
        mimeType = "image/jpeg",
        sizeBytes = 1024L,
        telegramFileId = 70,
        thumbnailFileId = thumbnailFileId,
        durationSeconds = durationSeconds,
        remoteUniqueId = remoteUniqueId,
        folderId = folderId,
        deletedAt = deletedAt,
        createdAt = 100L
    )

    @Test
    fun identicalTelegramMediaAcrossDifferentMessagesIsIndexedOnlyOnce() {
        val index = newIndex()
        val folder = index.createFolder("Video")
        val first = record(folderId = folder.id, remoteUniqueId = "tdlib-remote-unique-abc")
        index.upsert(first)
        index.renameFile(first.id, "nama-pilihan.jpg")

        val duplicate = record(remoteUniqueId = "tdlib-remote-unique-abc").copy(
            id = "telegram:1:11",
            telegramMessageId = 11L,
            telegramFileId = 99,
            fileName = "nama-asli-lain.jpg",
            createdAt = 200L
        )
        index.upsert(duplicate)

        val indexed = index.all(includeTrash = true)
        assertEquals(1, indexed.size)
        assertEquals("telegram:1:11", indexed.single().id)
        assertEquals(11L, indexed.single().telegramMessageId)
        assertEquals(99, indexed.single().telegramFileId)
        assertEquals("nama-pilihan.jpg", indexed.single().fileName)
        assertEquals(folder.id, indexed.single().folderId)
        assertEquals("tdlib-remote-unique-abc", indexed.single().remoteUniqueId)
    }

    @Test
    fun refreshingSameMessageUpdatesItsTelegramFileReferenceAndRemoteIdentity() {
        val index = newIndex()
        index.upsert(record())

        index.upsert(record(remoteUniqueId = "tdlib-remote-unique-refreshed").copy(
            telegramFileId = 88,
            thumbnailFileId = 89
        ))

        val refreshed = index.all(includeTrash = true).single()
        assertEquals(88, refreshed.telegramFileId)
        assertEquals(89, refreshed.thumbnailFileId)
        assertEquals("tdlib-remote-unique-refreshed", refreshed.remoteUniqueId)
    }

    @Test
    fun exactNameSizeAndMimeFallbackDeduplicatesDifferentRemoteRepresentations() {
        val index = newIndex()
        index.upsert(record(remoteUniqueId = "tdlib-remote-old"))
        index.upsert(record(remoteUniqueId = "tdlib-remote-new").copy(
            id = "telegram:1:11",
            telegramMessageId = 11L,
            telegramFileId = 99,
            durationSeconds = null
        ))

        val indexed = index.all(includeTrash = true)
        assertEquals(1, indexed.size)
        assertEquals("telegram:1:11", indexed.single().id)
        assertEquals(11L, indexed.single().telegramMessageId)
        assertEquals(125, indexed.single().durationSeconds)
        assertEquals("tdlib-remote-new", indexed.single().remoteUniqueId)
    }

    @Test
    fun sameNameAndSizeWithDifferentKnownDurationsRemainSeparate() {
        val index = newIndex()
        index.upsert(record(remoteUniqueId = "tdlib-remote-a"))
        index.upsert(record(remoteUniqueId = "tdlib-remote-b").copy(
            id = "telegram:1:11",
            telegramMessageId = 11L,
            telegramFileId = 99,
            durationSeconds = 40
        ))

        assertEquals(2, index.all(includeTrash = true).size)
    }

    @Test
    fun filesWithDifferentNamesAreNotDeduplicatedOnlyBecauseSizeMatches() {
        val index = newIndex()
        index.upsert(record(remoteUniqueId = ""))
        index.upsert(record(remoteUniqueId = "").copy(
            id = "telegram:1:11",
            telegramMessageId = 11L,
            telegramFileId = 99,
            fileName = "video-lain.jpg"
        ))

        assertEquals(2, index.all(includeTrash = true).size)
    }

    @Test
    fun historyRefreshKeepsRemoteUniqueIdAfterDatabaseReopen() {
        val first = newIndex()
        first.upsert(record(remoteUniqueId = "tdlib-remote-unique-persisted"))
        first.close()

        val reopened = newIndex()
        assertEquals(
            "tdlib-remote-unique-persisted",
            reopened.all(includeTrash = true).single().remoteUniqueId
        )
    }

    @Test
    fun migratesLegacyJsonFilesAndFoldersToSqliteWithoutLosingMetadata() {
        val prefs = context.getSharedPreferences("iocloud_file_index_v1", Context.MODE_PRIVATE)
        prefs.edit()
            .putString(
                "cloud_file_records",
                """[{"id":"telegram:1:10","message_id":10,"name":"nama-khusus.pdf","mime_type":"application/pdf","size_bytes":2048,"file_id":70,"thumbnail_file_id":71,"duration_seconds":12,"folder_id":"folder-legacy","deleted_at":500,"created_at":100}]"""
            )
            .putString(
                "virtual_folders",
                """[{"id":"folder-legacy","name":"Arsip Lama","created_at":90}]"""
            )
            .commit()

        val migrated = newIndex()
        val file = migrated.all(includeTrash = true).single()

        assertEquals("nama-khusus.pdf", file.fileName)
        assertEquals("application/pdf", file.mimeType)
        assertEquals(2048L, file.sizeBytes)
        assertEquals(71, file.thumbnailFileId)
        assertEquals(12, file.durationSeconds)
        assertEquals("folder-legacy", file.folderId)
        assertEquals(500L, file.deletedAt)
        assertEquals("Arsip Lama", migrated.folders().single().name)
        assertTrue(prefs.getBoolean("sqlite_migration_v1_done", false))
        assertNull(prefs.getString("cloud_file_records", null))
        assertNull(prefs.getString("virtual_folders", null))

        val reopened = newIndex()
        assertEquals("nama-khusus.pdf", reopened.all(includeTrash = true).single().fileName)
        assertEquals("Arsip Lama", reopened.folders().single().name)
    }

    @Test
    fun malformedLegacyIndexIsNotDeletedWhenMigrationFails() {
        val prefs = context.getSharedPreferences("iocloud_file_index_v1", Context.MODE_PRIVATE)
        val invalidJson = "[{broken"
        prefs.edit().putString("cloud_file_records", invalidJson).commit()

        val result = runCatching { newIndex() }

        assertTrue(result.isFailure)
        assertEquals(invalidJson, prefs.getString("cloud_file_records", null))
        assertFalse(prefs.getBoolean("sqlite_migration_v1_done", false))
    }

    @Test
    fun largeLegacyIndexMigratesAndFilteredQueriesReturnCorrectRows() {
        val prefs = context.getSharedPreferences("iocloud_file_index_v1", Context.MODE_PRIVATE)
        val records = org.json.JSONArray()
        repeat(1_200) { index ->
            records.put(org.json.JSONObject().apply {
                put("id", "telegram:1:${index + 1}")
                put("message_id", index + 1)
                put("name", "file-${index + 1}.bin")
                put("mime_type", "application/octet-stream")
                put("size_bytes", 4096)
                put("file_id", index + 10)
                put("folder_id", if (index % 2 == 0) "folder-a" else "folder-b")
                put("deleted_at", if (index % 100 == 0) 10_000 + index else org.json.JSONObject.NULL)
                put("created_at", 100_000L - index)
            })
        }
        val folders = org.json.JSONArray().put(
            org.json.JSONObject().put("id", "folder-a").put("name", "Arsip A").put("created_at", 1)
        ).put(
            org.json.JSONObject().put("id", "folder-b").put("name", "Arsip B").put("created_at", 2)
        )
        prefs.edit()
            .putString("cloud_file_records", records.toString())
            .putString("virtual_folders", folders.toString())
            .commit()

        val index = newIndex()

        assertEquals(1_200, index.all(includeTrash = true).size)
        assertEquals(1_188, index.all().size)
        assertEquals(588, index.inFolder("folder-a").size)
        assertEquals(12, index.trash().size)
        assertEquals("file-2.bin", index.all().first().fileName)
    }

    @Test
    fun independentIndexInstancesObserveCommittedMetadataChanges() {
        val firstDeviceView = newIndex()
        val secondDeviceView = newIndex()
        val folder = firstDeviceView.createFolder("Lintas Perangkat")
        firstDeviceView.upsert(record(folderId = folder.id))

        assertEquals("Lintas Perangkat", secondDeviceView.folders().single().name)
        assertEquals(folder.id, secondDeviceView.all().single().folderId)

        secondDeviceView.applyRemoteEvent(ChannelMetadataEvent(
            kind = "file_state",
            entityId = "10",
            name = "diubah-dari-perangkat-lain.pdf",
            telegramMessageId = 10L,
            folderId = folder.id,
            updatedAt = 50_000L,
            actorId = "device-b"
        ))

        assertEquals("diubah-dari-perangkat-lain.pdf", firstDeviceView.all().single().fileName)
    }

    @Test
    fun reopeningIndexAfterDatabaseHelperRecreationPreservesFilesAndTrash() {
        val firstSession = newIndex()
        firstSession.upsert(record())
        firstSession.moveToTrash("telegram:1:10", deletedAt = 77_000L)

        // A new helper/index instance represents a fresh application process reading the same DB.
        val nextSession = newIndex()

        assertEquals(1, nextSession.all(includeTrash = true).size)
        assertTrue(nextSession.all().isEmpty())
        assertEquals(77_000L, nextSession.trash().single().deletedAt)
    }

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
    fun remoteFileMetadataArrivingBeforeFileHistoryIsAppliedWhenFileAppears() {
        val index = newIndex()
        val folder = index.createFolder("Dokumen")
        val event = ChannelMetadataEvent(
            kind = "file_state",
            entityId = "10",
            telegramMessageId = 10L,
            folderId = folder.id,
            deletedAt = 900L,
            updatedAt = 900L,
            actorId = "device-b"
        )

        index.applyRemoteEvent(event)
        index.upsert(record())

        val restored = index.all(includeTrash = true).single()
        assertEquals(folder.id, restored.folderId)
        assertEquals(900L, restored.deletedAt)
    }

    @Test
    fun localAndRemoteFileRenamePersistAcrossIndexRefresh() {
        val index = newIndex()
        index.upsert(record())
        index.renameFile("telegram:1:10", "nama-baru.jpg")
        assertEquals("nama-baru.jpg", index.all().single().fileName)

        index.applyRemoteEvent(ChannelMetadataEvent(
            kind = "file_state",
            entityId = "10",
            name = "nama-perangkat-lain.jpg",
            telegramMessageId = 10L,
            updatedAt = 1_000L,
            actorId = "device-b"
        ))
        assertEquals("nama-perangkat-lain.jpg", index.all().single().fileName)
    }

    @Test
    fun channelHistoryRefreshDoesNotResetCustomFileName() {
        val index = newIndex()
        index.upsert(record())
        index.renameFile("telegram:1:10", "nama-khusus.jpg")
        index.upsert(record())
        assertEquals("nama-khusus.jpg", index.all().single().fileName)
    }

    @Test
    fun remoteRenameArrivingBeforeFileHistoryIsAppliedOnUpsert() {
        val index = newIndex()
        index.applyRemoteEvent(ChannelMetadataEvent(
            kind = "file_state",
            entityId = "10",
            name = "nama-remote.pdf",
            telegramMessageId = 10L,
            updatedAt = 1_100L,
            actorId = "device-b"
        ))
        index.upsert(record())
        assertEquals("nama-remote.pdf", index.all().single().fileName)
    }

    @Test
    fun newerRemoteFileMetadataWinsAndOlderEventIsIgnored() {
        val index = newIndex()
        val folder = index.createFolder("Arsip")
        index.upsert(record())
        index.applyRemoteEvent(ChannelMetadataEvent(
            kind = "file_state", entityId = "10", telegramMessageId = 10L,
            folderId = folder.id, deletedAt = 800L, updatedAt = 800L, actorId = "device-b"
        ))
        index.applyRemoteEvent(ChannelMetadataEvent(
            kind = "file_state", entityId = "10", telegramMessageId = 10L,
            folderId = null, deletedAt = null, updatedAt = 700L, actorId = "device-a"
        ))

        val result = index.all(includeTrash = true).single()
        assertEquals(folder.id, result.folderId)
        assertEquals(800L, result.deletedAt)
    }

    @Test
    fun folderDeleteTombstonePreventsOlderFolderFromReappearing() {
        val index = newIndex()
        val folder = index.createFolder("Lama")
        index.applyRemoteEvent(ChannelMetadataEvent(
            kind = "folder_delete", entityId = folder.id,
            updatedAt = 900L, actorId = "device-b"
        ))
        index.applyRemoteEvent(ChannelMetadataEvent(
            kind = "folder_upsert", entityId = folder.id, name = "Lama",
            createdAt = folder.createdAt, updatedAt = 800L, actorId = "device-a"
        ))

        assertFalse(index.folders().any { it.id == folder.id })
    }

    @Test
    fun newerOfflineFileStateCannotRestoreDeletedFolderReference() {
        val index = newIndex()
        val folder = index.createFolder("Arsip")
        index.markLocalFolderRevision(folder.id, 900L, "device-a")
        index.deleteFolder(folder.id)
        index.applyRemoteEvent(ChannelMetadataEvent(
            kind = "file_state",
            entityId = "10",
            telegramMessageId = 10L,
            folderId = folder.id,
            deletedAt = null,
            updatedAt = 1_000L,
            actorId = "offline-device"
        ))
        index.upsert(record())

        assertNull(index.all(includeTrash = true).single().folderId)
    }

    @Test
    fun remoteFolderNameConflictGetsStableDistinctName() {
        val index = newIndex()
        index.createFolder("Dokumen")
        index.applyRemoteEvent(ChannelMetadataEvent(
            kind = "folder_upsert", entityId = "remote-folder-id",
            name = "Dokumen", createdAt = 100L, updatedAt = 200L, actorId = "device-b"
        ))

        assertEquals(2, index.folders().size)
        assertEquals(2, index.folders().map { it.name.lowercase() }.distinct().size)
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
    fun equalTimestampMetadataUsesStableActorIdTieBreaker() {
        val index = newIndex()
        index.upsert(record())
        index.applyRemoteEvent(ChannelMetadataEvent(
            kind = "file_state", entityId = "10", telegramMessageId = 10L,
            name = "winner-z.pdf", updatedAt = 2_000L, actorId = "device-z"
        ))
        index.applyRemoteEvent(ChannelMetadataEvent(
            kind = "file_state", entityId = "10", telegramMessageId = 10L,
            name = "older-a.pdf", updatedAt = 2_000L, actorId = "device-a"
        ))
        assertEquals("winner-z.pdf", index.all().single().fileName)

        index.applyRemoteEvent(ChannelMetadataEvent(
            kind = "file_state", entityId = "10", telegramMessageId = 10L,
            name = "winner-zz.pdf", updatedAt = 2_000L, actorId = "device-zz"
        ))
        assertEquals("winner-zz.pdf", index.all().single().fileName)
    }

    @Test
    fun remotePermanentDeleteTombstoneRemovesFileAndPreventsResurrection() {
        val index = newIndex()
        index.upsert(record())
        index.applyRemoteEvent(ChannelMetadataEvent(
            kind = "file_delete",
            entityId = "10",
            telegramMessageId = 10L,
            updatedAt = 1_000L,
            actorId = "device-b"
        ))
        index.applyRemoteEvent(ChannelMetadataEvent(
            kind = "file_state",
            entityId = "10",
            telegramMessageId = 10L,
            folderId = "stale-folder",
            deletedAt = null,
            updatedAt = 2_000L,
            actorId = "offline-device"
        ))
        index.upsert(record().copy(fileName = "stale-history.jpg"))

        assertTrue(index.all(includeTrash = true).isEmpty())
    }

    @Test
    fun concurrentFolderNameConflictsResolveIdenticallyRegardlessOfArrivalOrder() {
        val first = newIndex()
        val second = newIndex()
        val a = ChannelMetadataEvent(
            kind = "folder_upsert", entityId = "folder-alpha",
            name = "Dokumen", createdAt = 100L, updatedAt = 200L, actorId = "device-a"
        )
        val b = ChannelMetadataEvent(
            kind = "folder_upsert", entityId = "folder-bravo",
            name = "Dokumen", createdAt = 100L, updatedAt = 201L, actorId = "device-b"
        )

        first.applyRemoteEvent(a)
        first.applyRemoteEvent(b)
        val firstOrder = first.folders().map { it.id to it.name }.sortedBy { it.first }

        first.close()
        second.close()
        context.deleteDatabase("iocloud_file_index.db")
        context.getSharedPreferences("iocloud_file_index_v1", Context.MODE_PRIVATE)
            .edit().clear().commit()
        val reverseIndex = newIndex()
        reverseIndex.applyRemoteEvent(b)
        reverseIndex.applyRemoteEvent(a)
        val reverseOrder = reverseIndex.folders().map { it.id to it.name }.sortedBy { it.first }

        assertEquals(firstOrder, reverseOrder)
        reverseIndex.close()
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

    @Test
    fun trashCountdownStartsOnFirstMoveAndExpiresAtThirtyDays() {
        val index = newIndex()
        index.upsert(record())

        index.moveToTrash("telegram:1:10", deletedAt = 1_000L)
        index.moveToTrash("telegram:1:10", deletedAt = 2_000L)

        assertEquals(1_000L, index.trash().single().deletedAt)
        assertTrue(index.expiredTrashFiles(1_000L + LocalFileIndex.TRASH_RETENTION_MILLIS - 1L).isEmpty())
        assertEquals(
            "telegram:1:10",
            index.expiredTrashFiles(1_000L + LocalFileIndex.TRASH_RETENTION_MILLIS).single().id
        )
    }

    @Test
    fun restoringFileRemovesItsTrashExpirationTimestamp() {
        val index = newIndex()
        index.upsert(record())
        index.moveToTrash("telegram:1:10", deletedAt = 1_000L)

        index.restore("telegram:1:10")

        assertNull(index.all(includeTrash = true).single().deletedAt)
        assertTrue(index.expiredTrashFiles(Long.MAX_VALUE).isEmpty())
    }
    @Test
    fun concurrentIndexConstructionUsesOneSafeDatabaseOpenPath() {
        val start = java.util.concurrent.CountDownLatch(1)
        val executor = java.util.concurrent.Executors.newFixedThreadPool(8)
        try {
            val tasks = (0 until 8).map {
                executor.submit {
                    check(start.await(10, java.util.concurrent.TimeUnit.SECONDS))
                    repeat(5) {
                        LocalFileIndex(context).all(includeTrash = true)
                    }
                }
            }
            start.countDown()
            tasks.forEach { it.get(20, java.util.concurrent.TimeUnit.SECONDS) }
        } finally {
            executor.shutdownNow()
        }
    }

}
