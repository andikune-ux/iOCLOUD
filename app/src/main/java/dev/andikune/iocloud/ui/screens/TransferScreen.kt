package dev.andikune.iocloud.ui.screens
import dev.andikune.iocloud.ui.components.DeveloperSelectionContainer

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.Image
import android.graphics.BitmapFactory
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import dev.andikune.iocloud.data.telegram.TelegramEngine

@Composable
fun TransferScreen(developerModeEnabled: Boolean) {
    val telegram by TelegramEngine.state.collectAsState()
    val retryUploadPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) TelegramEngine.uploadFile(uri)
    }
    val uploading = telegram.isUploadingFile
    val downloading = telegram.isDownloadingFile
    val hasUploadStatus = telegram.uploadMessage.isNotBlank()
    val hasDownloadStatus = telegram.downloadMessage.isNotBlank()
    val activeCount = (if (uploading) 1 else 0) + (if (downloading) 1 else 0)
    var selectionMode by remember { mutableStateOf(false) }
    var selectedHistoryIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var pendingDeleteIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    val deletableHistory = telegram.transferHistory.filter { it.status != "RUNNING" }
    BackHandler(enabled = selectionMode) {
        selectionMode = false
        selectedHistoryIds = emptySet()
    }

    // Keep text selection enabled so transfer status and file details can be copied.
    DeveloperSelectionContainer(enabled = developerModeEnabled) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    )
    { 
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Transfer", style = MaterialTheme.typography.headlineMedium)
            Text(
                "Pantau proses upload dan download iOCLOUD",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            TransferTypeCard(
                title = "Upload",
                status = if (uploading) "Berjalan" else if (telegram.uploadProgress == 100) "Selesai" else "Tidak aktif",
                icon = Icons.Outlined.CloudUpload,
                progress = telegram.uploadProgress,
                active = uploading,
                modifier = Modifier.weight(1f)
            )
            TransferTypeCard(
                title = "Download",
                status = if (downloading) "Berjalan" else if (telegram.downloadProgress == 100) "Selesai" else "Tidak aktif",
                icon = Icons.Outlined.CloudDownload,
                progress = telegram.downloadProgress,
                active = downloading,
                modifier = Modifier.weight(1f)
            )
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceVariant) {
                        Icon(
                            Icons.Outlined.SwapVert,
                            contentDescription = null,
                            modifier = Modifier.padding(12.dp).size(25.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Aktivitas transfer", style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (activeCount > 0) "$activeCount transfer sedang berjalan" else "Tidak ada transfer aktif",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (uploading || hasUploadStatus) {
                    TransferActivity(
                        title = "Upload",
                        message = telegram.uploadMessage.ifBlank { "Menyiapkan upload…" },
                        progress = telegram.uploadProgress,
                        active = uploading
                    )
                }
                if (downloading || hasDownloadStatus) {
                    TransferActivity(
                        title = telegram.downloadFileName.ifBlank { "Download" },
                        message = telegram.downloadMessage.ifBlank { "Menyiapkan download…" },
                        progress = telegram.downloadProgress,
                        active = downloading,
                        speed = telegram.downloadSpeedBytesPerSecond,
                        etaSeconds = telegram.downloadEtaSeconds,
                        downloadedBytes = telegram.downloadDownloadedBytes,
                        totalBytes = telegram.downloadTotalBytes
                    )
                }
                if (!uploading && !downloading && !hasUploadStatus && !hasDownloadStatus) {
                    Text(
                        "Belum ada aktivitas. Pilih file di halaman File untuk memulai upload atau download.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (uploading) {
                    TextButton(onClick = { TelegramEngine.cancelUpload() }) { Text("Batalkan upload") }
                }
                if (downloading) {
                    TextButton(onClick = { TelegramEngine.cancelDownload() }) { Text("Batalkan download") }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Riwayat transfer", style = MaterialTheme.typography.titleSmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { TelegramEngine.refreshTransferHistory() }) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Muat ulang riwayat")
                    }
                    IconButton(onClick = {
                        selectionMode = !selectionMode
                        selectedHistoryIds = emptySet()
                    }) {
                        Icon(if (selectionMode) Icons.Outlined.CheckBox else Icons.Outlined.Checklist,
                            contentDescription = if (selectionMode) "Batalkan seleksi" else "Pilih riwayat")
                    }
                    if (selectionMode) {
                        TextButton(onClick = {
                            selectedHistoryIds = if (deletableHistory.isNotEmpty() && selectedHistoryIds.size == deletableHistory.size) emptySet()
                            else deletableHistory.map { it.id }.toSet()
                        }) { Text("Pilih Semua") }
                        IconButton(enabled = selectedHistoryIds.isNotEmpty(), onClick = { pendingDeleteIds = selectedHistoryIds }) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Hapus riwayat terpilih")
                        }
                    }
                }
            }
            if (telegram.transferHistory.isEmpty()) {
                Text("Belum ada riwayat transfer.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                telegram.transferHistory.forEach { item ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        val linkedFile = item.cloudFileId?.let { id -> telegram.channelFiles.firstOrNull { it.id == id } }
                        LaunchedEffect(linkedFile?.id, linkedFile?.thumbnailFileId) {
                            linkedFile?.takeIf { it.thumbnailFileId != null }?.let { TelegramEngine.requestThumbnail(it.id) }
                        }
                        val historyThumbnailPath = linkedFile?.let { telegram.thumbnailPaths[it.id] }
                        val historyThumbnail = remember(historyThumbnailPath) {
                            historyThumbnailPath?.let { runCatching { BitmapFactory.decodeFile(it)?.asImageBitmap() }.getOrNull() }
                        }
                        Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (historyThumbnail != null) {
                                    Image(bitmap = historyThumbnail, contentDescription = "Thumbnail " + item.fileName, modifier = Modifier.size(36.dp), contentScale = ContentScale.Crop)
                                } else {
                                    Surface(modifier = Modifier.size(36.dp), shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                                        Icon(
                                            when {
                                                item.fileName.endsWith(".apk", true) -> Icons.Outlined.Android
                                                item.fileName.substringAfterLast('.', "").lowercase() in listOf("jpg", "jpeg", "png", "webp", "gif") -> Icons.Outlined.Image
                                                item.fileName.substringAfterLast('.', "").lowercase() in listOf("mp4", "mkv", "webm", "mov") -> Icons.Outlined.VideoFile
                                                item.fileName.substringAfterLast('.', "").lowercase() in listOf("mp3", "m4a", "ogg", "wav", "flac") -> Icons.Outlined.AudioFile
                                                else -> Icons.Outlined.InsertDriveFile
                                            },
                                            contentDescription = null, modifier = Modifier.padding(8.dp), tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                                if (selectionMode) {
                                    IconButton(modifier = Modifier.size(32.dp), enabled = item.status != "RUNNING", onClick = {
                                        selectedHistoryIds = if (item.id in selectedHistoryIds) selectedHistoryIds - item.id else selectedHistoryIds + item.id
                                    }) {
                                        Icon(if (item.id in selectedHistoryIds) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                                            contentDescription = "Pilih riwayat", modifier = Modifier.size(18.dp))
                                    }
                                }
                                Text(
                                    (if (item.direction == "UPLOAD") "Upload" else "Download") + " · " + item.fileName,
                                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 12.sp),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    when (item.status) {
                                        "RUNNING" -> "Berjalan"
                                        "COMPLETED" -> "Selesai"
                                        "CANCELLED" -> "Dibatalkan"
                                        "PAUSED" -> "Dijeda"
                                        else -> "Gagal"
                                    },
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = if (item.status == "FAILED") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (!selectionMode && item.status != "RUNNING") {
                                    IconButton(modifier = Modifier.size(32.dp), onClick = { pendingDeleteIds = setOf(item.id) }) {
                                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Hapus riwayat ini", modifier = Modifier.size(17.dp))
                                    }
                                }
                            }
                            if (item.status == "RUNNING") {
                                LinearProgressIndicator(progress = item.progress.coerceIn(0, 100) / 100f, modifier = Modifier.fillMaxWidth())
                            }
                            if (item.status == "COMPLETED") {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(Icons.Outlined.CheckCircle, contentDescription = "Selesai", tint = MaterialTheme.colorScheme.primary)
                                    Text("100% · Selesai", style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = MaterialTheme.colorScheme.primary)
                                }
                            } else if (item.status == "RUNNING" || item.progress > 0) {
                                Text(item.progress.toString() + "%", style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp))
                                val sizeText = if (item.totalBytes > 0L) formatTransferBytes(item.transferredBytes) + " / " + formatTransferBytes(item.totalBytes) else ""
                                val speedText = if (item.speedBytesPerSecond > 0L) formatTransferBytes(item.speedBytesPerSecond) + "/s" else ""
                                val etaText = item.etaSeconds?.let { " · sisa " + formatTransferEta(it) } ?: ""
                                Text(listOf(sizeText, speedText + etaText).filter { it.isNotBlank() }.joinToString(" • "), style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(item.message, style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.sp), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (item.status == "RUNNING" && item.direction == "UPLOAD") {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    TextButton(onClick = { TelegramEngine.pauseUpload(item.id) }) { Text("Jeda", fontSize = 11.sp) }
                                    TextButton(onClick = { TelegramEngine.cancelUpload(item.id) }) { Text("Batalkan", fontSize = 11.sp) }
                                }
                            }
                            if (item.status == "FAILED" || item.status == "CANCELLED" || item.status == "PAUSED") {
                                TextButton(onClick = {
                                    if (item.direction == "UPLOAD") {
                                        if (!TelegramEngine.retryUpload(item.id)) retryUploadPicker.launch(arrayOf("*/*"))
                                    } else TelegramEngine.retryDownload(item.id)
                                }) { Text(if (item.status == "PAUSED") "Lanjutkan" else "Coba lagi", fontSize = 11.sp) }
                            }
                        }
                    }
                }
            }
        }
    }
    }
    if (pendingDeleteIds.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { pendingDeleteIds = emptySet() },
            title = { Text("Hapus riwayat transfer?") },
            text = { Text(if (pendingDeleteIds.size == 1) "Catatan riwayat ini akan dihapus. File asli dan file di Telegram tetap aman."
                else "${pendingDeleteIds.size} catatan riwayat akan dihapus. File asli dan file di Telegram tetap aman.") },
            confirmButton = {
                TextButton(onClick = {
                    TelegramEngine.removeTransferHistory(pendingDeleteIds)
                    selectedHistoryIds = selectedHistoryIds - pendingDeleteIds
                    pendingDeleteIds = emptySet()
                    if (selectedHistoryIds.isEmpty()) selectionMode = false
                }) { Text("Hapus") }
            },
            dismissButton = { TextButton(onClick = { pendingDeleteIds = emptySet() }) { Text("Batal") } }
        )
    }
    val transferNoticeTitle = telegram.transferNoticeTitle
    if (transferNoticeTitle != null) {
        AlertDialog(
            onDismissRequest = { TelegramEngine.dismissTransferNotice() },
            title = { Text(transferNoticeTitle) },
            text = { Text(telegram.transferNoticeMessage) },
            confirmButton = { TextButton(onClick = { TelegramEngine.dismissTransferNotice() }) { Text("Mengerti") } }
        )
    }
}

