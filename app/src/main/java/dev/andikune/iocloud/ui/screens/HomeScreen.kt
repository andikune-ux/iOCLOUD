package dev.andikune.iocloud.ui.screens

import androidx.compose.ui.graphics.Color
import dev.andikune.iocloud.ui.components.clayButton
import dev.andikune.iocloud.ui.components.claySurface

import dev.andikune.iocloud.ui.components.clayPress
import androidx.compose.material3.IconButton
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.clip
import androidx.compose.animation.core.animateFloat

import dev.andikune.iocloud.ui.components.DeveloperSelectionContainer
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import dev.andikune.iocloud.data.storage.HighlightsGrouping
import dev.andikune.iocloud.data.storage.PoseSimilarityAnalyzer
import dev.andikune.iocloud.data.storage.HighlightGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.andikune.iocloud.data.backup.AutoBackupDatabase
import dev.andikune.iocloud.data.telegram.TelegramEngine
import dev.andikune.iocloud.data.storage.CloudFileRecord
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun HomeScreen(developerModeEnabled: Boolean, onOpenFiles: () -> Unit, onOpenCategory: (String) -> Unit, onOpenSettings: () -> Unit) {
    val telegramState by TelegramEngine.state.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    var autoBackupSettings by remember { mutableStateOf(AutoBackupDatabase.Settings()) }
    var autoBackupCounts by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var autoBackupCurrent by remember { mutableStateOf<AutoBackupDatabase.Record?>(null) }
    var isAutoBackupExpanded by remember { mutableStateOf(false) }
    LaunchedEffect(context, telegramState.transferHistory) {
        val database = AutoBackupDatabase(context)
        try {
            autoBackupSettings = database.settings()
            autoBackupCounts = database.counts()
            autoBackupCurrent = database.recordsWithStatus(AutoBackupDatabase.STATUS_UPLOADING).firstOrNull()
                ?: database.recordsWithStatus(AutoBackupDatabase.STATUS_PREPARING).firstOrNull()
                ?: database.recordsWithStatus(AutoBackupDatabase.STATUS_WAITING).firstOrNull()
        } finally {
            database.close()
        }
    }
    val activeFiles = remember(telegramState.channelFiles) { telegramState.channelFiles.filter { it.deletedAt == null } }
    val recentFiles = remember(telegramState.channelFiles, telegramState.recentUploadIds) {
        val filesById = activeFiles.associateBy { it.id }
        telegramState.recentUploadIds.mapNotNull(filesById::get)
    }
    var highlightGroups by remember { mutableStateOf<List<HighlightGroup>>(emptyList()) }
    LaunchedEffect(activeFiles, telegramState.transferHistory, telegramState.thumbnailPaths, context) {
        highlightGroups = withContext(Dispatchers.IO) {
            val completedDownloads = telegramState.transferHistory.filter {
                it.direction == "DOWNLOAD" && it.status == "COMPLETED"
            }
            val locations = completedDownloads.mapNotNull { transfer ->
                val cloudId = transfer.cloudFileId ?: return@mapNotNull null
                val uri = transfer.destinationUri ?: return@mapNotNull null
                HighlightsGrouping.readLocation(context, uri)?.let { cloudId to it }
            }.toMap()
            val captureTimes = completedDownloads.mapNotNull { transfer ->
                val cloudId = transfer.cloudFileId ?: return@mapNotNull null
                val uri = transfer.destinationUri ?: return@mapNotNull null
                HighlightsGrouping.readCaptureTime(context, uri)?.let { cloudId to it }
            }.toMap()
            val metadataGroups = HighlightsGrouping.build(
                activeFiles,
                locations,
                captureTimes,
                telegramState.thumbnailPaths
            )
            val poseGroups = PoseSimilarityAnalyzer.buildGroups(
                context,
                activeFiles,
                telegramState.thumbnailPaths
            )
            (
                metadataGroups.filterNot { it.kind == HighlightGroup.Kind.VISUAL } +
                    poseGroups +
                    metadataGroups.filter { it.kind == HighlightGroup.Kind.VISUAL }
                ).distinctBy { it.id }.take(10)
        }
    }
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
            .background(androidx.compose.ui.graphics.Color(0xFFF7F5FB))
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, top = 18.dp, end = 20.dp, bottom = 122.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp)
    )
        { 
        var showTelegramLoginDialog by remember { mutableStateOf(false) }
        LaunchedEffect(telegramState.stage) {
            if (telegramState.startupResolved && telegramState.stage == TelegramEngine.AuthStage.NOT_CONFIGURED) showTelegramLoginDialog = true
        }
        if (showTelegramLoginDialog) {
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { showTelegramLoginDialog = false },
                title = { Text("Hubungkan Telegram") },
                text = {
                    Text("Masuk ke akun Telegram melalui Pengaturan untuk menghubungkan akun dan menyinkronkan seluruh file channel iOCLOUD.")
                },
                confirmButton = {
                    androidx.compose.material3.TextButton(modifier = Modifier.clayButton(baseColor = Color(0xFF9EC9F0)), 
                        onClick = {
                            showTelegramLoginDialog = false
                            onOpenSettings()
                        }
                    ) { Text("Buka Pengaturan") }
                },
                dismissButton = {
                    androidx.compose.material3.TextButton(modifier = Modifier.clayButton(baseColor = Color(0xFF7DD4A8)), onClick = { showTelegramLoginDialog = false }) {
                        Text("Nanti")
                    }
                }
            )
        }

        val isSyncing = telegramState.stage == TelegramEngine.AuthStage.READY &&
            telegramState.channelConnected &&
            (telegramState.isSyncingFiles || !telegramState.initialFileSyncComplete)
        val syncStatus = when {
            telegramState.stage != TelegramEngine.AuthStage.READY -> "Terputus"
            !telegramState.networkConnected -> "Menghubungkan ulang…"
            !telegramState.channelConnected -> "Terputus"
            isSyncing -> "Sinkronisasi…"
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
                Surface(modifier = Modifier.homeClaySurface(androidx.compose.ui.graphics.Color(0xFFFFB59E), CircleShape, 8.dp), shape = CircleShape, color = androidx.compose.ui.graphics.Color.Transparent, shadowElevation = 0.dp) {
                    if (profileBitmap != null) {
                        Image(
                            bitmap = profileBitmap,
                            contentDescription = "Foto profil Telegram",
                            modifier = Modifier.size(42.dp).clip(CircleShape),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Icon(
                            Icons.Outlined.AccountCircle,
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
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                if (telegramState.isBackgroundHistorySync) {
                    Text(
                        "${telegramState.syncIndexedFiles} file",
                        fontSize = 9.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
                IconButton(modifier = Modifier.clayButton(baseColor = Color(0xFFB8A6FF)), 
                    onClick = {
                        if (telegramState.stage != TelegramEngine.AuthStage.READY) showTelegramLoginDialog = true
                        else if (telegramState.channelConnected && !telegramState.isSyncingFiles) {
                            TelegramEngine.refreshChannelFiles(
                                limit = 100,
                                reconciliationOnly = telegramState.initialFileSyncComplete
                            )
                        }
                    },
                    enabled = !telegramState.isSyncingFiles
                ) {
                    Icon(
                        Icons.Outlined.Sync,
                        contentDescription = "Sinkronisasi Telegram",
                        modifier = Modifier.rotate(if (isSyncing) syncRotation else 0f),
                        tint = if (isSyncing) syncStatusColor else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (autoBackupSettings.enabled || autoBackupCounts.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Start,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    modifier = Modifier
                        .size(38.dp)
                        .clayButton(baseColor = Color(0xFFFFB59E)),
                    onClick = { isAutoBackupExpanded = !isAutoBackupExpanded }
                ) {
                    Icon(
                        Icons.Outlined.KeyboardArrowRight,
                        contentDescription = if (isAutoBackupExpanded) "Tutup Auto Backup iOGaleri" else "Buka Auto Backup iOGaleri",
                        modifier = Modifier
                            .size(25.dp)
                            .rotate(if (isAutoBackupExpanded) 90f else 0f),
                        tint = Color(0xFF6B6580)
                    )
                }
            }
            if (isAutoBackupExpanded) {
            val pending = (autoBackupCounts[AutoBackupDatabase.STATUS_PENDING] ?: 0) +
                (autoBackupCounts[AutoBackupDatabase.STATUS_WAITING] ?: 0) +
                (autoBackupCounts[AutoBackupDatabase.STATUS_PREPARING] ?: 0) +
                (autoBackupCounts[AutoBackupDatabase.STATUS_UPLOADING] ?: 0)
            val completed = autoBackupCounts[AutoBackupDatabase.STATUS_COMPLETED] ?: 0
            val failed = autoBackupCounts[AutoBackupDatabase.STATUS_FAILED] ?: 0
            val transfer = autoBackupCurrent?.transferHistoryId?.let { id ->
                telegramState.transferHistory.firstOrNull { it.id == id }
            }
            val backupStatus = when {
                autoBackupSettings.stoppedByUser -> "Dihentikan manual"
                !autoBackupSettings.enabled -> "Tidak aktif"
                autoBackupCurrent?.status == AutoBackupDatabase.STATUS_UPLOADING -> "Mengunggah"
                autoBackupCurrent?.status == AutoBackupDatabase.STATUS_PREPARING -> "Menyiapkan media"
                autoBackupCurrent?.status == AutoBackupDatabase.STATUS_WAITING &&
                    TelegramEngine.activeManualTransferCount() > 0 -> "Menunggu transfer manual"
                pending > 0 -> "Menunggu antrean"
                else -> "Aktif · menunggu media baru"
            }
            Card(
                modifier = Modifier.fillMaxWidth().homeClaySurface(androidx.compose.ui.graphics.Color(0xFFFFB59E), RoundedCornerShape(28.dp)),
                shape = RoundedCornerShape(28.dp),
                colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        "Auto Backup iOGaleri",
                        fontSize = 12.sp,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                        color = androidx.compose.ui.graphics.Color(0xFF6B6580),
                        maxLines = 1
                    )
                    Text(
                        backupStatus,
                        fontSize = 9.sp,
                        color = androidx.compose.ui.graphics.Color(0xFF6B6580),
                        maxLines = 1
                    )
                    if (autoBackupCurrent != null) {
                        val mediaLabel = if (autoBackupCurrent?.sourceId?.startsWith("video:") == true) "Video" else "Foto"
                        Text(
                            if (transfer != null) "$mediaLabel · ${transfer.fileName} · ${transfer.progress}%"
                            else "$mediaLabel · " + if (TelegramEngine.activeManualTransferCount() > 0) "Menunggu transfer manual" else "Menyiapkan file untuk dicadangkan",
                            fontSize = 8.sp,
                            color = androidx.compose.ui.graphics.Color(0xFF6B6580),
                            maxLines = 1,
                            softWrap = false,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        "Antrean $pending · Berhasil $completed · Gagal $failed · Manual ${TelegramEngine.activeManualTransferCount()}",
                        fontSize = 9.sp,
                        color = androidx.compose.ui.graphics.Color(0xFF6B6580),
                        maxLines = 1,
                        softWrap = false,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                    )
                }
            }
            }
        }

        if (highlightGroups.isNotEmpty()) {
            HighlightSection(
                groups = highlightGroups,
                thumbnailPaths = telegramState.thumbnailPaths,
                onRequestThumbnail = TelegramEngine::requestThumbnail,
                onOpenCategory = onOpenCategory
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("File terbaru", style = MaterialTheme.typography.titleLarge)
                Button(modifier = Modifier.clayButton(baseColor = Color(0xFFFF7A6B)), onClick = onOpenFiles, shape = RoundedCornerShape(18.dp), colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = androidx.compose.ui.graphics.Color(0xFFFFFFFF))) { Text("Lihat semua") }
            }
            if (recentFiles.isEmpty()) {
                Card(
                    modifier = Modifier.fillMaxWidth().homeClaySurface(androidx.compose.ui.graphics.Color(0xFFFFB59E), RoundedCornerShape(30.dp)),
                    shape = RoundedCornerShape(30.dp),
                    colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Surface(modifier = Modifier.homeClaySurface(androidx.compose.ui.graphics.Color(0xFFFFB59E), CircleShape, 7.dp), shape = CircleShape, color = androidx.compose.ui.graphics.Color.Transparent, shadowElevation = 0.dp) {
                            Icon(Icons.Outlined.Folder, contentDescription = null, modifier = Modifier.padding(12.dp).size(24.dp), tint = MaterialTheme.colorScheme.primary)
                        }
                        Text("Belum ada file terbaru", style = MaterialTheme.typography.titleSmall)
                        Text("File yang berhasil diunggah akan tampil di sini.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            } else {
                recentFiles.take(4).chunked(4).forEach { rowFiles ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowFiles.forEach { file ->
                            RecentUploadTile(
                                file = file,
                                thumbnailPath = telegramState.thumbnailPaths[file.id],
                                onRequestThumbnail = { TelegramEngine.requestThumbnail(file.id) },
                                onClick = onOpenFiles,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        repeat(4 - rowFiles.size) {
                            androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                        }
                    }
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
    }
    }
}


@Composable
private fun HighlightSection(
    groups: List<HighlightGroup>,
    thumbnailPaths: Map<String, String>,
    onRequestThumbnail: (String) -> Unit,
    onOpenCategory: (String) -> Unit
) {
    var selectedGroup by remember { mutableStateOf<HighlightGroup?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Highlight", style = MaterialTheme.typography.titleLarge)
            Text(
                "${groups.size} kenangan",
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            groups.forEach { group ->
                HighlightTile(
                    group = group,
                    thumbnailPaths = thumbnailPaths,
                    onRequestThumbnail = onRequestThumbnail,
                    onClick = { selectedGroup = group }
                )
            }
        }
    }
    selectedGroup?.let { group ->
        AlertDialog(
            onDismissRequest = { selectedGroup = null },
            title = { Text(group.title) },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    Text(group.subtitle, style = MaterialTheme.typography.bodySmall)
                    group.files.forEach { file ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable {
                                selectedGroup = null
                                onOpenCategory(if (file.mimeType.startsWith("video/")) "Video" else "Foto")
                            }.padding(vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            val path = thumbnailPaths[file.id]
                            val bitmap = remember(path) {
                                path?.let { runCatching { BitmapFactory.decodeFile(it)?.asImageBitmap() }.getOrNull() }
                            }
                            Box(
                                modifier = Modifier.size(48.dp).clip(RoundedCornerShape(12.dp))
                                    .background(homeClayColorForMime(file.mimeType)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (bitmap != null) {
                                    Image(bitmap, contentDescription = file.fileName, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                } else {
                                    Icon(
                                        if (file.mimeType.startsWith("video/")) Icons.Outlined.Movie else Icons.Outlined.Image,
                                        contentDescription = null
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(file.fileName, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                Text(
                                    if (file.mimeType.startsWith("video/")) "Video" else "Foto",
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(Icons.Outlined.KeyboardArrowRight, contentDescription = "Buka kategori")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { selectedGroup = null }) { Text("Tutup") }
            }
        )
    }
}

@Composable
private fun HighlightTile(
    group: HighlightGroup,
    thumbnailPaths: Map<String, String>,
    onRequestThumbnail: (String) -> Unit,
    onClick: () -> Unit
) {
    val samples = group.files.take(4)
    samples.forEach { file ->
        LaunchedEffect(file.id, file.thumbnailFileId) {
            if (file.thumbnailFileId != null) onRequestThumbnail(file.id)
        }
    }
    Card(
        modifier = Modifier.width(174.dp).height(190.dp)
            .homeClaySurface(Color(0xFFB8A6FF), RoundedCornerShape(24.dp))
            .clayPress(onClick),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(9.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(modifier = Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                samples.take(2).forEach { file ->
                    HighlightThumbnail(file, thumbnailPaths[file.id], Modifier.weight(1f).fillMaxSize())
                }
            }
            if (samples.size > 2) {
                Row(modifier = Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    samples.drop(2).take(2).forEach { file ->
                        HighlightThumbnail(file, thumbnailPaths[file.id], Modifier.weight(1f).fillMaxSize())
                    }
                }
            }
            Text(group.title, fontSize = 11.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Text(group.subtitle, fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

@Composable
private fun HighlightThumbnail(
    file: CloudFileRecord,
    path: String?,
    modifier: Modifier = Modifier
) {
    val bitmap = remember(path) {
        path?.let { runCatching { BitmapFactory.decodeFile(it)?.asImageBitmap() }.getOrNull() }
    }
    Box(
        modifier = modifier.clip(RoundedCornerShape(12.dp)).background(homeClayColorForMime(file.mimeType)),
        contentAlignment = Alignment.Center
    ) {
        if (bitmap != null) {
            Image(bitmap, contentDescription = file.fileName, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Icon(
                if (file.mimeType.startsWith("video/")) Icons.Outlined.Movie else Icons.Outlined.Image,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun Modifier.homeClaySurface(
    baseColor: androidx.compose.ui.graphics.Color,
    shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(28.dp),
    elevation: androidx.compose.ui.unit.Dp = 15.dp
): Modifier {
    val hueShadow = androidx.compose.ui.graphics.lerp(
        baseColor,
        androidx.compose.ui.graphics.Color.Black,
        0.15f
    )
    return this.claySurface(
        baseColor = baseColor,
        shape = shape,
        elevation = elevation,
        shadowColor = hueShadow
    )
}

private fun homeClayColorForMime(mimeType: String): androidx.compose.ui.graphics.Color = when {
    mimeType.startsWith("image/") -> androidx.compose.ui.graphics.Color(0xFFF5B8D0)
    mimeType.startsWith("video/") -> androidx.compose.ui.graphics.Color(0xFF9EC9F0)
    mimeType.startsWith("audio/") -> androidx.compose.ui.graphics.Color(0xFFF5D77A)
    else -> androidx.compose.ui.graphics.Color(0xFF7DD4A8)
}

private fun homeClayColorForCategory(label: String): androidx.compose.ui.graphics.Color = when (label) {
    "Video" -> androidx.compose.ui.graphics.Color(0xFF9EC9F0)
    "Foto" -> androidx.compose.ui.graphics.Color(0xFFF5B8D0)
    "Dokumen" -> androidx.compose.ui.graphics.Color(0xFFB8A6FF)
    "Audio" -> androidx.compose.ui.graphics.Color(0xFFF5D77A)
    else -> androidx.compose.ui.graphics.Color(0xFF7DD4A8)
}

@Composable
private fun RecentUploadTile(
    file: CloudFileRecord,
    thumbnailPath: String?,
    onRequestThumbnail: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    LaunchedEffect(file.id, file.thumbnailFileId) {
        if (file.thumbnailFileId != null) onRequestThumbnail()
    }
    val bitmap = remember(thumbnailPath) {
        thumbnailPath?.let { runCatching { BitmapFactory.decodeFile(it)?.asImageBitmap() }.getOrNull() }
    }
    val icon = when {
        file.mimeType.startsWith("image/") -> Icons.Outlined.Image
        file.mimeType.startsWith("video/") -> Icons.Outlined.Movie
        file.mimeType.startsWith("audio/") -> Icons.Outlined.AudioFile
        else -> Icons.AutoMirrored.Outlined.InsertDriveFile
    }
    Card(
        modifier = modifier.then(Modifier.aspectRatio(1f)).homeClaySurface(homeClayColorForMime(file.mimeType), RoundedCornerShape(26.dp)).clayPress(onClick),
        shape = RoundedCornerShape(26.dp),
        colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier
                    .size(54.dp)
                    .homeClaySurface(homeClayColorForMime(file.mimeType), RoundedCornerShape(17.dp), 8.dp),
                shape = RoundedCornerShape(17.dp),
                color = androidx.compose.ui.graphics.Color.Transparent,
                shadowElevation = 0.dp
            ) {
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap,
                        contentDescription = file.fileName,
                        modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(17.dp)),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            icon,
                            contentDescription = file.fileName,
                            modifier = Modifier.size(27.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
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
        modifier = modifier.homeClaySurface(homeClayColorForCategory(label), RoundedCornerShape(24.dp)).clayPress(onClick),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(9.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Surface(
                modifier = Modifier
                    .size(52.dp)
                    .homeClaySurface(homeClayColorForCategory(label), RoundedCornerShape(18.dp), 7.dp),
                shape = RoundedCornerShape(18.dp),
                color = androidx.compose.ui.graphics.Color.Transparent,
                shadowElevation = 0.dp
            ) {
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap,
                        contentDescription = selectedFile?.fileName,
                        modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(18.dp)),
                        contentScale = ContentScale.Crop
                    )
                } else {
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
