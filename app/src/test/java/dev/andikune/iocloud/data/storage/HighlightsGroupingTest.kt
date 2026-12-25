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
    fun visualHashDistanceUsesBitDifferences() {
        assertEquals(0, HighlightsGrouping.hammingDistance(0b1010L, 0b1010L))
        assertEquals(2, HighlightsGrouping.hammingDistance(0b1010L, 0b1001L))
    }


    @Test
    fun poseDistanceRecognizesMatchingNormalizedLandmarks() {
        val pose = FloatArray(24) { index -> index / 24f }
        val nearPose = pose.copyOf().also { it[0] += 0.02f; it[1] -= 0.01f }
        assertTrue((PoseSimilarityAnalyzer.poseDistance(pose, nearPose) ?: 1f) < 0.18f)
    }

    @Test
    fun poseDistanceRejectsVeryDifferentLandmarks() {
        val first = FloatArray(24) { 0.1f }
        val second = FloatArray(24) { 0.9f }
        assertTrue((PoseSimilarityAnalyzer.poseDistance(first, second) ?: 0f) > 0.18f)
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