@Composable
private fun TransferTypeCard(
    title: String,
    status: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    progress: Int,
    active: Boolean,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(15.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(23.dp), tint = MaterialTheme.colorScheme.primary)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(title, style = MaterialTheme.typography.titleSmall)
                    Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (active) {
                LinearProgressIndicator(
                    progress = (progress.coerceIn(0, 100) / 100f),
                    modifier = Modifier.fillMaxWidth()
                )
                Text("$progress%", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun TransferActivity(
    title: String,
    message: String,
    progress: Int,
    active: Boolean,
    speed: Long = 0L,
    etaSeconds: Long? = null,
    downloadedBytes: Long = 0L,
    totalBytes: Long = 0L
) {
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (!active && progress == 100) {
                Icon(Icons.Outlined.CheckCircle, contentDescription = "Selesai", tint = MaterialTheme.colorScheme.primary)
            } else {
                Text(if (active) "$progress%" else "Status", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (active) {
            LinearProgressIndicator(
                progress = (progress.coerceIn(0, 100) / 100f),
                modifier = Modifier.fillMaxWidth()
            )
        }
        Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (active || progress == 100) {
            val sizeLine = if (totalBytes > 0L) "${formatTransferBytes(downloadedBytes)} / ${formatTransferBytes(totalBytes)}" else ""
            val speedLine = if (speed > 0L) "${formatTransferBytes(speed)}/s" else "Menghitung kecepatan…"
            val etaLine = etaSeconds?.let { " · Sisa ${formatTransferEta(it)}" } ?: ""
            Text(
                listOf(sizeLine, speedLine + etaLine).filter { it.isNotBlank() }.joinToString("  •  "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun formatTransferBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val units = listOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var index = -1
    while (value >= 1024.0 && index < units.lastIndex) { value /= 1024.0; index++ }
    return String.format(java.util.Locale.US, "%.1f %s", value, units[index])
}

private fun formatTransferEta(seconds: Long): String {
    val safe = seconds.coerceAtLeast(0L)
    val hours = safe / 3600L
    val minutes = (safe % 3600L) / 60L
    val secs = safe % 60L
    return when {
        hours > 0L -> "${hours}j ${minutes}m"
        minutes > 0L -> "${minutes}m ${secs}d"
        else -> "${secs}d"
    }
}
