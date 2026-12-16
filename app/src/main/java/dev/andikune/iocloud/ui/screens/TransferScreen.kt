package dev.andikune.iocloud.ui.screens

import dev.andikune.iocloud.ui.components.clayButton
import dev.andikune.iocloud.ui.components.clayBackdrop
import dev.andikune.iocloud.ui.components.claySurface
import dev.andikune.iocloud.ui.components.DeveloperSelectionContainer

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.PauseCircleOutline
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.VideoFile
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.InsertDriveFile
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.Image
import android.graphics.BitmapFactory
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import dev.andikune.iocloud.data.telegram.TelegramEngine

@Composable
fun TransferScreen(developerModeEnabled: Boolean) {
    val telegram by TelegramEngine.state.collectAsState()
    val retryUploadPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) TelegramEngine.uploadFile(uri)
    }
    val uploading = telegram.isUploadingFile
    val downloading = telegram.isDownloadingFile
    val activeCount = (if (uploading) 1 else 0) + (if (downloading) 1 else 0)
    var selectionMode by remember { mutableStateOf(false) }
    var selectedHistoryIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var pendingDeleteIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedDirection by remember { mutableStateOf("UPLOAD") }
    val visibleHistory = telegram.transferHistory.filter { it.direction == selectedDirection }
    val deletableHistory = visibleHistory.filter { it.status != "RUNNING" }
    BackHandler(enabled = selectionMode) {
        selectionMode = false
        selectedHistoryIds = emptySet()
    }

    // Keep text selection enabled so transfer status and file details can be copied.
    DeveloperSelectionContainer(enabled = developerModeEnabled) {
    Column(
        modifier = Modifier.fillMaxSize().clayBackdrop(androidx.compose.ui.graphics.Color(0xFFF5D77A)).verticalScroll(rememberScrollState()).padding(start = 20.dp, top = 20.dp, end = 20.dp, bottom = 124.dp),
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

        val activeUploads = telegram.transferHistory.filter { it.direction == "UPLOAD" && it.status == "RUNNING" }
        val activeUpload = activeUploads.firstOrNull()

        Card(
            modifier = Modifier.fillMaxWidth().claySurface(Color(0xFFF5D77A), RoundedCornerShape(30.dp)),
            shape = RoundedCornerShape(30.dp),
            colors = CardDefaults.cardColors(containerColor = Color.Transparent),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(modifier = Modifier.claySurface(Color(0xFFFFD6E7), CircleShape, 7.dp), shape = CircleShape, color = Color.Transparent, shadowElevation = 0.dp) {
                        Icon(Icons.Outlined.SwapVert, contentDescription = null, modifier = Modifier.padding(9.dp).size(22.dp), tint = MaterialTheme.colorScheme.primary)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Aktivitas transfer", style = MaterialTheme.typography.titleMedium)
                        Text(if (activeCount > 0) "$activeCount transfer sedang berjalan" else "Tidak ada transfer aktif",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                val latestUploadStatus = telegram.transferHistory.firstOrNull { it.direction == "UPLOAD" }?.status
                val latestDownloadStatus = telegram.transferHistory.firstOrNull { it.direction == "DOWNLOAD" }?.status
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    TransferTypeCard("Upload", latestUploadStatus,
                        Icons.Outlined.CloudUpload, uploading, selectedDirection == "UPLOAD", Color(0xFF9EC9F0), Color(0xFF245A85), Color(0xFF9EC9F0), Modifier.weight(1f)) { selectedDirection = "UPLOAD"; selectionMode = false; selectedHistoryIds = emptySet() }
                    TransferTypeCard("Download", latestDownloadStatus,
                        Icons.Outlined.CloudDownload, downloading, selectedDirection == "DOWNLOAD", Color(0xFFD85B91), Color(0xFF8A234D), Color(0xFFF18DBB), Modifier.weight(1f)) { selectedDirection = "DOWNLOAD"; selectionMode = false; selectedHistoryIds = emptySet() }
                }
                if (uploading) {
                    TransferActivity("Upload", telegram.uploadMessage.ifBlank { "Menyiapkan upload…" }, telegram.uploadProgress, uploading,
                        Color(0xFF9EC9F0), activeUpload?.speedBytesPerSecond ?: 0L, activeUpload?.etaSeconds,
                        activeUpload?.transferredBytes ?: 0L, activeUpload?.totalBytes ?: 0L, activeUploads.size)
                }
                if (downloading) {
                    TransferActivity(telegram.downloadFileName.ifBlank { "Download" }, telegram.downloadMessage.ifBlank { "Menyiapkan download…" },
                        telegram.downloadProgress, downloading, Color(0xFFD94343), telegram.downloadSpeedBytesPerSecond,
                        telegram.downloadEtaSeconds, telegram.downloadDownloadedBytes, telegram.downloadTotalBytes, if (downloading) 1 else 0)
                }
                if (uploading) TextButton(modifier = Modifier.clayButton(baseColor = Color(0xFFF5D77A)), onClick = { TelegramEngine.cancelUpload() }) { Text("Batalkan upload") }
                if (downloading) TextButton(modifier = Modifier.clayButton(baseColor = Color(0xFFB8A6FF)), onClick = { TelegramEngine.cancelDownload() }) { Text("Batalkan download") }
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
                    IconButton(modifier = Modifier.clayButton(baseColor = Color(0xFFB8A6FF)), onClick = { TelegramEngine.refreshTransferHistory() }) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Muat ulang riwayat")
                    }
                    IconButton(modifier = Modifier.clayButton(baseColor = Color(0xFF9EC9F0)), onClick = {
                        selectionMode = !selectionMode
                        selectedHistoryIds = emptySet()
                    }) {
                        Icon(if (selectionMode) Icons.Outlined.CheckBox else Icons.Outlined.Checklist,
                            contentDescription = if (selectionMode) "Batalkan seleksi" else "Pilih riwayat")
                    }
                    if (selectionMode) {
                        TextButton(modifier = Modifier.clayButton(baseColor = Color(0xFF9EC9F0)), onClick = {
                            selectedHistoryIds = if (deletableHistory.isNotEmpty() && selectedHistoryIds.size == deletableHistory.size) emptySet()
                            else deletableHistory.map { it.id }.toSet()
                        }) { Text("Pilih Semua") }
                        IconButton(modifier = Modifier.clayButton(baseColor = Color(0xFF7DD4A8)), enabled = selectedHistoryIds.isNotEmpty(), onClick = { pendingDeleteIds = selectedHistoryIds }) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "Hapus riwayat terpilih")
                        }
                    }
                }
            }
            if (visibleHistory.isEmpty()) {
                Text(if (selectedDirection == "UPLOAD") "Belum ada riwayat upload." else "Belum ada riwayat download.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                visibleHistory.forEach { item ->
                    Card(
                        modifier = Modifier.fillMaxWidth().claySurface(Color(0xFFFFD6E7), RoundedCornerShape(24.dp)),
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
                        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)) {
                        val linkedFile = item.cloudFileId?.let { id -> telegram.channelFiles.firstOrNull { it.id == id } }
                        LaunchedEffect(linkedFile?.id, linkedFile?.thumbnailFileId, telegram.channelConnected) {
                            linkedFile?.let { TelegramEngine.requestThumbnail(it.id) }
                        }
                        val historyThumbnailPath = linkedFile?.let { telegram.thumbnailPaths[it.id] }
                        val historyThumbnail = remember(historyThumbnailPath, item.localPath, item.fileName) {
                            val cached = historyThumbnailPath?.let { runCatching { BitmapFactory.decodeFile(it)?.asImageBitmap() }.getOrNull() }
                            cached ?: item.localPath?.takeIf { path ->
                                item.fileName.substringAfterLast('.', "").lowercase() in listOf("jpg", "jpeg", "png", "webp", "gif")
                            }?.let { path -> runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull() }
                        }
                        Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (historyThumbnail != null) {
                                    Image(bitmap = historyThumbnail, contentDescription = "Thumbnail " + item.fileName, modifier = Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop)
                                } else {
                                    Surface(modifier = Modifier.size(36.dp).claySurface(Color(0xFFF5D77A), RoundedCornerShape(10.dp), 5.dp), shape = RoundedCornerShape(10.dp), color = Color.Transparent, shadowElevation = 0.dp) {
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
                                    IconButton(modifier = Modifier.clayButton(baseColor = Color(0xFFFFB59E)).size(32.dp), enabled = item.status != "RUNNING", onClick = {
                                        selectedHistoryIds = if (item.id in selectedHistoryIds) selectedHistoryIds - item.id else selectedHistoryIds + item.id
                                    }) {
                                        Icon(if (item.id in selectedHistoryIds) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                                            contentDescription = "Pilih riwayat", modifier = Modifier.size(18.dp))
                                    }
                                }
                                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                                    Icon(
                                        imageVector = when (item.status) {
                                            "RUNNING" -> Icons.Outlined.Sync
                                            "COMPLETED" -> Icons.Outlined.CheckCircle
                                            "FAILED" -> Icons.Outlined.ErrorOutline
                                            "CANCELLED" -> Icons.Outlined.Cancel
                                            "PAUSED" -> Icons.Outlined.PauseCircleOutline
                                            else -> Icons.Outlined.HelpOutline
                                        },
                                        contentDescription = when (item.status) {
                                            "RUNNING" -> "Transfer berjalan"
                                            "COMPLETED" -> "Transfer selesai"
                                            "FAILED" -> "Transfer gagal"
                                            "CANCELLED" -> "Transfer dibatalkan"
                                            "PAUSED" -> "Transfer dijeda"
                                            else -> "Status tidak diketahui"
                                        },
                                        tint = when (item.status) {
                                            "COMPLETED" -> MaterialTheme.colorScheme.primary
                                            "FAILED" -> MaterialTheme.colorScheme.error
                                            "CANCELLED" -> Color(0xFFCC8742)
                                            "PAUSED" -> Color(0xFF8A6BC1)
                                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.size(21.dp)
                                    )
                                }
                                if (!selectionMode && item.status != "RUNNING") {
                                    IconButton(modifier = Modifier.clayButton(baseColor = Color(0xFFF5B8D0)).size(32.dp), onClick = { pendingDeleteIds = setOf(item.id) }) {
                                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "Hapus riwayat ini", modifier = Modifier.size(17.dp))
                                    }
                                }
                            }
                            if (item.status == "RUNNING") {
                                LinearProgressIndicator(progress = item.progress.coerceIn(0, 100) / 100f, modifier = Modifier.fillMaxWidth())
                            }
                            if (item.status != "COMPLETED" && (item.status == "RUNNING" || item.progress > 0)) {
                                Text(item.progress.toString() + "%", style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp))
                                val sizeText = if (item.totalBytes > 0L) formatTransferBytes(item.transferredBytes) + " / " + formatTransferBytes(item.totalBytes) else ""
                                val speedText = if (item.speedBytesPerSecond > 0L) formatTransferBytes(item.speedBytesPerSecond) + "/s" else ""
                                val etaText = item.etaSeconds?.let { " · sisa " + formatTransferEta(it) } ?: ""
                                Text(listOf(sizeText, speedText + etaText).filter { it.isNotBlank() }.joinToString(" • "), style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(item.fileName, style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.sp), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (item.status != "COMPLETED" && item.message.isNotBlank() && !item.message.contains(item.fileName, ignoreCase = true)) {
                                Text(item.message, style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.sp), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            if (item.status == "PAUSED" || item.status == "FAILED" || item.status == "CANCELLED") {
                                IconButton(
                                    modifier = Modifier.clayButton(
                                        baseColor = if (item.status == "PAUSED") Color(0xFFB8A6FF) else Color(0xFF7DD4A8)
                                    ).size(36.dp),
                                    onClick = {
                                        if (item.direction == "UPLOAD") {
                                            if (!TelegramEngine.retryUpload(item.id)) retryUploadPicker.launch(arrayOf("*/*"))
                                        } else TelegramEngine.retryDownload(item.id)
                                    }
                                ) {
                                    Icon(
                                        if (item.status == "PAUSED") Icons.Outlined.PlayArrow else Icons.Outlined.Replay,
                                        contentDescription = if (item.status == "PAUSED") "Lanjutkan transfer" else "Coba lagi transfer",
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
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
                TextButton(modifier = Modifier.clayButton(baseColor = Color(0xFFF5D77A)), onClick = {
                    TelegramEngine.removeTransferHistory(pendingDeleteIds)
                    selectedHistoryIds = selectedHistoryIds - pendingDeleteIds
                    pendingDeleteIds = emptySet()
                    if (selectedHistoryIds.isEmpty()) selectionMode = false
                }) { Text("Hapus") }
            },
            dismissButton = { TextButton(modifier = Modifier.clayButton(baseColor = Color(0xFFB8A6FF)), onClick = { pendingDeleteIds = emptySet() }) { Text("Batal") } }
        )
    }
    val transferNoticeTitle = telegram.transferNoticeTitle
    if (transferNoticeTitle != null) {
        AlertDialog(
            onDismissRequest = { TelegramEngine.dismissTransferNotice() },
            title = { Text(transferNoticeTitle) },
            text = { Text(telegram.transferNoticeMessage) },
            confirmButton = { TextButton(modifier = Modifier.clayButton(baseColor = Color(0xFF9EC9F0)), onClick = { TelegramEngine.dismissTransferNotice() }) { Text("Mengerti") } }
        )
    }
}

@Composable
private fun TransferTypeCard(
    title: String,
    status: String?,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    active: Boolean,
    selected: Boolean,
    accent: Color,
    textColor: Color,
    backgroundColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val transition = rememberInfiniteTransition(label = "$title-border")
    val rotation by transition.animateFloat(0f, 360f,
        infiniteRepeatable(tween(2200, easing = LinearEasing), RepeatMode.Restart),
        label = "$title-border-rotation")
    Card(modifier = modifier.clickable(onClick = onClick).claySurface(backgroundColor, RoundedCornerShape(26.dp)), shape = RoundedCornerShape(26.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent), elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)) {
        Box {
            Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(icon, null, Modifier.size(19.dp), tint = textColor)
                    Text(title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = if (selected) androidx.compose.ui.text.font.FontWeight.Bold else androidx.compose.ui.text.font.FontWeight.Medium), color = textColor)
                }
                Icon(
                    imageVector = when {
                        active -> Icons.Outlined.Sync
                        status == "COMPLETED" -> Icons.Outlined.CheckCircle
                        status == "FAILED" -> Icons.Outlined.ErrorOutline
                        status == "CANCELLED" -> Icons.Outlined.Cancel
                        status == "PAUSED" -> Icons.Outlined.PauseCircleOutline
                        else -> Icons.Outlined.HelpOutline
                    },
                    contentDescription = when {
                        active -> "Transfer berjalan"
                        status == "COMPLETED" -> "Transfer selesai"
                        status == "FAILED" -> "Transfer gagal"
                        status == "CANCELLED" -> "Transfer dibatalkan"
                        status == "PAUSED" -> "Transfer dijeda"
                        else -> "Tidak ada aktivitas transfer"
                    },
                    modifier = Modifier.size(17.dp),
                    tint = when (status) {
                        "COMPLETED" -> MaterialTheme.colorScheme.primary
                        "FAILED" -> MaterialTheme.colorScheme.error
                        "CANCELLED" -> Color(0xFFCC8742)
                        "PAUSED" -> Color(0xFF8A6BC1)
                        else -> textColor
                    }
                )
            }
            if (active) Canvas(Modifier.matchParentSize()) {
                val perimeter = 2f * (size.width + size.height)
                val segmentLength = (perimeter * 0.18f).coerceAtLeast(36.dp.toPx())
                val phase = (rotation / 360f) * perimeter
                drawRoundRect(
                    color = accent,
                    style = Stroke(
                        width = 2.5.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(
                            floatArrayOf(segmentLength, (perimeter - segmentLength).coerceAtLeast(1f)),
                            phase
                        )
                    ),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(15.dp.toPx())
                )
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
    accent: Color,
    speed: Long = 0L,
    etaSeconds: Long? = null,
    downloadedBytes: Long = 0L,
    totalBytes: Long = 0L,
    fileCount: Int = 0
) {
    Column(
        modifier = Modifier.fillMaxWidth().then(if (active) Modifier.height(66.dp) else Modifier),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (fileCount > 0) Text("$fileCount file", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("${progress.coerceIn(0, 100)}%", style = MaterialTheme.typography.labelMedium)
            }
        }
        val sizeLine = if (totalBytes > 0L) "${formatTransferBytes(downloadedBytes)} / ${formatTransferBytes(totalBytes)}" else if (downloadedBytes > 0L) formatTransferBytes(downloadedBytes) else "Ukuran menunggu data"
        val speedLine = if (speed > 0L) "${formatTransferBytes(speed)}/s" else "Menghitung kecepatan…"
        val etaLine = etaSeconds?.let { " · ETA ${formatTransferEta(it)}" } ?: ""
        Text("$sizeLine  ·  $speedLine$etaLine", style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceVariant)) {
            Box(Modifier.fillMaxWidth(progress.coerceIn(0, 100) / 100f).height(3.dp).background(accent, RoundedCornerShape(50)))
        }
        Text(message.ifBlank { "Transfer sedang berjalan…" }, style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
