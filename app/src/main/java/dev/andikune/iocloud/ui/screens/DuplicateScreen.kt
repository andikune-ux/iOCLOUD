package dev.andikune.iocloud.ui.screens

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.andikune.iocloud.data.telegram.TelegramEngine
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DuplicateScreen() {
    val state by TelegramEngine.state.collectAsState()
    var query by remember { mutableStateOf("") }
    var channelName by remember { mutableStateOf("") }
    var destinationMenuExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(state.stage) {
        if (state.stage == TelegramEngine.AuthStage.READY) TelegramEngine.loadDuplicateChats()
    }

    val filteredSources = remember(state.duplicateSources, query) {
        val searchText = query.trim()
        if (searchText.isBlank()) emptyList()
        else state.duplicateSources.filter { it.title.contains(searchText, ignoreCase = true) }
    }
    val selectedDestination = state.duplicateDestinations.firstOrNull {
        it.chatId == state.duplicateDestinationId
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(start = 16.dp, top = 10.dp, end = 16.dp, bottom = 150.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Duplikat", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(
                    "Download foto dan video, lalu upload otomatis ke channel tujuan.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(onClick = { TelegramEngine.loadDuplicateChats() }, enabled = !state.duplicateBusy) {
                Icon(Icons.Outlined.Refresh, contentDescription = "Muat ulang")
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Channel tujuan", fontWeight = FontWeight.SemiBold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            selectedDestination?.title ?: "Pilih channel tujuan",
                            fontWeight = FontWeight.Medium,
                            maxLines = 1
                        )
                        Text(
                            selectedDestination?.let { "Channel Telegram" } ?: "Belum dipilih",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    BoxDestinationMenu(
                        expanded = destinationMenuExpanded,
                        onExpandedChange = { destinationMenuExpanded = it },
                        destinations = state.duplicateDestinations,
                        selectedId = state.duplicateDestinationId,
                        onSelect = { TelegramEngine.setDuplicateDestination(it); destinationMenuExpanded = false }
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = channelName,
                        onValueChange = { channelName = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        label = { Text("Nama channel baru") },
                        placeholder = { Text("Contoh: Koleksi Video") }
                    )
                    Button(
                        onClick = {
                            TelegramEngine.createDuplicateChannel(channelName)
                            channelName = ""
                        },
                        enabled = channelName.isNotBlank() && !state.duplicateBusy
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null)
                    }
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Analisis media sumber", fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("${state.duplicateAnalysisPhotoCount + state.duplicateAnalysisVideoCount}", fontSize = 23.sp, fontWeight = FontWeight.Bold)
                        Text("Total media", fontSize = 11.sp)
                    }
                    Column(Modifier.weight(1f)) {
                        Text("${state.duplicateAnalysisVideoCount}", fontSize = 23.sp, fontWeight = FontWeight.Bold)
                        Text("Video", fontSize = 11.sp)
                    }
                    Column(Modifier.weight(1f)) {
                        Text("${state.duplicateAnalysisPhotoCount}", fontSize = 23.sp, fontWeight = FontWeight.Bold)
                        Text("Foto", fontSize = 11.sp)
                    }
                }
                Text(if (state.duplicateAnalysisBusy) "Menganalisis sumber ${state.duplicateAnalysisScannedSources}/${state.duplicateSelectedSourceIds.size}…" else if (state.duplicateSelectedSourceIds.isEmpty()) "Pilih sumber untuk menghitung media." else "Analisis ${state.duplicateAnalysisScannedSources} sumber selesai.", fontSize = 11.sp)
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Pilih sumber", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text(
                "${state.duplicateSelectedSourceIds.size} dipilih",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp
            )
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            placeholder = { Text("Cari grup, channel, atau bot…") }
        )

        if (state.duplicateBusy && state.duplicateSources.isEmpty()) {
            Column(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                CircularProgressIndicator()
                Spacer(Modifier.height(8.dp))
                Text(state.duplicateMessage, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else if (query.isBlank()) {
            Column(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    Icons.Outlined.Search,
                    contentDescription = null,
                    modifier = Modifier.size(30.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "Ketik nama grup, channel, atau bot",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    "Rekomendasi akan muncul saat kamu mulai mengetik.",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(filteredSources, key = { it.chatId }) { source ->
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SourceAvatar(source.photoPath, source.title)
                        Column(modifier = Modifier.weight(1f).padding(start = 10.dp)) {
                            Text(source.title, fontWeight = FontWeight.Medium, maxLines = 1)
                            Text(source.kind, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Checkbox(
                            checked = source.chatId in state.duplicateSelectedSourceIds,
                            onCheckedChange = { TelegramEngine.setDuplicateSourceSelected(source.chatId, it) }
                        )
                    }
                }
                if (filteredSources.isEmpty()) {
                    item {
                        Text(
                            "Tidak ada grup, channel, atau bot yang cocok dengan pencarian.",
                            modifier = Modifier.fillMaxWidth().padding(18.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        if (state.duplicateStarted) {
            Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("PROGRES MASTER", fontWeight = FontWeight.Bold, fontSize = 11.sp, modifier = Modifier.weight(1f))
                        Text("${state.duplicateProgress}%", fontWeight = FontWeight.Bold)
                    }
                    LinearProgressIndicator(progress = state.duplicateProgress.coerceIn(0, 100) / 100f, modifier = Modifier.fillMaxWidth().height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${state.duplicateProcessedMedia}/${state.duplicateTotalMedia} media", fontSize = 11.sp, modifier = Modifier.weight(1f))
                        Text("✓ ${state.duplicateMovedMedia}   ↷ ${state.duplicateSkippedMedia}   ! ${state.duplicateFailedMedia}", fontSize = 11.sp)
                    }
                    androidx.compose.material3.HorizontalDivider()
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("DOWNLOAD", fontWeight = FontWeight.Bold, fontSize = 10.sp, modifier = Modifier.weight(1f))
                            Text("${state.duplicateDownloadCompleted}/${state.duplicateQueueTotal}", fontSize = 11.sp)
                            if (state.duplicateDownloadBusy) CircularProgressIndicator(Modifier.padding(start = 6.dp).size(13.dp), strokeWidth = 2.dp)
                        }
                        LinearProgressIndicator(
                            progress = if (state.duplicateQueueTotal > 0) (state.duplicateDownloadCompleted.toFloat() / state.duplicateQueueTotal).coerceIn(0f, 1f) else 0f,
                            modifier = Modifier.fillMaxWidth().height(5.dp)
                        )
                        Text(state.duplicateDownloadCurrent.ifBlank { "Antrean download" }, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("UPLOAD", fontWeight = FontWeight.Bold, fontSize = 10.sp, modifier = Modifier.weight(1f))
                            Text("${state.duplicateUploadCompleted}/${state.duplicateQueueTotal}", fontSize = 11.sp)
                            if (state.duplicateUploadBusy) CircularProgressIndicator(Modifier.padding(start = 6.dp).size(13.dp), strokeWidth = 2.dp)
                        }
                        LinearProgressIndicator(
                            progress = if (state.duplicateQueueTotal > 0) (state.duplicateUploadCompleted.toFloat() / state.duplicateQueueTotal).coerceIn(0f, 1f) else 0f,
                            modifier = Modifier.fillMaxWidth().height(5.dp)
                        )
                        Text(state.duplicateUploadCurrent.ifBlank { "Antrean upload" }, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                    if (state.duplicateBusy && state.duplicateCurrentMedia.isNotBlank()) {
                        androidx.compose.material3.HorizontalDivider()
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(state.duplicateCurrentMedia, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1)
                            Text("FILE", fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("◉ ${formatDuplicateSize(state.duplicateCurrentSizeBytes)}", fontSize = 11.sp, modifier = Modifier.weight(1f))
                            Text("⏱ ${formatDuplicateDuration(state.duplicateElapsedSeconds)}", fontSize = 11.sp)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (state.duplicateBusy) "Sisa ± ${formatDuplicateDuration(state.duplicateRemainingSeconds)}" else "Selesai", fontSize = 11.sp, modifier = Modifier.weight(1f))
                        if (state.duplicateEtaTimestamp > 0L && state.duplicateBusy) {
                            Text(SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(state.duplicateEtaTimestamp)), fontSize = 11.sp)
                        }
                    }
                }
            }
        }
        if (state.duplicateSkipDetails.isNotEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        "Alasan media dilewati",
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                    state.duplicateSkipDetails.forEach { detail ->
                        Text(detail, fontSize = 11.sp, color = MaterialTheme.colorScheme.onTertiaryContainer)
                    }
                }
            }
        }
        if (state.duplicateErrorDetails.isNotEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        "Detail kegagalan dari Telegram",
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                    state.duplicateErrorDetails.forEach { detail ->
                        Text(
                            detail,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }
        }
        Button(
            onClick = { TelegramEngine.startDuplicate() },
            modifier = Modifier.fillMaxWidth().height(56.dp),
            enabled = !state.duplicateBusy && !state.duplicateAnalysisBusy &&
                state.duplicateSelectedSourceIds.isNotEmpty() &&
                state.duplicateDestinationId != null
        ) {
            if (state.duplicateBusy) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.size(8.dp))
            } else {
                Icon(Icons.Outlined.ContentCopy, contentDescription = null)
                Spacer(Modifier.size(8.dp))
            }
            Text(if (state.duplicateBusy) "Download & upload…" else "Download lalu upload")
        }
        Text(
            state.duplicateMessage,
            modifier = Modifier.fillMaxWidth(),
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun BoxDestinationMenu(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    destinations: List<TelegramEngine.DuplicateChatItem>,
    selectedId: Long?,
    onSelect: (Long) -> Unit
) {
    androidx.compose.foundation.layout.Box {
        TextButton(onClick = { onExpandedChange(true) }, enabled = destinations.isNotEmpty()) {
            Text("Pilih")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { onExpandedChange(false) }) {
            destinations.forEach { destination ->
                DropdownMenuItem(
                    text = {
                        Text(
                            if (destination.chatId == selectedId) "✓ ${destination.title}" else destination.title,
                            maxLines = 1
                        )
                    },
                    onClick = { onSelect(destination.chatId) }
                )
            }
        }
    }
}

@Composable
private fun SourceAvatar(path: String?, title: String) {
    val bitmap = remember(path) {
        path?.let { runCatching { BitmapFactory.decodeFile(it)?.asImageBitmap() }.getOrNull() }
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = title,
            modifier = Modifier.size(42.dp).clip(CircleShape),
            contentScale = ContentScale.Crop
        )
    } else {
        androidx.compose.foundation.layout.Box(
            modifier = Modifier.size(42.dp).clip(CircleShape)
                .background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Text(title.trim().take(1).uppercase(), fontWeight = FontWeight.Bold)
        }
    }
}

private fun formatDuplicateSize(bytes: Long): String {
    if (bytes <= 0L) return "Ukuran tidak tersedia"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1024.0) String.format(Locale.getDefault(), "%.2f GB", mb / 1024.0)
    else String.format(Locale.getDefault(), "%.1f MB", mb)
}

@Composable
private fun formatDuplicateDuration(seconds: Long): String {
    val value = seconds.coerceAtLeast(0L)
    val hours = value / 3600
    val minutes = (value % 3600) / 60
    val remainingSeconds = value % 60
    return when {
        hours > 0 -> String.format(Locale.getDefault(), "%d jam %02d mnt %02d dtk", hours, minutes, remainingSeconds)
        minutes > 0 -> String.format(Locale.getDefault(), "%d mnt %02d dtk", minutes, remainingSeconds)
        else -> "${remainingSeconds} dtk"
    }
}
