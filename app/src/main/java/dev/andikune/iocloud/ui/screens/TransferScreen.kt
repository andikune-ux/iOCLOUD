package dev.andikune.iocloud.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.andikune.iocloud.data.telegram.TelegramEngine

@Composable
fun TransferScreen() {
    val telegram by TelegramEngine.state.collectAsState()
    val uploading = telegram.isUploadingFile
    val downloading = telegram.isDownloadingFile
    val hasUploadStatus = telegram.uploadMessage.isNotBlank()
    val hasDownloadStatus = telegram.downloadMessage.isNotBlank()
    val activeCount = (if (uploading) 1 else 0) + (if (downloading) 1 else 0)

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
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
                        title = "Download",
                        message = telegram.downloadMessage.ifBlank { "Menyiapkan download…" },
                        progress = telegram.downloadProgress,
                        active = downloading
                    )
                }
                if (!uploading && !downloading && !hasUploadStatus && !hasDownloadStatus) {
                    Text(
                        "Belum ada aktivitas. Pilih file di halaman File untuk memulai upload atau download.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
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
            if (active || progress > 0) {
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
    active: Boolean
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
        if (active || progress == 100) {
            LinearProgressIndicator(
                progress = (progress.coerceIn(0, 100) / 100f),
                modifier = Modifier.fillMaxWidth()
            )
        }
        Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
