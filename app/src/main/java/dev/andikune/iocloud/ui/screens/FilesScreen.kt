package dev.andikune.iocloud.ui.screens

import dev.andikune.iocloud.ui.components.clayButton
import dev.andikune.iocloud.ui.components.clayBackdrop
import dev.andikune.iocloud.ui.components.claySurface
import dev.andikune.iocloud.ui.components.clayPress
import dev.andikune.iocloud.ui.components.DeveloperSelectionContainer
import dev.andikune.iocloud.ui.components.DeveloperSelectableText

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.util.Size
import android.media.MediaPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.material3.FloatingActionButton
import androidx.compose.ui.window.Dialog
import androidx.compose.runtime.*
import androidx.compose.foundation.clickable
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.andikune.iocloud.data.storage.CloudFileRecord
import dev.andikune.iocloud.data.storage.VirtualFolder
import dev.andikune.iocloud.data.telegram.TelegramEngine
import dev.andikune.iocloud.data.telegram.TelegramTdlibDataSource
import dev.andikune.iocloud.data.telegram.TelegramVideoCache

@UnstableApi
@Composable
fun FilesScreen(developerModeEnabled: Boolean, initialCategory: String = "Semua") {
    var query by remember { mutableStateOf("") }
    var searchPanelOpen by remember { mutableStateOf(false) }
    var showTrash by remember { mutableStateOf(false) }
    var showFileActions by remember { mutableStateOf(false) }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedFileIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    val scope = rememberCoroutineScope()
    var selectedCategory by remember(initialCategory) { mutableStateOf(initialCategory) }
    var selectedFolderId by remember { mutableStateOf<String?>(null) }
    var folderDialog by remember { mutableStateOf(false) }
    var editingFolder by remember { mutableStateOf<VirtualFolder?>(null) }
    var folderName by remember { mutableStateOf("") }
    var pendingDelete by remember { mutableStateOf<CloudFileRecord?>(null) }
    var pendingRename by remember { mutableStateOf<CloudFileRecord?>(null) }
    var renameFileName by remember { mutableStateOf("") }
    var pendingUploadFolderId by remember { mutableStateOf<String?>(null) }
    val telegram by TelegramEngine.state.collectAsState()
    val uploadPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) TelegramEngine.uploadFiles(uris, pendingUploadFolderId)
        pendingUploadFolderId = null
    }
    BackHandler(enabled = searchPanelOpen || selectionMode || showTrash) {
        when {
            searchPanelOpen -> searchPanelOpen = false
            selectionMode -> {
                selectionMode = false
                selectedFileIds = emptySet()
            }
            showTrash -> {
                showTrash = false
                selectedFolderId = null
                showFileActions = false
            }
        }
    }
    val visibleFiles = remember(telegram.channelFiles, query, showTrash, selectedFolderId, selectedCategory) {
        telegram.channelFiles.filter { file ->
            val correctArea = if (showTrash) file.deletedAt != null else file.deletedAt == null
            val correctFolder = showTrash || selectedFolderId == null || file.folderId == selectedFolderId
            val mime = file.mimeType.lowercase()
            val correctCategory = when (selectedCategory) {
                "Foto" -> mime.startsWith("image/")
                "Video" -> mime.startsWith("video/")
                "Audio" -> mime.startsWith("audio/")
                "Dokumen" -> isDocumentMime(mime)
                "Lainnya" -> !mime.startsWith("image/") && !mime.startsWith("video/") && !mime.startsWith("audio/") && !isDocumentMime(mime)
                else -> true
            }
            correctArea && correctFolder && correctCategory && file.fileName.contains(query, ignoreCase = true)
        }
    }

    DeveloperSelectionContainer(enabled = developerModeEnabled) {
    Box(Modifier.fillMaxSize().clayBackdrop(androidx.compose.ui.graphics.Color(0xFF9EC9F0))) {
    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp))
    { 
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("File saya", style = MaterialTheme.typography.headlineMedium, maxLines = 1)
                Text("Penyimpanan channel iOCLOUD", color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(0.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = { searchPanelOpen = !searchPanelOpen },
                    modifier = Modifier.clayButton(
                        baseColor = if (searchPanelOpen) Color(0xFFE3D8FF) else Color(0xFFB8A6FF),
                        shape = CircleShape,
                        elevation = if (searchPanelOpen) 10.dp else 6.dp
                    ).size(36.dp)
                ) {
                    Icon(
                        Icons.Outlined.Search,
                        contentDescription = if (searchPanelOpen) "Tutup pencarian" else "Buka pencarian",
                        tint = Color(0xFF493B70),
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(
                    onClick = {
                        searchPanelOpen = false
                        showTrash = !showTrash
                        selectedFolderId = null
                        showFileActions = false
                        selectionMode = false
                        selectedFileIds = emptySet()
                    },
                    modifier = Modifier.clayButton(baseColor = Color(0xFF7DD4A8)).size(36.dp)
                ) {
                    Icon(
                        if (showTrash) Icons.Outlined.ArrowBack else Icons.Outlined.Delete,
                        contentDescription = if (showTrash) "Kembali ke file" else "Sampah",
                        tint = if (showTrash) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(
                    onClick = {
                        if (!selectionMode) {
                            selectionMode = true
                            selectedFileIds = emptySet()
                        } else {
                            selectedFileIds = visibleFiles.map { it.id }.toSet()
                        }
                    },
                    enabled = !showTrash && visibleFiles.isNotEmpty(),
                    modifier = Modifier.clayButton(baseColor = Color(0xFFFFB59E)).size(36.dp)
                ) {
                    Icon(Icons.Outlined.SelectAll, contentDescription = if (selectionMode) "Pilih semua file" else "Pilih banyak file", modifier = Modifier.size(20.dp))
                }
                if (selectionMode && selectedFileIds.isNotEmpty()) {
                    IconButton(
                        onClick = {
                            val ids = selectedFileIds.toList()
                            ids.forEach(TelegramEngine::moveFileToTrash)
                            selectedFileIds = emptySet()
                            selectionMode = false
                        },
                        modifier = Modifier.clayButton(baseColor = Color(0xFFF5B8D0)).size(36.dp)
                    ) {
                        Icon(Icons.Outlined.Delete, contentDescription = "Pindahkan file terpilih ke sampah", modifier = Modifier.size(20.dp))
                    }
                    IconButton(
                        onClick = {
                            val ids = selectedFileIds.toList()
                            selectionMode = false
                            selectedFileIds = emptySet()
                            scope.launch {
                                ids.forEach { id ->
                                    while (TelegramEngine.state.value.isDownloadingFile) delay(250)
                                    TelegramEngine.downloadFile(id)
                                    while (TelegramEngine.state.value.isDownloadingFile) delay(300)
                                }
                            }
                        },
                        enabled = telegram.channelConnected && !telegram.isDownloadingFile,
                        modifier = Modifier.clayButton(baseColor = Color(0xFFF5D77A)).size(36.dp)
                    ) {
                        Icon(Icons.Outlined.Download, contentDescription = "Unduh file terpilih", modifier = Modifier.size(20.dp))
                    }
                }
                IconButton(
                    onClick = { TelegramEngine.refreshChannelFiles() },
                    enabled = telegram.channelConnected && !telegram.isSyncingFiles,
                    modifier = Modifier.clayButton(baseColor = Color(0xFFB8A6FF)).size(36.dp)
                ) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "Sinkronkan terbaru", modifier = Modifier.size(20.dp))
                }
            }
        }
        if (!telegram.networkConnected && telegram.stage == TelegramEngine.AuthStage.READY) {
            Text(telegram.networkMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        if (!showTrash) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val categoryStyles = mapOf(
                    "Semua" to (Color(0xFFB8A6FF) to Color(0xFF8068D8)),
                    "Foto" to (Color(0xFFF5B8D0) to Color(0xFFD978A2)),
                    "Video" to (Color(0xFF9EC9F0) to Color(0xFF5F96C8)),
                    "Audio" to (Color(0xFFFFB59E) to Color(0xFFD97860)),
                    "Dokumen" to (Color(0xFFF5D77A) to Color(0xFFB58D32)),
                    "Lainnya" to (Color(0xFF7DD4A8) to Color(0xFF439B70))
                )
                listOf("Semua", "Foto", "Video", "Audio", "Dokumen", "Lainnya").forEach { category ->
                    val (surfaceColor, borderColor) = categoryStyles.getValue(category)
                    FilterChip(
                        selected = selectedCategory == category,
                        onClick = { selectedCategory = category },
                        label = {
                            Text(
                                category,
                                style = MaterialTheme.typography.labelLarge
                            )
                        },
                        modifier = Modifier.clayButton(
                            baseColor = surfaceColor,
                            shape = RoundedCornerShape(18.dp),
                            elevation = 8.dp
                        ).height(44.dp),
                        shape = RoundedCornerShape(18.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = Color.Transparent,
                            labelColor = Color(0xFF2E2A3F),
                            selectedContainerColor = Color.Transparent,
                            selectedLabelColor = Color(0xFF2E2A3F)
                        ),
                        border = BorderStroke(
                            width = if (selectedCategory == category) 2.dp else 1.dp,
                            color = borderColor
                        ),
                        elevation = FilterChipDefaults.filterChipElevation(
                            elevation = 0.dp,
                            pressedElevation = 0.dp,
                        )
                    )
                }
            }
            if (telegram.folders.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    telegram.folders.forEach { folder ->
                        FilterChip(modifier = Modifier.clayButton(baseColor = Color(0xFF9EC9F0)), selected = selectedFolderId == folder.id, onClick = { selectedFolderId = folder.id }, label = { Text(folder.name) })
                        IconButton(modifier = Modifier.clayButton(baseColor = Color(0xFF9EC9F0)), onClick = { editingFolder = folder; folderName = folder.name; folderDialog = true }) {
                            Icon(Icons.Outlined.Edit, contentDescription = "Ubah folder")
                        }
                        IconButton(modifier = Modifier.clayButton(baseColor = Color(0xFF7DD4A8)), onClick = { TelegramEngine.deleteVirtualFolder(folder.id) }) {
                            Icon(Icons.Outlined.Delete, contentDescription = "Hapus folder")
                        }
                    }
                }
            }
        }
        if (telegram.isDownloadingFile || telegram.isUploadingFile) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (telegram.isDownloadingFile) {
                    Card(
                        modifier = Modifier.fillMaxWidth().height(54.dp).claySurface(Color(0xFFD85B91), RoundedCornerShape(16.dp)),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
                        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                    ) {
                        Column(Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 7.dp), verticalArrangement = Arrangement.spacedBy(4.dp), horizontalAlignment = Alignment.Start) {
                            Text(
                                telegram.downloadMessage.ifBlank { "Download · ${telegram.downloadProgress}%" },
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF493044),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            LinearProgressIndicator(
                                progress = telegram.downloadProgress.coerceIn(0, 100) / 100f,
                                modifier = Modifier.fillMaxWidth().height(4.dp)
                            )
                        }
                    }
                }
                if (telegram.isUploadingFile) {
                    Card(
                        modifier = Modifier.fillMaxWidth().height(54.dp).claySurface(Color(0xFF9EC9F0), RoundedCornerShape(16.dp)),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
                        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                    ) {
                        Column(Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 7.dp), verticalArrangement = Arrangement.spacedBy(4.dp), horizontalAlignment = Alignment.Start) {
                            Text(
                                telegram.uploadMessage.ifBlank { "Upload · ${telegram.uploadProgress}%" },
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF34465A),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            LinearProgressIndicator(
                                progress = telegram.uploadProgress.coerceIn(0, 100) / 100f,
                                modifier = Modifier.fillMaxWidth().height(4.dp)
                            )
                        }
                    }
                }
            }
        }
        if (searchPanelOpen) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    textStyle = MaterialTheme.typography.bodySmall,
                    singleLine = true,
                    leadingIcon = {
                        Icon(
                            Icons.Outlined.Search,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    placeholder = { Text("Cari file", style = MaterialTheme.typography.bodySmall) },
                    shape = RoundedCornerShape(16.dp)
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clayButton(
                            baseColor = Color(0xFFE8E1F5),
                            shape = RoundedCornerShape(14.dp),
                            elevation = 5.dp
                        )
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            if (showTrash) "Sampah" else "Ruang penyimpanan",
                            style = MaterialTheme.typography.titleSmall,
                            color = Color(0xFF51466A)
                        )
                        val storedFileCount = telegram.channelFiles.count { file ->
                            if (showTrash) file.deletedAt != null else file.deletedAt == null
                        }
                        Text(
                            "$storedFileCount file",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color(0xFF66558C)
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            if (telegram.isSyncingFiles) Icons.Outlined.Sync else Icons.Outlined.CloudDone,
                            contentDescription = null,
                            tint = Color(0xFF66558C),
                            modifier = Modifier.size(17.dp)
                        )
                        Text(
                            text = when {
                                !telegram.channelConnected -> "Channel penyimpanan belum terhubung."
                                telegram.isSyncingFiles && telegram.syncMessage.isNotBlank() -> telegram.syncMessage
                                telegram.syncProcessedMessages > 0 -> {
                                    "Pemeriksaan selesai: ${telegram.syncProcessedMessages} pesan diperiksa · ${telegram.channelFiles.size} file terindeks."
                                }
                                telegram.syncMessage.isNotBlank() -> telegram.syncMessage
                                else -> "Menunggu pemeriksaan channel."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF51466A)
                        )
                    }
                }
            }
        }
        if (!telegram.channelConnected) {
            EmptyFilesCard(Icons.Outlined.CloudOff, "Cloud belum terhubung", "Hubungkan Telegram dan pastikan channel khusus iOCLOUD sudah terverifikasi.")
        } else if (visibleFiles.isEmpty()) {
            EmptyFilesCard(if (showTrash) Icons.Outlined.Delete else Icons.Outlined.FolderOpen,
                if (showTrash) "Sampah kosong" else if (query.isBlank()) "Belum ada file" else "File tidak ditemukan",
                if (showTrash) "File yang dipindahkan ke Sampah akan muncul di sini." else "Belum ada file yang cocok. Sinkronkan kembali channel iOCLOUD.")
        } else {
            LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 104.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(visibleFiles, key = { it.id }) { file ->
                    FileRow(file, showTrash,
                        selectionMode = selectionMode,
                        selected = file.id in selectedFileIds,
                        onSelect = { selected -> selectedFileIds = if (selected) selectedFileIds + file.id else selectedFileIds - file.id },
                        onTrash = { TelegramEngine.moveFileToTrash(file.id) },
                        onRestore = { TelegramEngine.restoreFile(file.id) },
                        onDelete = { pendingDelete = file },
                        onRename = { pendingRename = file; renameFileName = file.fileName },
                        onDownload = { TelegramEngine.downloadFile(file.id) },
                        onPreview = { TelegramEngine.previewMedia(file.id) },
                        thumbnailPath = telegram.thumbnailPaths[file.id],
                        onRequestThumbnail = { TelegramEngine.requestThumbnail(file.id) })
                }
            }
        }
    }
    Row(
        modifier = Modifier.align(Alignment.BottomEnd).padding(start = 20.dp, top = 20.dp, end = 20.dp, bottom = 116.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        if (telegram.hasMoreHistory) {
            TextButton(
                modifier = Modifier.clayButton(baseColor = Color(0xFFFFB59E)),
                onClick = { TelegramEngine.refreshChannelFiles(continueHistory = true) },
                enabled = telegram.channelConnected && !telegram.isSyncingFiles
            ) { Text("Lanjutkan riwayat", maxLines = 1) }
        }
        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (showFileActions && !showTrash) {
                ExtendedFloatingActionButton(
                    modifier = Modifier.clayButton(baseColor = Color(0xFF9EC9F0)),
                    text = { Text("Upload file") },
                    icon = { Icon(Icons.Outlined.CloudUpload, contentDescription = null) },
                    onClick = {
                        if (telegram.channelConnected) {
                            showFileActions = false
                            pendingUploadFolderId = selectedFolderId
                            uploadPicker.launch(arrayOf("*/*"))
                        }
                    },
                    containerColor = Color.Transparent,
                    contentColor = Color(0xFF2E2A3F)
                )
            }
            Box(
                modifier = Modifier
                    .size(58.dp)
                    .clayButton(
                        baseColor = if (showFileActions) Color(0xFFF5B8D0) else Color(0xFFB8A6FF),
                        shape = CircleShape,
                        elevation = 15.dp
                    )
                    .clip(CircleShape)
                    .clickable { showFileActions = !showFileActions },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (showFileActions) Icons.Outlined.Close else Icons.Outlined.Add,
                    contentDescription = if (showFileActions) "Tutup menu aksi" else "Tambah file atau folder",
                    tint = Color(0xFF342B4A),
                    modifier = Modifier.size(29.dp)
                )
            }
        }
    }
    }
    }

    if (telegram.previewImagePath != null || telegram.previewVideoFileId != null) {
        MediaPreviewDialog(
            path = telegram.previewImagePath.orEmpty(),
            videoFileId = telegram.previewVideoFileId,
            videoSizeBytes = telegram.previewVideoSizeBytes,
            videoChatId = telegram.previewVideoChatId,
            videoMessageId = telegram.previewVideoMessageId,
            mimeType = telegram.previewMimeType,
            fileName = telegram.previewFileName,
            onDismiss = { TelegramEngine.dismissImagePreview() },
            developerModeEnabled = developerModeEnabled
        )
    }
    pendingRename?.let { file ->
        AlertDialog(
            onDismissRequest = { pendingRename = null },
            title = { Text("Ubah nama file") },
            text = {
                OutlinedTextField(
                    value = renameFileName,
                    onValueChange = { renameFileName = it },
                    singleLine = true,
                    label = { Text("Nama file") }
                )
            },
            confirmButton = {
                TextButton(modifier = Modifier.clayButton(baseColor = Color(0xFFF5B8D0)), onClick = {
                    TelegramEngine.renameFile(file.id, renameFileName)
                    pendingRename = null
                }, enabled = renameFileName.trim().isNotEmpty() && renameFileName.trim() != file.fileName) {
                    Text("Simpan")
                }
            },
            dismissButton = { TextButton(modifier = Modifier.clayButton(baseColor = Color(0xFFF5D77A)), onClick = { pendingRename = null }) { Text("Batal") } }
        )
    }
    if (folderDialog) {
        AlertDialog(
            onDismissRequest = { folderDialog = false },
            title = { DeveloperSelectableText(text = if (editingFolder == null) "Buat folder" else "Ubah nama folder", enabled = developerModeEnabled, style = MaterialTheme.typography.titleLarge) },
            text = { OutlinedTextField(value = folderName, onValueChange = { folderName = it }, singleLine = true, label = { Text("Nama folder") }) },
            confirmButton = {
                TextButton(modifier = Modifier.clayButton(baseColor = Color(0xFFB8A6FF)), onClick = {
                    val current = editingFolder
                    if (current == null) TelegramEngine.createVirtualFolder(folderName)
                    else TelegramEngine.renameVirtualFolder(current.id, folderName)
                    folderDialog = false
                }) { Text("Simpan") }
            },
            dismissButton = { TextButton(modifier = Modifier.clayButton(baseColor = Color(0xFF9EC9F0)), onClick = { folderDialog = false }) { Text("Batal") } }
        )
    }
    pendingDelete?.let { file ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { DeveloperSelectableText(text = "Hapus permanen?", enabled = developerModeEnabled, style = MaterialTheme.typography.titleLarge) },
            text = { DeveloperSelectableText(text = file.fileName + " akan dihapus dari channel Telegram iOCLOUD dan tidak dapat dipulihkan.", enabled = developerModeEnabled, style = MaterialTheme.typography.bodyMedium) },
            confirmButton = {
                TextButton(modifier = Modifier.clayButton(baseColor = Color(0xFF7DD4A8)), onClick = { TelegramEngine.permanentlyDeleteFile(file.id); pendingDelete = null }) { Text("Hapus permanen") }
            },
            dismissButton = { TextButton(modifier = Modifier.clayButton(baseColor = Color(0xFFFFB59E)), onClick = { pendingDelete = null }) { Text("Batal") } }
        )
    }
}

