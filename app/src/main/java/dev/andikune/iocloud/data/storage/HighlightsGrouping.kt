package dev.andikune.iocloud.data.storage

import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.text.SimpleDateFormat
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

    fun build(
        files: List<CloudFileRecord>,
        localPathsByCloudId: Map<String, String> = emptyMap()
    ): List<HighlightGroup> {
        val media = files.filter {
            it.deletedAt == null &&
                (it.mimeType.startsWith("image/") || it.mimeType.startsWith("video/"))
        }.distinctBy { it.id }

        val groups = mutableListOf<HighlightGroup>()
        val dayFormat = SimpleDateFormat("EEEE, d MMMM yyyy", locale)
        val monthFormat = SimpleDateFormat("MMMM yyyy", locale)

        media.groupBy { dayKey(it.createdAt) }
            .filterValues { it.size >= 2 }
            .entries
            .sortedByDescending { it.key }
            .take(4)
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

        media.groupBy { monthKey(it.createdAt) }
            .filterValues { it.size >= 4 }
            .entries
            .sortedByDescending { it.key }
            .take(3)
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

        val locationGroups = media.mapNotNull { file ->
            val path = localPathsByCloudId[file.id] ?: return@mapNotNull null
            val localFile = File(path)
            if (!localFile.isFile || !file.mimeType.startsWith("image/")) return@mapNotNull null
            runCatching {
                val coordinates = ExifInterface(localFile.absolutePath).latLong ?: return@runCatching null
                if (coordinates.size < 2) return@runCatching null
                val latitude = coordinates[0]
                val longitude = coordinates[1]
                // Three decimal places group media from roughly the same small area
                // without exposing exact coordinates in the UI.
                val key = "${"%.3f".format(Locale.US, latitude)},${"%.3f".format(Locale.US, longitude)}"
                key to file
            }.getOrNull()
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

    private fun dayKey(epochSeconds: Long): String {
        val calendar = Calendar.getInstance().apply { timeInMillis = epochSeconds * 1000L }
        return "${calendar.get(Calendar.YEAR)}-${calendar.get(Calendar.DAY_OF_YEAR)}"
    }

    private fun monthKey(epochSeconds: Long): String {
        val calendar = Calendar.getInstance().apply { timeInMillis = epochSeconds * 1000L }
        return "${calendar.get(Calendar.YEAR)}-${calendar.get(Calendar.MONTH)}"
    }
}
