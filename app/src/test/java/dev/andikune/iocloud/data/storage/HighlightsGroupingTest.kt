package dev.andikune.iocloud.data.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HighlightsGroupingTest {
    @Test
    fun groupsPhotoAndVideoFromSameDay() {
        val files = listOf(
            file("photo-1", "image/jpeg", 1_735_689_600L),
            file("video-1", "video/mp4", 1_735_690_200L),
            file("document-1", "application/pdf", 1_735_690_400L)
        )
        val groups = HighlightsGrouping.build(files)
        assertTrue(groups.any { it.kind == HighlightGroup.Kind.DAY && it.files.size == 2 })
        assertTrue(groups.flatMap { it.files }.none { it.id == "document-1" })
    }

    @Test
    fun excludesDeletedFilesAndDoesNotCreateSingleItemMemory() {
        val files = listOf(
            file("deleted-1", "image/jpeg", 1_735_689_600L, deletedAt = 1_735_700_000L),
            file("single-1", "video/mp4", 1_735_690_200L)
        )
        assertTrue(HighlightsGrouping.build(files).isEmpty())
    }

    @Test
    fun prefersOriginalCaptureTimeWhenExifMetadataExists() {
        val files = listOf(
            file("camera-a", "image/jpeg", 1_735_689_600L),
            file("camera-b", "image/jpeg", 1_735_776_000L)
        )
        val captureTimes = mapOf(
            "camera-a" to 1_735_689_600L,
            "camera-b" to 1_735_690_200L
        )

        val groups = HighlightsGrouping.build(
            files = files,
            captureTimesByCloudId = captureTimes
        )

        assertTrue(groups.any {
            it.kind == HighlightGroup.Kind.DAY &&
                it.files.map(CloudFileRecord::id).toSet() == setOf("camera-a", "camera-b")
        })
    }

    @Test
    fun groupsByOriginalCaptureTimeInsteadOfTelegramUploadTime() {
        val files = listOf(
            file("captured-a", "image/jpeg", 1_735_689_600L).copy(capturedAt = 1_700_000_000L),
            file("captured-b", "video/mp4", 1_735_776_000L).copy(capturedAt = 1_700_000_300L)
        )

        val groups = HighlightsGrouping.build(files)
        val dayGroup = groups.firstOrNull { it.kind == HighlightGroup.Kind.DAY }

        assertEquals(setOf("captured-a", "captured-b"), dayGroup?.files?.map { it.id }?.toSet())
        assertEquals(1_700_000_300L, dayGroup?.files?.maxOfOrNull { it.createdAt })
    }

    @Test
    fun groupsFourMediaItemsByMonth() {
        val files = listOf(
            file("a", "image/jpeg", 1_735_689_600L),
            file("b", "video/mp4", 1_735_690_200L),
            file("c", "image/jpeg", 1_735_691_000L),
            file("d", "video/mp4", 1_735_692_000L)
        )
        val monthGroup = HighlightsGrouping.build(files).firstOrNull { it.kind == HighlightGroup.Kind.MONTH }
        assertEquals(4, monthGroup?.files?.size)
    }


    @Test
    fun groupsMediaCapturedWithinSameThirtyMinuteMoment() {
        val start = 1_735_689_600L
        val files = listOf(
            file("moment-photo", "image/jpeg", start),
            file("moment-video", "video/mp4", start + 12 * 60L),
            file("later-photo", "image/jpeg", start + 45 * 60L)
        )

        val moment = HighlightsGrouping.build(files)
            .firstOrNull { it.kind == HighlightGroup.Kind.MOMENT }

        assertEquals(setOf("moment-photo", "moment-video"), moment?.files?.map { it.id }?.toSet())
    }

    @Test
    fun parsesVideoCreationTimeWithUtcAndOffsetFormats() {
        assertEquals(1_700_000_000L, HighlightsGrouping.parseVideoDate("2023-11-14T22:13:20Z"))
        assertEquals(1_700_000_000L, HighlightsGrouping.parseVideoDate("2023-11-14T22:13:20+00:00"))
        assertEquals(1_700_000_000L, HighlightsGrouping.parseVideoDate("UTC 2023-11-14T22:13:20Z"))
    }

    @Test
    fun parsesExifOriginalTimeWithTimezoneOffset() {
        assertEquals(
            1_700_000_000L,
            HighlightsGrouping.parseExifDate("2023:11:14 22:13:20", "+00:00", "123")
        )
    }

    @Test
    fun visualHashDistanceUsesBitDifferences() {
        assertEquals(0, HighlightsGrouping.hammingDistance(0b1010L, 0b1010L))
        assertEquals(2, HighlightsGrouping.hammingDistance(0b1010L, 0b1001L))
    }


    private fun file(
        id: String,
        mime: String,
        createdAt: Long,
        deletedAt: Long? = null
    ) = CloudFileRecord(
        id = id,
        telegramMessageId = id.hashCode().toLong().let { kotlin.math.abs(it).coerceAtLeast(1L) },
        fileName = "$id.${if (mime.startsWith("video/")) "mp4" else if (mime.startsWith("image/")) "jpg" else "pdf"}",
        mimeType = mime,
        sizeBytes = 1024L,
        telegramFileId = 1,
        deletedAt = deletedAt,
        createdAt = createdAt
    )
}
