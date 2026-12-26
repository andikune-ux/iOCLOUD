package dev.andikune.iocloud.data.storage

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.media.MediaMetadataRetriever
import androidx.exifinterface.media.ExifInterface
import java.text.SimpleDateFormat
import java.text.ParsePosition
import java.util.Calendar
import java.util.Locale

/**
 * Builds lightweight memory groups from metadata already available on the device.
 * It never downloads Telegram media. Location groups are created only when a local
 * media file contains readable GPS EXIF metadata.
 */
data class HighlightGroup(
    val id: String,
    val title: String,
    val subtitle: String,
    val files: List<CloudFileRecord>,
    val kind: Kind
) {
    enum class Kind { DAY, MONTH, MOMENT, LOCATION, VISUAL, PERSON }
}

object HighlightsGrouping {
    private val locale = Locale("id", "ID")

    fun readCaptureTime(context: Context, contentUri: String): Long? {
        val uri = Uri.parse(contentUri)
        val exifTime = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val exif = ExifInterface(input)
                val raw = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                    ?: exif.getAttribute(ExifInterface.TAG_DATETIME_DIGITIZED)
                    ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
                    ?: return@use null
                val offset = exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL)
                    ?: exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_DIGITIZED)
                    ?: exif.getAttribute(ExifInterface.TAG_OFFSET_TIME)
                val subseconds = exif.getAttribute(ExifInterface.TAG_SUBSEC_TIME_ORIGINAL)
                    ?: exif.getAttribute(ExifInterface.TAG_SUBSEC_TIME_DIGITIZED)
                    ?: exif.getAttribute(ExifInterface.TAG_SUBSEC_TIME)
                parseExifDate(raw, offset, subseconds)
            }
        }.getOrNull()
        if (exifTime != null) return exifTime

        // MP4/MOV creation_time is independent of the Telegram message/upload date.
        return runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                parseVideoDate(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE))
            } finally {
                retriever.release()
            }
        }.getOrNull()
    }

    @Suppress("UNUSED_PARAMETER")
    internal fun parseExifDate(raw: String, offset: String?, subseconds: String? = null): Long? {
        // Camera EXIF timestamps may include fractional seconds or a separate subsecond tag.
        val cleanRaw = raw.trim().replace(Regex("\\.\\d+$"), "")
        val normalizedOffset = offset?.trim()
            ?.takeIf { it.matches(Regex("[+-]\\d{2}:?\\d{2}")) }
            ?.replace(":", "")
        val value = if (normalizedOffset != null) cleanRaw + normalizedOffset else cleanRaw
        val format = if (normalizedOffset != null) "yyyy:MM:dd HH:mm:ssZ" else "yyyy:MM:dd HH:mm:ss"
        val parser = SimpleDateFormat(format, Locale.US).apply { isLenient = false }
        val position = ParsePosition(0)
        val parsed = parser.parse(value, position) ?: return null
        if (position.index != value.length) return null
        return parsed.time / 1000L
    }

    internal fun parseVideoDate(raw: String?): Long? {
        val value = raw?.trim()?.removePrefix("UTC ")?.takeIf { it.isNotEmpty() } ?: return null
        val normalized = value.replace(Regex("([+-]\\d{2}):(\\d{2})$"), "$1$2")
        val formats = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSSZ",
            "yyyy-MM-dd'T'HH:mm:ssZ",
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyyMMdd'T'HHmmss.SSS'Z'",
            "yyyyMMdd'T'HHmmss'Z'",
            "yyyy-MM-dd HH:mm:ss",
            "yyyy-MM-dd"
        )
        for (format in formats) {
            val parser = SimpleDateFormat(format, Locale.US).apply {
                isLenient = false
                if (format.endsWith("'Z'")) timeZone = java.util.TimeZone.getTimeZone("UTC")
            }
            val position = ParsePosition(0)
            val parsed = parser.parse(normalized, position)
            if (parsed != null && position.index == normalized.length) return parsed.time / 1000L
        }
        return null
    }

    fun readLocation(context: Context, contentUri: String): Pair<Double, Double>? =
        runCatching {
            val uri = Uri.parse(contentUri)
            context.contentResolver.openInputStream(uri)?.use { input ->
                val coordinates = ExifInterface(input).latLong ?: return@use null
                if (coordinates.size < 2) null
                else coordinates[0].toDouble() to coordinates[1].toDouble()
            }
        }.getOrNull()

    fun build(
        files: List<CloudFileRecord>,
        locationsByCloudId: Map<String, Pair<Double, Double>> = emptyMap(),
        captureTimesByCloudId: Map<String, Long> = emptyMap(),
        thumbnailsByCloudId: Map<String, String> = emptyMap()
    ): List<HighlightGroup> {
        val media = files.filter {
            it.deletedAt == null &&
                (it.mimeType.startsWith("image/") || it.mimeType.startsWith("video/"))
        }.distinctBy { it.id }

        val datedMedia = media.map { file ->
            val originalCaptureTime = captureTimesByCloudId[file.id]
                ?.takeIf { it > 0L } ?: file.capturedAt?.takeIf { it > 0L }
            originalCaptureTime?.let { file.copy(createdAt = it) } ?: file
        }
        val groups = mutableListOf<HighlightGroup>()
        val dayFormat = SimpleDateFormat("EEEE, d MMMM yyyy", locale)
        val monthFormat = SimpleDateFormat("MMMM yyyy", locale)

        datedMedia.groupBy { dayKey(it.createdAt) }
            .filterValues { it.size >= 2 }
            .entries
            .sortedByDescending { it.key }
            .take(3)
            .forEach { (key, items) ->
                val date = java.util.Date(items.maxOf { it.createdAt } * 1000L)
                groups += HighlightGroup(
                    id = "day:$key",
                    title = dayFormat.format(date).replaceFirstChar { it.uppercase(locale) },
                    subtitle = "${items.size} foto dan video",
                    files = items.sortedByDescending { it.createdAt },
                    kind = HighlightGroup.Kind.DAY
                )
            }

        datedMedia.groupBy { monthKey(it.createdAt) }
            .filterValues { it.size >= 4 }
            .entries
            .sortedByDescending { it.key }
            .take(2)
            .forEach { (key, items) ->
                val date = java.util.Date(items.maxOf { it.createdAt } * 1000L)
                groups += HighlightGroup(
                    id = "month:$key",
                    title = monthFormat.format(date).replaceFirstChar { it.uppercase(locale) },
                    subtitle = "${items.size} kenangan bulan ini",
                    files = items.sortedByDescending { it.createdAt },
                    kind = HighlightGroup.Kind.MONTH
                )
            }

        buildMomentGroups(datedMedia).forEach(groups::add)

        val locationGroups = datedMedia.mapNotNull { file ->
            if (!file.mimeType.startsWith("image/")) return@mapNotNull null
            val coordinates = locationsByCloudId[file.id] ?: return@mapNotNull null
            val key = "${"%.3f".format(Locale.US, coordinates.first)},${"%.3f".format(Locale.US, coordinates.second)}"
            key to file
        }.groupBy({ it.first }, { it.second })

        locationGroups.entries
            .filter { it.value.size >= 2 }
            .sortedByDescending { entry -> entry.value.maxOf { it.createdAt } }
            .take(3)
            .forEach { (key, items) ->
                groups += HighlightGroup(
                    id = "location:$key",
                    title = "Lokasi yang sama",
                    subtitle = "${items.size} foto dengan metadata lokasi",
                    files = items.sortedByDescending { it.createdAt },
                    kind = HighlightGroup.Kind.LOCATION
                )
            }

        buildVisualGroups(datedMedia, thumbnailsByCloudId).forEach(groups::add)

        return groups.distinctBy { it.id }.take(8)
    }

    /**
     * Groups media captured within one short time window. EXIF capture timestamps
     * are preferred by build(); Telegram message timestamps are the fallback.
     * The window is anchored to the first item to avoid long chained sessions.
     */
    private fun buildMomentGroups(media: List<CloudFileRecord>): List<HighlightGroup> {
        val sorted = media.sortedBy { it.createdAt }
        val clusters = mutableListOf<List<CloudFileRecord>>()
        var current = mutableListOf<CloudFileRecord>()
        var anchorTime = 0L

        sorted.forEach { file ->
            if (current.isEmpty()) {
                current = mutableListOf(file)
                anchorTime = file.createdAt
            } else if (file.createdAt - anchorTime <= MOMENT_WINDOW_SECONDS) {
                current += file
            } else {
                if (current.size >= 2) clusters += current.toList()
                current = mutableListOf(file)
                anchorTime = file.createdAt
            }
        }
        if (current.size >= 2) clusters += current.toList()

        return clusters.sortedByDescending { cluster -> cluster.last().createdAt }
            .take(MAX_MOMENT_GROUPS)
            .map { cluster ->
                val ordered = cluster.sortedByDescending { it.createdAt }
                HighlightGroup(
                    id = "moment:${ordered.last().id}:${ordered.first().id}",
                    title = "Momen berdekatan",
                    subtitle = "${ordered.size} foto dan video dalam rentang 30 menit",
                    files = ordered,
                    kind = HighlightGroup.Kind.MOMENT
                )
            }
    }

    /**
     * Finds visually similar cached thumbnails only. This is a lightweight visual
     * similarity signal, not person recognition or a pose classifier.
     */
    private fun buildVisualGroups(
        media: List<CloudFileRecord>,
        thumbnailsByCloudId: Map<String, String>
    ): List<HighlightGroup> {
        val fingerprints = media.asSequence()
            .filter { it.mimeType.startsWith("image/") || it.mimeType.startsWith("video/") }
            .mapNotNull { file ->
                val path = thumbnailsByCloudId[file.id] ?: return@mapNotNull null
                readDifferenceHash(path)?.let { file to it }
            }
            .sortedByDescending { it.first.createdAt }
            .take(160)
            .toList()

        val remaining = fingerprints.toMutableList()
        val result = mutableListOf<HighlightGroup>()
        while (remaining.isNotEmpty() && result.size < 2) {
            val seed = remaining.removeAt(0)
            val matches = remaining.filter { (_, hash) ->
                hammingDistance(seed.second, hash) <= VISUAL_DISTANCE_LIMIT
            }
            if (matches.isEmpty()) continue

            remaining.removeAll(matches.toSet())
            val items = (listOf(seed.first) + matches.map { it.first })
                .distinctBy { it.id }
                .sortedByDescending { it.createdAt }
            if (items.size < 2) continue

            result += HighlightGroup(
                id = "visual:${items.first().id}",
                title = "Momen visual mirip",
                subtitle = "${items.size} foto dan video dengan tampilan serupa",
                files = items,
                kind = HighlightGroup.Kind.VISUAL
            )
        }
        return result
    }

    private fun readDifferenceHash(path: String): Long? = runCatching {
        val source = BitmapFactory.decodeFile(path) ?: return null
        val scaled = Bitmap.createScaledBitmap(source, 9, 8, true)
        if (scaled !== source) source.recycle()
        var hash = 0L
        for (y in 0 until 8) {
            for (x in 0 until 8) {
                val left = scaled.getPixel(x, y)
                val right = scaled.getPixel(x + 1, y)
                val leftGray = (((left shr 16) and 0xFF) * 299 + ((left shr 8) and 0xFF) * 587 + (left and 0xFF) * 114) / 1000
                val rightGray = (((right shr 16) and 0xFF) * 299 + ((right shr 8) and 0xFF) * 587 + (right and 0xFF) * 114) / 1000
                if (leftGray > rightGray) hash = hash or (1L shl (y * 8 + x))
            }
        }
        scaled.recycle()
        hash
    }.getOrNull()

    internal fun hammingDistance(first: Long, second: Long): Int =
        java.lang.Long.bitCount(first xor second)

    private const val VISUAL_DISTANCE_LIMIT = 12
    private const val MOMENT_WINDOW_SECONDS = 30L * 60L
    private const val MAX_MOMENT_GROUPS = 3

    private fun dayKey(epochSeconds: Long): Long {
        val calendar = Calendar.getInstance().apply { timeInMillis = epochSeconds * 1000L }
        return calendar.get(Calendar.YEAR) * 1000L + calendar.get(Calendar.DAY_OF_YEAR)
    }

    private fun monthKey(epochSeconds: Long): Long {
        val calendar = Calendar.getInstance().apply { timeInMillis = epochSeconds * 1000L }
        return calendar.get(Calendar.YEAR) * 12L + calendar.get(Calendar.MONTH)
    }
}