@Composable
private fun EmptyFilesCard(icon: ImageVector, title: String, message: String) {
    Card(Modifier.fillMaxWidth().claySurface(Color(0xFF9EC9F0), RoundedCornerShape(30.dp)), shape = RoundedCornerShape(30.dp), colors = CardDefaults.cardColors(containerColor = Color.Transparent), elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)) {
        Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Surface(modifier = Modifier.claySurface(Color(0xFF9EC9F0), CircleShape, 7.dp), shape = CircleShape, color = Color.Transparent, shadowElevation = 0.dp) {
                Icon(icon, contentDescription = null, modifier = Modifier.padding(16.dp).size(34.dp), tint = MaterialTheme.colorScheme.primary)
            }
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun FileRow(
    file: CloudFileRecord,
    inTrash: Boolean,
    selectionMode: Boolean,
    selected: Boolean,
    onSelect: (Boolean) -> Unit,
    onTrash: () -> Unit,
    onRestore: () -> Unit,
    onDelete: () -> Unit,
    onRename: () -> Unit,
    onDownload: () -> Unit,
    onPreview: () -> Unit,
    thumbnailPath: String?,
    onRequestThumbnail: () -> Unit
) {
    LaunchedEffect(file.id, file.thumbnailFileId, file.mimeType) {
        if (file.thumbnailFileId != null || file.mimeType.startsWith("image/")) onRequestThumbnail()
    }
    val thumbnailBitmap = remember(thumbnailPath) {
        thumbnailPath?.let { decodePreviewBitmap(it)?.asImageBitmap() }
    }
    val extension = file.fileName.substringAfterLast('.', "").lowercase()
    val icon = when {
        extension == "apk" -> Icons.Outlined.Android
        file.mimeType.startsWith("image/") -> Icons.Outlined.Image
        file.mimeType.startsWith("video/") -> Icons.Outlined.VideoFile
        file.mimeType.startsWith("audio/") -> Icons.Outlined.MusicNote
        else -> Icons.Outlined.Description
    }
    Card(
        Modifier.fillMaxWidth().claySurface(if (selected) Color(0xFF9EC9F0) else Color(0xFF9EC9F0), RoundedCornerShape(26.dp)).then(if (selectionMode && !inTrash) Modifier.clayPress { onSelect(!selected) } else Modifier),
        shape = RoundedCornerShape(26.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                if (selectionMode && !inTrash) {
                    Checkbox(checked = selected, onCheckedChange = onSelect)
                }
                Surface(modifier = Modifier.claySurface(Color(0xFF9EC9F0), RoundedCornerShape(12.dp), 6.dp), shape = RoundedCornerShape(12.dp), color = Color.Transparent, shadowElevation = 0.dp) {
                    if (thumbnailBitmap != null) {
                        Image(
                            bitmap = thumbnailBitmap,
                            contentDescription = "Thumbnail " + file.fileName,
                            modifier = Modifier.size(44.dp),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Icon(icon, contentDescription = null, modifier = Modifier.padding(10.dp).size(24.dp), tint = MaterialTheme.colorScheme.primary)
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(file.fileName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val mediaDetails = buildList {
                        add(formatBytes(file.sizeBytes))
                        if (file.durationSeconds != null) add(formatDuration(file.durationSeconds))
                        add(file.mimeType)
                    }.joinToString(" • ")
                    Text(mediaDetails, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    if (inTrash && file.deletedAt != null) {
                        var countdownNow by remember(file.id) { mutableStateOf(System.currentTimeMillis()) }
                        LaunchedEffect(file.id, file.deletedAt) {
                            while (true) {
                                countdownNow = System.currentTimeMillis()
                                delay(60_000)
                            }
                        }
                        val remaining = (file.deletedAt + dev.andikune.iocloud.data.storage.LocalFileIndex.TRASH_RETENTION_MILLIS - countdownNow).coerceAtLeast(0L)
                        val days = remaining / 86_400_000L
                        val hours = (remaining % 86_400_000L) / 3_600_000L
                        val minutes = (remaining % 3_600_000L) / 60_000L
                        val countdown = when {
                            days > 0 -> "${days} hari ${hours} jam"
                            hours > 0 -> "${hours} jam ${minutes} menit"
                            else -> "${minutes} menit"
                        }
                        Text(
                            "Terhapus otomatis dalam $countdown",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (remaining <= 86_400_000L) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (selectionMode && !inTrash) {
                    Text(if (selected) "Dipilih" else "Ketuk untuk memilih", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else if (inTrash) {
                    IconButton(onClick = onRestore, modifier = Modifier.clayButton(baseColor = Color(0xFFFFB59E)).size(36.dp)) {
                        Icon(Icons.Outlined.Restore, contentDescription = "Pulihkan")
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.clayButton(baseColor = Color(0xFFF5B8D0)).size(36.dp)) {
                        Icon(Icons.Outlined.DeleteForever, contentDescription = "Hapus permanen")
                    }
                } else {
                    if (file.mimeType.startsWith("image/") || file.mimeType.startsWith("video/") || file.mimeType.startsWith("audio/")) {
                        IconButton(onClick = onPreview, modifier = Modifier.clayButton(baseColor = Color(0xFFF5D77A)).size(36.dp)) {
                            Icon(Icons.Outlined.PlayCircleOutline, contentDescription = "Putar / Pratinjau")
                        }
                    }
                    IconButton(onClick = onDownload, modifier = Modifier.clayButton(baseColor = Color(0xFFB8A6FF)).size(36.dp)) {
                        Icon(Icons.Outlined.Download, contentDescription = "Unduh")
                    }
                    IconButton(onClick = onRename, modifier = Modifier.clayButton(baseColor = Color(0xFF9EC9F0)).size(36.dp)) {
                        Icon(Icons.Outlined.Edit, contentDescription = "Ubah nama")
                    }
                    IconButton(onClick = onTrash, modifier = Modifier.clayButton(baseColor = Color(0xFF7DD4A8)).size(36.dp)) {
                        Icon(Icons.Outlined.Delete, contentDescription = "Ke sampah")
                    }
                }
            }
        }
    }
}

@UnstableApi
@Composable
fun MediaPreviewDialog(
    path: String,
    videoFileId: Int?,
    videoSizeBytes: Long,
    videoChatId: Long?,
    videoMessageId: Long?,
    mimeType: String,
    fileName: String,
    onDismiss: () -> Unit,
    developerModeEnabled: Boolean,
    localUri: Uri? = null
) {
    val context = LocalContext.current
    Dialog(onDismissRequest = onDismiss) {
        Card(modifier = Modifier.claySurface(Color(0xFFB8A6FF), RoundedCornerShape(30.dp)), shape = RoundedCornerShape(30.dp), colors = CardDefaults.cardColors(containerColor = Color.Transparent), elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)) {
            Column(
                Modifier.fillMaxWidth().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                DeveloperSelectableText(
                    text = fileName,
                    enabled = developerModeEnabled,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2
                )
                when {
                    mimeType.startsWith("image/") -> {
                        var localBitmap by remember(localUri, path) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
                        LaunchedEffect(localUri, path) {
                            localBitmap = withContext(Dispatchers.IO) {
                                runCatching {
                                    if (localUri != null) {
                                        val bitmap = when {
                                            localUri.scheme == "file" -> BitmapFactory.decodeFile(localUri.path)
                                            Build.VERSION.SDK_INT >= 29 -> context.contentResolver.loadThumbnail(localUri, Size(1600, 1600), null)
                                            else -> context.contentResolver.openInputStream(localUri)?.use {
                                                BitmapFactory.decodeStream(it)
                                            }
                                        }
                                        bitmap?.asImageBitmap()
                                    } else {
                                        decodePreviewBitmap(path)?.asImageBitmap()
                                    }
                                }.getOrNull()
                            }
                        }
                        if (localBitmap != null) {
                            Image(
                                bitmap = localBitmap!!,
                                contentDescription = fileName,
                                modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp),
                                contentScale = ContentScale.Fit
                            )
                        } else {
                            Text(if (localUri != null) "Memuat foto…" else "Gambar tidak dapat ditampilkan.")
                        }
                    }
                    mimeType.startsWith("video/") -> {
                        var playbackError by remember(localUri, videoFileId) { mutableStateOf("") }
                        var playerState by remember(localUri, videoFileId) { mutableIntStateOf(Player.STATE_IDLE) }
                        var positionMs by remember(localUri, videoFileId) { mutableLongStateOf(0L) }
                        var durationMs by remember(localUri, videoFileId) { mutableLongStateOf(0L) }
                        var videoAspectRatio by remember(localUri, videoFileId) { mutableFloatStateOf(16f / 9f) }
                        val player = remember(localUri, videoFileId, videoChatId, videoMessageId) {
                            if (localUri != null) return@remember ExoPlayer.Builder(context).build()
                            val cache = TelegramVideoCache.get(context)
                            val cacheDataSource = CacheDataSource.Factory()
                                .setCache(cache)
                                .setUpstreamDataSourceFactory(TelegramTdlibDataSource.Factory())
                                .setCacheKeyFactory { dataSpec ->
                                    TelegramTdlibDataSource.cacheIdentity(dataSpec.uri) ?: dataSpec.uri.toString()
                                }
                                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                            ExoPlayer.Builder(context)
                                .setMediaSourceFactory(DefaultMediaSourceFactory(cacheDataSource))
                                .build()
                        }
                        DisposableEffect(player, localUri, videoFileId, videoChatId, videoMessageId) {
                            val listener = object : Player.Listener {
                                override fun onPlaybackStateChanged(state: Int) {
                                    playerState = state
                                    durationMs = player.duration.coerceAtLeast(0L)
                                }
                                override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                                    if (videoSize.width > 0 && videoSize.height > 0) {
                                        var ratio = videoSize.width.toFloat() * videoSize.pixelWidthHeightRatio / videoSize.height.toFloat()
                                        if (videoSize.unappliedRotationDegrees == 90 || videoSize.unappliedRotationDegrees == 270) ratio = 1f / ratio
                                        if (ratio.isFinite() && ratio > 0f) videoAspectRatio = ratio
                                    }
                                }
                                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                                    // Media3 often reports only "Source error" at the top level.
                                    // Preserve the nested TDLib/cache IOException so the real cause is visible.
                                    val causes = generateSequence(error as Throwable?) { it.cause }
                                        .take(8)
                                        .mapNotNull { cause ->
                                            cause.message?.takeIf { it.isNotBlank() }
                                                ?: cause.javaClass.simpleName.takeIf { it.isNotBlank() }
                                        }
                                        .distinct()
                                        .toList()
                                    playbackError = buildString {
                                        append(error.errorCodeName)
                                        if (causes.isNotEmpty()) append(": ").append(causes.joinToString(" → "))
                                        else append(": Kesalahan decoder atau sumber data tanpa detail penyebab.")
                                    }
                                }
                            }
                            player.addListener(listener)
                            val uri = localUri ?: Uri.Builder()
                                .scheme("telegram")
                                .authority("media")
                                .appendPath(videoChatId?.toString().orEmpty())
                                .appendPath(videoMessageId?.toString().orEmpty())
                                .appendPath("${videoFileId ?: 0}.mp4")
                                .build()
                            runCatching {
                                player.setMediaItem(
                                    MediaItem.Builder().setUri(uri).setMimeType(mimeType).build()
                                )
                                player.prepare()
                                player.playWhenReady = true
                            }.onFailure { playbackError = it.message ?: "Player Media3 gagal disiapkan." }
                            onDispose {
                                player.removeListener(listener)
                                player.release()
                            }
                        }
                        LaunchedEffect(player) {
                            while (true) {
                                positionMs = player.currentPosition.coerceAtLeast(0L)
                                durationMs = player.duration.coerceAtLeast(0L)
                                delay(500)
                            }
                        }
                        BoxWithConstraints(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            val frameHeight = minOf(420.dp, maxHeight)
                            val frameWidth = minOf(maxWidth, frameHeight * videoAspectRatio)
                            val resolvedHeight = frameWidth / videoAspectRatio
                            AndroidView(
                                factory = { viewContext ->
                                    PlayerView(viewContext).apply {
                                        this.player = player
                                        useController = true
                                        controllerAutoShow = true
                                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                                    }
                                },
                                update = { it.player = player },
                                modifier = Modifier.width(frameWidth).height(resolvedHeight)
                            )
                        }
                        Text(
                            when {
                                playbackError.isNotBlank() -> "Pemutaran gagal: $playbackError"
                                localUri != null && playerState == Player.STATE_READY -> "Video lokal siap diputar"
                                localUri != null && playerState == Player.STATE_BUFFERING -> "Memuat video lokal…"
                                localUri != null -> "Menyiapkan video lokal…"
                                playerState == Player.STATE_READY -> "Streaming aktif • cache digunakan untuk pemutaran berikutnya"
                                playerState == Player.STATE_BUFFERING -> "Mengambil bagian video dari Telegram…"
                                else -> "Menyiapkan streaming Telegram…"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (playbackError.isNotBlank()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (durationMs > 0L) {
                            val seekRatio = (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                            Box(
                                modifier = Modifier.fillMaxWidth().height(48.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Slider(
                                    value = seekRatio,
                                    onValueChange = { ratio ->
                                        positionMs = (ratio * durationMs).toLong().coerceIn(0L, durationMs)
                                    },
                                    onValueChangeFinished = { player.seekTo(positionMs) },
                                    valueRange = 0f..1f,
                                    colors = SliderDefaults.colors(
                                        thumbColor = Color.Transparent,
                                        activeTrackColor = Color(0xFFFFFFFF),
                                        inactiveTrackColor = Color(0xFFFFFFFF).copy(alpha = 0.24f),
                                        disabledThumbColor = Color.Transparent,
                                        disabledActiveTrackColor = Color(0xFFFFFFFF).copy(alpha = 0.55f),
                                        disabledInactiveTrackColor = Color(0xFFFFFFFF).copy(alpha = 0.12f)
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .graphicsLayer {
                                            scaleY = 0.35f
                                            translationY = 8.dp.toPx()
                                        }
                                )
                                Canvas(
                                    modifier = Modifier.fillMaxWidth().height(48.dp)
                                ) {
                                    drawCircle(
                                        color = Color(0xFFFF3030),
                                        radius = 3.dp.toPx(),
                                        center = Offset(
                                            x = size.width * seekRatio,
                                            y = size.height / 2f + 8.dp.toPx()
                                        )
                                    )
                                }
                            }
                            Text(
                                "${formatDuration((positionMs / 1000L).toInt())} / ${formatDuration((durationMs / 1000L).toInt())}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    mimeType.startsWith("audio/") -> {
                        var ready by remember(path) { mutableStateOf(false) }
                        var playing by remember(path) { mutableStateOf(false) }
                        var playbackError by remember(path) { mutableStateOf(false) }
                        val player = remember(path) { MediaPlayer() }
                        DisposableEffect(player, path) {
                            player.setOnPreparedListener { ready = true }
                            player.setOnCompletionListener { playing = false }
                            player.setOnErrorListener { _, _, _ ->
                                playbackError = true
                                ready = false
                                playing = false
                                true
                            }
                            runCatching {
                                player.setDataSource(path)
                                player.prepareAsync()
                            }.onFailure { playbackError = true }
                            onDispose { runCatching { player.release() } }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.MusicNote, contentDescription = null, modifier = Modifier.size(38.dp))
                            Text(when { playbackError -> "Audio tidak dapat diputar."; ready -> "Audio siap diputar"; else -> "Menyiapkan audio…" })
                        }
                        Button(modifier = Modifier.clayButton(baseColor = Color(0xFFF5D77A)), 
                            onClick = {
                                runCatching {
                                    if (playing) player.pause() else player.start()
                                    playing = !playing
                                }
                            },
                            enabled = ready
                        , colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = Color(0xFF2E2A3F))) {
                            Icon(if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, contentDescription = null)
                            Text(if (playing) "Jeda" else "Putar")
                        }
                    }
                    else -> Text("Format media ini belum didukung untuk pratinjau.")
                }
                TextButton(onClick = onDismiss, modifier = Modifier.clayButton(baseColor = Color(0xFFF5B8D0)).align(Alignment.End)) {
                    Text("Tutup")
                }
            }
        }
    }
}

private fun isDocumentMime(mime: String): Boolean {
    return mime == "application/pdf" ||
        mime.startsWith("text/") ||
        mime.contains("msword") ||
        mime.contains("wordprocessingml") ||
        mime.contains("spreadsheet") ||
        mime.contains("excel") ||
        mime.contains("presentation") ||
        mime.contains("powerpoint") ||
        mime.contains("rtf") ||
        mime.contains("opendocument")
}

private fun decodePreviewBitmap(path: String): android.graphics.Bitmap? {
    return runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        val maxDimension = 1800
        while (bounds.outWidth / sample > maxDimension || bounds.outHeight / sample > maxDimension) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = android.graphics.Bitmap.Config.RGB_565
        }
        BitmapFactory.decodeFile(path, options)
    }.getOrNull()
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return bytes.toString() + " B"
    val units = listOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unit = -1
    while (value >= 1024.0 && unit < units.lastIndex) { value /= 1024.0; unit++ }
    return String.format(java.util.Locale.ROOT, "%.1f %s", value, units[unit])
}


private fun formatDuration(seconds: Int): String {
    val minutes = seconds / 60
    val remainder = seconds % 60
    val hours = minutes / 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes % 60, remainder)
    } else {
        "%d:%02d".format(minutes, remainder)
    }
}
