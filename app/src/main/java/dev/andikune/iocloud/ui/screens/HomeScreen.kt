import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material3.IconButton
import androidx.compose.foundation.layout.width
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.clip
package dev.andikune.iocloud.ui.screens

import dev.andikune.iocloud.ui.components.DeveloperSelectionContainer
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.andikune.iocloud.data.telegram.TelegramEngine
import dev.andikune.iocloud.data.storage.CloudFileRecord
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(developerModeEnabled: Boolean, onOpenFiles: () -> Unit, onOpenCategory: (String) -> Unit, onOpenSettings: () -> Unit) {
    val telegramState by TelegramEngine.state.collectAsState()
    val isTelegramAuthenticated = telegramState.stage == TelegramEngine.AuthStage.READY
    val isCloudConnected = telegramState.channelConnected
    val activeFiles = remember(telegramState.channelFiles) { telegramState.channelFiles.filter { it.deletedAt == null } }
    fun categoryFiles(category: String): List<CloudFileRecord> = activeFiles.filter { file ->
        val mime = file.mimeType.lowercase()
        when (category) {
            "Foto" -> mime.startsWith("image/")
            "Video" -> mime.startsWith("video/")
            "Audio" -> mime.startsWith("audio/")
            "Dokumen" -> isHomeDocumentMime(mime)
            "Lainnya" -> !mime.startsWith("image/") && !mime.startsWith("video/") && !mime.startsWith("audio/") && !isHomeDocumentMime(mime)
            else -> true
        }
    }.sortedByDescending { it.createdAt }
    DeveloperSelectionContainer(enabled = developerModeEnabled) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp)
    )
        { 
        LaunchedEffect(
            telegramState.stage,
            telegramState.channelConnected,
            telegramState.initialFileSyncComplete
        ) {
            if (telegramState.stage == TelegramEngine.AuthStage.READY &&
                telegramState.channelConnected &&
                telegramState.initialFileSyncComplete
            ) {
                while (true) {
                    delay(60_000)
                    TelegramEngine.refreshChannelFiles(limit = 100, reconciliationOnly = true)
                }
            }
        }

        var showTelegramLoginDialog by remember { mutableStateOf(false) }
        if (showTelegramLoginDialog) {
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { showTelegramLoginDialog = false },
                title = { Text("Hubungkan Telegram") },
                text = {
                    Text("Masuk ke akun Telegram melalui Pengaturan untuk menghubungkan akun dan menyinkronkan seluruh file channel iOCLOUD.")
                },
                confirmButton = {
                    androidx.compose.material3.TextButton(
                        onClick = {
                            showTelegramLoginDialog = false
                            onOpenSettings()
                        }
                    ) { Text("Buka Pengaturan") }
                },
                dismissButton = {
                    androidx.compose.material3.TextButton(onClick = { showTelegramLoginDialog = false }) {
                        Text("Nanti")
                    }
                }
            )
        }

        val syncStatus = when {
            telegramState.stage != TelegramEngine.AuthStage.READY -> "Terputus"
            !telegramState.networkConnected -> "Menghubungkan ulang…"
            !telegramState.channelConnected -> "Terputus"
            telegramState.isSyncingFiles -> "Sinkronisasi…"
            !telegramState.initialFileSyncComplete -> "Sinkronisasi…"
            else -> "Terhubung"
        }
        val syncStatusColor = when {
            syncStatus == "Terhubung" -> androidx.compose.ui.graphics.Color(0xFF2EAD65)
            syncStatus == "Terputus" -> androidx.compose.ui.graphics.Color(0xFFE04444)
            else -> androidx.compose.ui.graphics.Color(0xFFE0A32E)
        }
        val profileBitmap = remember(telegramState.profilePhotoPath) {
            telegramState.profilePhotoPath?.let { path ->
                runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull()
            }
        }
        val syncTransition = androidx.compose.animation.core.rememberInfiniteTransition(label = "homeSync")
        val syncRotation by syncTransition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                animation = androidx.compose.animation.core.tween(900, easing = androidx.compose.animation.core.LinearEasing)
            ),
            label = "homeSyncRotation"
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f).clickable {
                    if (telegramState.stage != TelegramEngine.AuthStage.READY) showTelegramLoginDialog = true
                },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceVariant) {
                    if (profileBitmap != null) {
                        Image(
                            bitmap = profileBitmap,
                            contentDescription = "Foto profil Telegram",
                            modifier = Modifier.size(42.dp).clip(CircleShape),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Icon(
                            androidx.compose.material.icons.outlined.AccountCircle,
                            contentDescription = "Akun Telegram",
                            modifier = Modifier.padding(7.dp).size(28.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        telegramState.accountName.ifBlank {
                            if (telegramState.stage == TelegramEngine.AuthStage.READY) "Akun Telegram" else "Belum login"
                        },
                        fontSize = 14.sp,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Box(Modifier.size(7.dp).background(syncStatusColor, CircleShape))
                        Text(syncStatus, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            IconButton(
                onClick = {
                    if (telegramState.stage != TelegramEngine.AuthStage.READY) showTelegramLoginDialog = true
                    else if (telegramState.channelConnected && !telegramState.isSyncingFiles) {
                        TelegramEngine.refreshChannelFiles(limit = if (telegramState.initialFileSyncComplete) 100 else Int.MAX_VALUE)
                    }
                },
                enabled = !telegramState.isSyncingFiles
            ) {
                Icon(
                    androidx.compose.material.icons.Icons.Outlined.Refresh,
                    contentDescription = "Sinkronisasi Telegram",
                    modifier = Modifier.rotate(if (telegramState.isSyncingFiles) syncRotation else 0f),
                    tint = if (telegramState.isSyncingFiles) syncStatusColor else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Kategori file", style = MaterialTheme.typography.titleLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                CategoryCard("Video", Icons.Outlined.Movie, categoryFiles("Video"), telegramState.thumbnailPaths, onRequestThumbnail = TelegramEngine::requestThumbnail, modifier = Modifier.weight(1f)) { onOpenCategory("Video") }
                CategoryCard("Foto", Icons.Outlined.Image, categoryFiles("Foto"), telegramState.thumbnailPaths, onRequestThumbnail = TelegramEngine::requestThumbnail, modifier = Modifier.weight(1f)) { onOpenCategory("Foto") }
                CategoryCard("Dokumen", Icons.AutoMirrored.Outlined.InsertDriveFile, categoryFiles("Dokumen"), telegramState.thumbnailPaths, onRequestThumbnail = TelegramEngine::requestThumbnail, modifier = Modifier.weight(1f)) { onOpenCategory("Dokumen") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                CategoryCard("Audio", Icons.Outlined.AudioFile, categoryFiles("Audio"), telegramState.thumbnailPaths, onRequestThumbnail = TelegramEngine::requestThumbnail, modifier = Modifier.weight(1f)) { onOpenCategory("Audio") }
                CategoryCard("Lainnya", Icons.Outlined.AttachFile, categoryFiles("Lainnya"), telegramState.thumbnailPaths, onRequestThumbnail = TelegramEngine::requestThumbnail, modifier = Modifier.weight(1f)) { onOpenCategory("Lainnya") }
                androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("File terbaru", style = MaterialTheme.typography.titleLarge)
                OutlinedButton(onClick = onOpenFiles, shape = RoundedCornerShape(12.dp)) { Text("Lihat semua") }
            }
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceVariant) {
                        Icon(Icons.Outlined.Folder, contentDescription = null, modifier = Modifier.padding(13.dp).size(26.dp), tint = MaterialTheme.colorScheme.primary)
                    }
                    Text("Belum ada file", style = MaterialTheme.typography.titleMedium)
                    Text("File yang diunggah akan tampil di sini.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    }
}

@Composable
private fun CategoryCard(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    files: List<CloudFileRecord>,
    thumbnailPaths: Map<String, String>,
    onRequestThumbnail: (String) -> Unit,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var thumbnailIndex by remember(label) { mutableIntStateOf(0) }
    LaunchedEffect(label, files.map { it.id }) {
        thumbnailIndex = 0
        while (files.isNotEmpty()) {
            delay(10_000)
            thumbnailIndex = (thumbnailIndex + 1) % files.size
        }
    }
    val selectedFile = files.getOrNull(thumbnailIndex)
    LaunchedEffect(selectedFile?.id, selectedFile?.thumbnailFileId) {
        selectedFile?.takeIf { it.thumbnailFileId != null }?.let { onRequestThumbnail(it.id) }
    }
    val thumbnailPath = selectedFile?.let { thumbnailPaths[it.id] }
    val bitmap = remember(thumbnailPath) {
        thumbnailPath?.let { runCatching { BitmapFactory.decodeFile(it)?.asImageBitmap() }.getOrNull() }
    }
    Card(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(9.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = selectedFile?.fileName,
                    modifier = Modifier.fillMaxWidth().height(68.dp),
                    contentScale = ContentScale.Crop
                )
            } else {
                Surface(
                    modifier = Modifier.fillMaxWidth().height(68.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            icon,
                            contentDescription = null,
                            modifier = Modifier.size(26.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
            Text(files.size.toString(), style = MaterialTheme.typography.titleMedium)
            Text(label, style = MaterialTheme.typography.labelMedium)
        }
    }
}

private fun isHomeDocumentMime(mime: String): Boolean =
    mime == "application/pdf" || mime.startsWith("text/") ||
        mime.contains("msword") || mime.contains("wordprocessingml") ||
        mime.contains("spreadsheet") || mime.contains("excel") ||
        mime.contains("presentation") || mime.contains("powerpoint") ||
        mime.contains("rtf") || mime.contains("opendocument")
