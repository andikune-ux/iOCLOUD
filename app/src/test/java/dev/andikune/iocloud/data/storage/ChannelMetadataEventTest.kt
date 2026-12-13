package dev.andikune.iocloud.data.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ChannelMetadataEventTest {
    @Test
    fun eventRoundTripsFolderAndTrashMetadata() {
        val original = ChannelMetadataEvent(
            kind = "file_state",
            entityId = "987654",
            telegramMessageId = 987654L,
            folderId = "folder-123",
            deletedAt = 1_800_000_000_000L,
            updatedAt = 1_800_000_000_100L,
            actorId = "device-a"
        )
        assertEquals(original, ChannelMetadataEvent.parse(ChannelMetadataEvent.PREFIX + original.toJson()))
    }

    @Test
    fun fileRenameMetadataRoundTrips() {
        val original = ChannelMetadataEvent(
            kind = "file_state",
            entityId = "456",
            name = "dokumen-final.pdf",
            telegramMessageId = 456L,
            updatedAt = 1_800_000_000_200L,
            actorId = "device-a"
        )
        assertEquals(original, ChannelMetadataEvent.parse(ChannelMetadataEvent.PREFIX + original.toJson()))
    }

    @Test
    fun permanentDeleteTombstoneRoundTrips() {
        val original = ChannelMetadataEvent(
            kind = "file_delete",
            entityId = "123456",
            telegramMessageId = 123456L,
            updatedAt = 1_800_000_000_100L,
            actorId = "device-a"
        )
        assertEquals(original, ChannelMetadataEvent.parse(ChannelMetadataEvent.PREFIX + original.toJson()))
    }

    @Test
    fun eventWithNullFolderAndTrashRestorationRoundTrips() {
        val original = ChannelMetadataEvent(
            kind = "file_state",
            entityId = "123",
            telegramMessageId = 123L,
            folderId = null,
            deletedAt = null,
            updatedAt = 1_800_000_000_100L,
            actorId = "device-b"
        )
        assertEquals(original, ChannelMetadataEvent.parse(ChannelMetadataEvent.PREFIX + original.toJson()))
    }

    @Test
    fun unrelatedChannelTextIsNotTreatedAsMetadata() {
        assertNull(ChannelMetadataEvent.parse("Catatan biasa di channel."))
    }

    @Test
    fun unsupportedMetadataVersionIsIgnored() {
        val text = ChannelMetadataEvent.PREFIX +
            """{"version":99,"kind":"folder_delete","entity_id":"x","updated_at":1,"actor_id":"a"}"""
        assertNull(ChannelMetadataEvent.parse(text))
    }
}