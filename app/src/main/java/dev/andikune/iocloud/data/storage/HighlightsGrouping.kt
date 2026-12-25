package dev.andikune.iocloud.data.storage

import android.content.Context
import android.net.Uri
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
    enum class Kind { DAY, MONTH, LOCATION }
}

object HighlightsGrouping {
    private val locale = Locale("id", "ID")

    fun readCaptureTime(context: Context, contentUri: String): Long? =
        runCatching {
            val uri = Uri.parse(contentUri)
            context.contentResolver.openInputStream(uri)?.use { input ->
                val exif = ExifInterface(input)
                val raw = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                    ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
                    ?: return@use null
                val parser = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).apply { isLenient = false }
                val position = ParsePosition(0)
                val parsed = parser.parse(raw, position)
                if (parsed != null && position.index == raw.length) parsed.time / 1000L else null
            }
        }.getOrNull()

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
        captureTimesByCloudId: Map<String, Long> = emptyMap()
    ): List<HighlightGroup> {
        val media = files.filter {
            it.deletedAt == null &&
                (it.mimeType.startsWith("image/") || it.mimeType.startsWith("video/"))
        }.distinctBy { it.id }

        val datedMedia = media.map { file ->
            captureTimesByCloudId[file.id]?.takeIf { it > 0L }?.let { file.copy(createdAt = it) } ?: file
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

        return groups.distinctBy { it.id }.take(8)
    }

    private fun dayKey(epochSeconds: Long): Long {
        val calendar = Calendar.getInstance().apply { timeInMillis = epochSeconds * 1000L }
        return calendar.get(Calendar.YEAR) * 1000L + calendar.get(Calendar.DAY_OF_YEAR)
    }

    private fun monthKey(epochSeconds: Long): Long {
        val calendar = Calendar.getInstance().apply { timeInMillis = epochSeconds * 1000L }
        return calendar.get(Calendar.YEAR) * 12L + calendar.get(Calendar.MONTH)
    }
}
