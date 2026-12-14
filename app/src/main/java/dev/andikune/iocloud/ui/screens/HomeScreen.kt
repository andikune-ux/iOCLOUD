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
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(
                    shape = RoundedCornerShape(17.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Icon(
                        Icons.Outlined.Cloud,
                        contentDescription = null,
                        modifier = Modifier.padding(12.dp).size(30.dp),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("iOCLOUD", style = MaterialTheme.typography.headlineSmall)
                    Text("Ruang penyimpanan pribadi", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceVariant) {
                Icon(Icons.Outlined.Security, contentDescription = "Keamanan", modifier = Modifier.padding(11.dp).size(20.dp), tint = MaterialTheme.colorScheme.primary)
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f)) {
                        Icon(
                            if (isCloudConnected) Icons.Outlined.Cloud else Icons.Outlined.CloudOff,
                            contentDescription = null,
                            modifier = Modifier.padding(8.dp).size(18.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    Text(
                        when {
                            isCloudConnected -> "CHANNEL iOCLOUD TERHUBUNG"
                            isTelegramAuthenticated -> "AKUN TERHUBUNG · CHANNEL BELUM ADA"
                            telegramState.stage == TelegramEngine.AuthStage.INITIALIZING -> "MENGHUBUNGKAN CLOUD…"
                            else -> "CLOUD BELUM TERHUBUNG"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Text(
                    "Semua file, satu tempat.",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Text(
                    when {
                        isCloudConnected -> "Channel Telegram iOCLOUD berhasil diverifikasi. Penyimpanan hanya menggunakan channel ini."
                        isTelegramAuthenticated -> telegramState.channelMessage
                        else -> "Hubungkan Telegram untuk membuat channel penyimpanan khusus iOCLOUD."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f)
                )
                when {
                    isCloudConnected -> Button(
                        onClick = onOpenFiles,
                        shape = RoundedCornerShape(14.dp)
                    ) { Text("Jelajahi ruang file") }
                    isTelegramAuthenticated && telegramState.isCreatingChannel -> {
                        androidx.compose.material3.CircularProgressIndicator(
                            modifier = Modifier.size(24.dp), strokeWidth = 2.dp
                        )
                        Text(telegramState.channelMessage, style = MaterialTheme.typography.bodySmall)
                    }
                    isTelegramAuthenticated -> Button(
                        onClick = { TelegramEngine.createIocloudChannel() },
                        enabled = !telegramState.isBusy,
                        shape = RoundedCornerShape(14.dp)
                    ) { Text("BUAT iOCLOUD") }
                    else -> Button(
                        onClick = onOpenSettings,
                        shape = RoundedCornerShape(14.dp)
                    ) { Text("Periksa koneksi Telegram") }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Status Telegram", style = MaterialTheme.typography.titleLarge)
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Surface(shape = RoundedCornerShape(15.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                        Icon(
                            if (isTelegramAuthenticated) Icons.Outlined.Cloud else Icons.Outlined.CloudOff,
                            contentDescription = null,
                            modifier = Modifier.padding(12.dp).size(24.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        when (telegramState.stage) {
                            TelegramEngine.AuthStage.READY -> {
                                Text("Telegram terhubung", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    telegramState.accountName.ifBlank { "Akun Telegram aktif" },
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                Text(
                                    telegramState.channelMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            TelegramEngine.AuthStage.INITIALIZING -> {
                                Text("Menghubungkan Telegram…", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    telegramState.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            TelegramEngine.AuthStage.WAITING_PHONE,
                            TelegramEngine.AuthStage.WAITING_CODE,
                            TelegramEngine.AuthStage.WAITING_PASSWORD -> {
                                Text("Verifikasi Telegram diperlukan", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Selesaikan langkah login di Pengaturan.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            TelegramEngine.AuthStage.ERROR -> {
                                Text("Koneksi Telegram bermasalah", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    telegramState.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                            TelegramEngine.AuthStage.NOT_CONFIGURED -> {
                                Text("Telegram belum dikonfigurasi", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Hubungkan akun Telegram melalui Pengaturan.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
                if (!isTelegramAuthenticated || !isCloudConnected) {
                    androidx.compose.material3.TextButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.padding(start = 12.dp, bottom = 8.dp)
                    ) { Text("Buka pengaturan Telegram") }
                }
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
