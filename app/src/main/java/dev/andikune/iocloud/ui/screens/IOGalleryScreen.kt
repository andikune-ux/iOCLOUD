package dev.andikune.iocloud.ui.screens

import dev.andikune.iocloud.ui.components.clayButton
import dev.andikune.iocloud.ui.components.clayBackdrop
import dev.andikune.iocloud.ui.components.claySurface
import dev.andikune.iocloud.ui.components.clayPress

import android.Manifest
import android.content.ContentUris
import android.content.Intent
import android.net.Uri
import android.content.pm.PackageManager
import android.webkit.MimeTypeMap
import android.widget.Toast
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ThumbnailUtils
import android.os.CancellationSignal
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items as lazyItems
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Slideshow
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.outlined.VideoFile
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class LocalMediaItem(
    val uri: Uri,
    val name: String,
    val mimeType: String,
    val dateAdded: Long,
    val folderKey: String,
    val folderName: String,
    val isVideo: Boolean
)

private data class LocalMediaFolder(
    val key: String,
    val name: String,
    val count: Int,
    val thumbnailUri: Uri,
    val thumbnailIsVideo: Boolean
)

private fun galleryPermissions(): Array<String> = when {
    Build.VERSION.SDK_INT >= 34 -> arrayOf(
        Manifest.permission.READ_MEDIA_IMAGES,
        Manifest.permission.READ_MEDIA_VIDEO,
        Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
    )
    Build.VERSION.SDK_INT >= 33 -> arrayOf(
        Manifest.permission.READ_MEDIA_IMAGES,
        Manifest.permission.READ_MEDIA_VIDEO
    )
    else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
}

private fun hasGalleryAccess(context: android.content.Context): Boolean {
    fun granted(permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    return when {
        Build.VERSION.SDK_INT >= 34 ->
            granted(Manifest.permission.READ_MEDIA_IMAGES) ||
                granted(Manifest.permission.READ_MEDIA_VIDEO) ||
                granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        Build.VERSION.SDK_INT >= 33 ->
            granted(Manifest.permission.READ_MEDIA_IMAGES) || granted(Manifest.permission.READ_MEDIA_VIDEO)
        else -> granted(Manifest.permission.READ_EXTERNAL_STORAGE)
    }
}

private fun queryLocalMedia(context: android.content.Context): List<LocalMediaItem> {
    val resolver = context.contentResolver
    val result = mutableListOf<LocalMediaItem>()

    fun readCollection(collection: Uri, isVideo: Boolean) {
        fun granted(permission: String) =
            ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
        val canRead = when {
            Build.VERSION.SDK_INT >= 34 -> granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) ||
                granted(if (isVideo) Manifest.permission.READ_MEDIA_VIDEO else Manifest.permission.READ_MEDIA_IMAGES)
            Build.VERSION.SDK_INT >= 33 ->
                granted(if (isVideo) Manifest.permission.READ_MEDIA_VIDEO else Manifest.permission.READ_MEDIA_IMAGES)
            else -> granted(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        if (!canRead) return

        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.DATE_ADDED,
            MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
            MediaStore.Images.Media.BUCKET_ID
        ) + if (Build.VERSION.SDK_INT >= 29) arrayOf(MediaStore.MediaColumns.RELATIVE_PATH) else emptyArray()

        resolver.query(
            collection,
            projection,
            null,
            null,
            "${MediaStore.MediaColumns.DATE_ADDED} ASC"
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val nameColumn = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
            val mimeColumn = cursor.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
            val dateColumn = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_ADDED)
            val bucketNameColumn = cursor.getColumnIndex(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
            val bucketIdColumn = cursor.getColumnIndex(MediaStore.Images.Media.BUCKET_ID)
            val relativePathColumn = if (Build.VERSION.SDK_INT >= 29) {
                cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
            } else -1

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idColumn)
                val bucketName = bucketNameColumn.takeIf { it >= 0 }?.let { cursor.getString(it) }
                    ?.takeIf { it.isNotBlank() } ?: "Tanpa folder"
                val relativePath = relativePathColumn.takeIf { it >= 0 }?.let { cursor.getString(it) }
                    ?.takeIf { it.isNotBlank() }
                val bucketId = bucketIdColumn.takeIf { it >= 0 }?.let { cursor.getString(it) }
                val folderKey = relativePath ?: bucketId ?: bucketName
                result += LocalMediaItem(
                    uri = ContentUris.withAppendedId(collection, id),
                    name = nameColumn.takeIf { it >= 0 }?.let { cursor.getString(it) } ?: "",
                    mimeType = mimeColumn.takeIf { it >= 0 }?.let { cursor.getString(it) }
                        ?: if (isVideo) "video/*" else "image/*",
                    dateAdded = dateColumn.takeIf { it >= 0 }?.let { cursor.getLong(it) } ?: 0L,
                    folderKey = folderKey,
                    folderName = bucketName,
                    isVideo = isVideo
                )
            }
        }
    }

    readCollection(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, false)
    readCollection(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true)
    return result.sortedBy { it.dateAdded }
}

private data class StorageBrowserEntry(val file: java.io.File, val isDirectory: Boolean)

private fun storageFileIcon(file: java.io.File): androidx.compose.ui.graphics.vector.ImageVector {
    val extension = file.extension.lowercase()
    return when {
        extension == "apk" -> Icons.Outlined.Android
        extension in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif") -> Icons.Outlined.Image
        extension in setOf("mp4", "mkv", "mov", "webm", "3gp", "avi", "m4v") -> Icons.Outlined.VideoFile
        extension in setOf("mp3", "m4a", "aac", "ogg", "wav", "flac", "opus") -> Icons.Outlined.MusicNote
        extension == "pdf" -> Icons.Outlined.PictureAsPdf
        extension in setOf("doc", "docx", "odt", "rtf") -> Icons.Outlined.Description
        extension in setOf("xls", "xlsx", "csv", "ods") -> Icons.Outlined.TableChart
        extension in setOf("ppt", "pptx", "odp") -> Icons.Outlined.Slideshow
        extension in setOf("zip", "rar", "7z", "tar", "gz") -> Icons.Outlined.Archive
        else -> Icons.Outlined.InsertDriveFile
    }
}

private fun loadStorageThumbnail(file: java.io.File): Bitmap? {
    val extension = file.extension.lowercase()
    val imageExtensions = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif")
    val videoExtensions = setOf("mp4", "mkv", "mov", "webm", "3gp", "avi", "m4v")
    return runCatching {
        when {
            extension in imageExtensions -> {
                if (Build.VERSION.SDK_INT >= 29) {
                    ThumbnailUtils.createImageThumbnail(file, Size(144, 144), CancellationSignal())
                } else {
                    BitmapFactory.decodeFile(file.absolutePath)?.let { source ->
                        val ratio = minOf(144f / source.width, 144f / source.height, 1f)
                        if (ratio < 1f) Bitmap.createScaledBitmap(source, (source.width * ratio).toInt().coerceAtLeast(1), (source.height * ratio).toInt().coerceAtLeast(1), true) else source
                    }
                }
            }
            extension in videoExtensions -> {
                if (Build.VERSION.SDK_INT >= 29) {
                    ThumbnailUtils.createVideoThumbnail(file, Size(144, 144), CancellationSignal())
                } else {
                    @Suppress("DEPRECATION")
                    ThumbnailUtils.createVideoThumbnail(file.absolutePath, MediaStore.Images.Thumbnails.MINI_KIND)
                }
            }
            else -> null
        }
    }.getOrNull()
}

private fun storageFileMimeType(file: java.io.File): String {
    val extension = file.extension.lowercase()
    return when (extension) {
        "apk" -> "application/vnd.android.package-archive"
        "doc" -> "application/msword"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "xls" -> "application/vnd.ms-excel"
        "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        "ppt" -> "application/vnd.ms-powerpoint"
        "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        "txt" -> "text/plain"
        "csv" -> "text/csv"
        "md" -> "text/markdown"
        "rtf" -> "application/rtf"
        "odt" -> "application/vnd.oasis.opendocument.text"
        "ods" -> "application/vnd.oasis.opendocument.spreadsheet"
        "odp" -> "application/vnd.oasis.opendocument.presentation"
        else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "*/*"
    }
}

private fun openStorageFileWithSystemApp(context: android.content.Context, file: java.io.File) {
    runCatching {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val mimeType = storageFileMimeType(file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Buka dengan"))
    }.onFailure {
        Toast.makeText(context, "Tidak ada aplikasi yang dapat membuka file ini.", Toast.LENGTH_SHORT).show()
    }
}

private fun hasInternalStorageAccess(context: android.content.Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Environment.isExternalStorageManager()
    } else {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_EXTERNAL_STORAGE
        ) == PackageManager.PERMISSION_GRANTED
    }
}

@Composable
private fun StorageFileThumbnail(entry: StorageBrowserEntry) {
    val thumbnail = remember(entry.file.absolutePath, entry.file.lastModified()) {
        mutableStateOf<Bitmap?>(null)
    }
    val bitmap by thumbnail
    LaunchedEffect(entry.file.absolutePath, entry.file.lastModified()) {
        thumbnail.value = withContext(Dispatchers.IO) {
            loadStorageThumbnail(entry.file)
        }
    }
    val extension = entry.file.extension.lowercase()
    val isVideo = extension in setOf("mp4", "mkv", "mov", "webm", "3gp", "avi", "m4v")
    Box(
        modifier = Modifier
            .size(42.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap!!.asImageBitmap(),
                contentDescription = "Thumbnail ${entry.file.name}",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            Icon(
                storageFileIcon(entry.file),
                contentDescription = entry.file.extension.uppercase().ifBlank { "File" },
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(25.dp)
            )
        }
        if (isVideo && bitmap != null) {
            Box(
                Modifier.align(Alignment.BottomEnd)
                    .padding(2.dp)
                    .background(Color.Black.copy(alpha = 0.72f), CircleShape)
                    .padding(2.dp)
            ) {
                Icon(
                    Icons.Outlined.PlayArrow,
                    contentDescription = "Video",
                    tint = Color(0xFFFFFFFF),
                    modifier = Modifier.size(12.dp)
                )
            }
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun InternalStorageBrowser() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val root = remember { Environment.getExternalStorageDirectory() }
    var currentDirectory by rememberSaveable { mutableStateOf(root.absolutePath) }
    var refreshToken by remember { mutableIntStateOf(0) }
    var hasAccess by remember { mutableStateOf(hasInternalStorageAccess(context)) }
    var isLoading by remember { mutableStateOf(false) }
    var entries by remember { mutableStateOf<List<StorageBrowserEntry>>(emptyList()) }
    var accessError by remember { mutableStateOf<String?>(null) }
    var previewFile by remember { mutableStateOf<java.io.File?>(null) }

    val settingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        hasAccess = hasInternalStorageAccess(context)
        refreshToken++
    }
    val legacyPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        hasAccess = hasInternalStorageAccess(context)
        refreshToken++
    }

    LaunchedEffect(currentDirectory, refreshToken, hasAccess) {
        if (!hasAccess) {
            entries = emptyList()
            return@LaunchedEffect
        }
        isLoading = true
        accessError = null
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val directory = java.io.File(currentDirectory).canonicalFile
                val children = directory.listFiles()
                    ?: throw SecurityException("Folder ini tidak dapat dibaca oleh Android.")
                children.asSequence()
                    .filterNot { it.isHidden }
                    .map { StorageBrowserEntry(it, it.isDirectory) }
                    .sortedWith(
                        compareBy<StorageBrowserEntry> { !it.isDirectory }
                            .thenBy { it.file.name.lowercase() }
                    )
                    .toList()
            }
        }
        result.onSuccess { entries = it }
            .onFailure {
                entries = emptyList()
                accessError = it.message ?: "Folder tidak dapat diakses."
            }
        isLoading = false
    }

    if (!hasAccess) {
        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.size(42.dp))
                Text("Izinkan akses penyimpanan internal", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
                        "Agar iOCLOUD dapat menampilkan folder asli seperti Android, DCIM, Pictures, dan Download, aktifkan izin akses semua file pada pengaturan aplikasi."
                    else
                        "iOCLOUD memerlukan izin penyimpanan untuk menampilkan folder dan file di perangkat.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium
                )
                Button(modifier = Modifier.clayButton(baseColor = Color(0xFFFFB59E)), onClick = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        val intent = Intent(
                            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                            Uri.parse("package:${context.packageName}")
                        )
                        runCatching { settingsLauncher.launch(intent) }.onFailure {
                            settingsLauncher.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                        }
                    } else {
                        legacyPermissionLauncher.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
                    }
                }, colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = Color(0xFF2E2A3F))) { Text("Berikan izin") }
            }
        }
        return
    }

    val currentFile = java.io.File(currentDirectory)
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (currentFile.canonicalPath != root.canonicalPath) {
                IconButton(modifier = Modifier.clayButton(baseColor = Color(0xFF9EC9F0)), onClick = {
                    currentDirectory = currentFile.parentFile?.absolutePath ?: root.absolutePath
                }) {
                    Icon(Icons.Outlined.ArrowBack, contentDescription = "Kembali ke folder sebelumnya")
                }
            } else {
                Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.padding(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    if (currentFile.canonicalPath == root.canonicalPath) "Penyimpanan internal" else currentFile.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1
                )
                Text(
                    currentFile.absolutePath.removePrefix(root.absolutePath).ifBlank { "/" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
            IconButton(modifier = Modifier.clayButton(baseColor = Color(0xFF7DD4A8)), onClick = { refreshToken++ }) {
                Icon(Icons.Outlined.Refresh, contentDescription = "Muat ulang folder")
            }
        }
        androidx.compose.material3.HorizontalDivider()
        when {
            isLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            accessError != null -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(
                    "Folder tidak dapat dibuka. Android mungkin membatasi akses ke direktori ini.\n\n${accessError}",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            entries.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Folder ini kosong", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 0.dp, top = 4.dp, end = 0.dp, bottom = 104.dp)
            ) {
                lazyItems(entries, key = { it.file.absolutePath }) { entry ->
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable {
                                if (entry.isDirectory) {
                                    scope.launch {
                                        val canOpen = withContext(Dispatchers.IO) {
                                            runCatching { entry.file.listFiles() != null }.getOrDefault(false)
                                        }
                                        if (canOpen) {
                                            currentDirectory = entry.file.absolutePath
                                        } else {
                                            Toast.makeText(
                                                context,
                                                "Izin akses diperlukan.",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    }
                                } else {
                                    val mimeType = storageFileMimeType(entry.file)
                                    if (mimeType.startsWith("image/") || mimeType.startsWith("video/")) {
                                        previewFile = entry.file
                                    } else {
                                        openStorageFileWithSystemApp(context, entry.file)
                                    }
                                }
                            }
                            .padding(horizontal = 16.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (entry.isDirectory) {
                            Icon(
                                Icons.Outlined.Folder,
                                contentDescription = "Folder",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(30.dp)
                            )
                        } else {
                            StorageFileThumbnail(entry)
                        }
                        Column(Modifier.weight(1f).padding(start = 14.dp)) {
                            Text(entry.file.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                            Text(
                                if (entry.isDirectory) "Folder" else android.text.format.Formatter.formatShortFileSize(context, entry.file.length()),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (entry.isDirectory) {
                            Icon(Icons.Outlined.FolderOpen, contentDescription = "Buka folder", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                }
            }
        }
    }
    previewFile?.let { file ->
        MediaPreviewDialog(
            path = "",
            videoFileId = null,
            videoSizeBytes = file.length(),
            videoChatId = null,
            videoMessageId = null,
            mimeType = storageFileMimeType(file),
            fileName = file.name,
            onDismiss = { previewFile = null },
            developerModeEnabled = false,
            localUri = Uri.fromFile(file)
        )
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun IOGalleryScreen(developerModeEnabled: Boolean) {
    val context = LocalContext.current
    var selectedTab by remember { mutableIntStateOf(0) }
    var selectedFolderKey by remember { mutableStateOf<String?>(null) }
    var refreshToken by remember { mutableIntStateOf(0) }
    var hasAccess by remember { mutableStateOf(hasGalleryAccess(context)) }
    var isLoading by remember { mutableStateOf(false) }
    var media by remember { mutableStateOf<List<LocalMediaItem>>(emptyList()) }
    var previewItem by remember { mutableStateOf<LocalMediaItem?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        hasAccess = hasGalleryAccess(context)
        refreshToken++
    }

    DisposableEffect(context) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                refreshToken++
            }
        }
        val images = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val videos = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        context.contentResolver.registerContentObserver(images, true, observer)
        context.contentResolver.registerContentObserver(videos, true, observer)
        onDispose {
            context.contentResolver.unregisterContentObserver(observer)
        }
    }

    LaunchedEffect(refreshToken, hasAccess) {
        hasAccess = hasGalleryAccess(context)
        if (hasAccess) {
            isLoading = true
            media = withContext(Dispatchers.IO) { runCatching { queryLocalMedia(context) }.getOrDefault(emptyList()) }
            isLoading = false
        } else {
            media = emptyList()
        }
    }

    val folders = remember(media) {
        media.groupBy { it.folderKey }.mapNotNull { (key, items) ->
            val newest = items.lastOrNull() ?: return@mapNotNull null
            LocalMediaFolder(key, newest.folderName, items.size, newest.uri, newest.isVideo)
        }.sortedBy { it.name.lowercase() }
    }
    val visibleMedia = remember(media, selectedFolderKey) {
        if (selectedFolderKey == null) media else media.filter { it.folderKey == selectedFolderKey }
    }
    val gridState = rememberLazyGridState()

    Column(Modifier.fillMaxSize().clayBackdrop(Color(0xFF7DD4A8))) {
        // Tiga navigasi memakai palet pastel iOGaleri, masing-masing berupa tombol clay timbul.
        val galleryTabColors = listOf(
            Color(0xFFB8A6FF), // lavender — Semua
            Color(0xFFFFB59E), // peach — Folder
            Color(0xFF9EC9F0)  // baby blue — File
        )
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf("Semua", "Folder", "File").forEachIndexed { index, label ->
                val selected = selectedTab == index
                val tabShape = RoundedCornerShape(20.dp)
                Tab(
                    modifier = Modifier.clayButton(
                        baseColor = galleryTabColors[index],
                        shape = tabShape,
                        elevation = if (selected) 11.dp else 7.dp
                    ).weight(1f),
                    selected = selected,
                    onClick = {
                        selectedTab = index
                        selectedFolderKey = null
                    },
                    text = {
                        Text(
                            label,
                            color = Color(0xFF2E2A3F),
                            fontSize = 13.sp,
                            fontWeight = if (selected) androidx.compose.ui.text.font.FontWeight.Bold else androidx.compose.ui.text.font.FontWeight.Medium
                        )
                    }
                )
            }
        }

        when (selectedTab) {
            0 -> {
                when {
                    !hasAccess -> PermissionPrompt {
                        permissionLauncher.launch(galleryPermissions())
                    }
                    isLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                    visibleMedia.isEmpty() -> EmptyGallery(onRefresh = { refreshToken++ })
                    else -> {
                        LaunchedEffect(visibleMedia.size) {
                            if (visibleMedia.isNotEmpty()) gridState.scrollToItem(visibleMedia.lastIndex)
                        }
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(3),
                            state = gridState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 4.dp, top = 4.dp, end = 4.dp, bottom = 104.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            items(visibleMedia, key = { it.uri.toString() }) { item ->
                                MediaGridThumbnail(item) { previewItem = item }
                            }
                        }
                    }
                }
            }
            1 -> {
                if (!hasAccess) {
                    PermissionPrompt { permissionLauncher.launch(galleryPermissions()) }
                } else if (selectedFolderKey != null) {
                    val folderMedia = visibleMedia
                    Column(Modifier.fillMaxSize()) {
                        Row(
                            Modifier.fillMaxWidth().clickable { selectedFolderKey = null }.padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text(
                                folders.firstOrNull { it.key == selectedFolderKey }?.name ?: "Folder",
                                modifier = Modifier.padding(start = 8.dp),
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                        if (folderMedia.isEmpty()) {
                            EmptyGallery(onRefresh = { refreshToken++ })
                        } else {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(3),
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 4.dp, top = 4.dp, end = 4.dp, bottom = 104.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                items(folderMedia, key = { it.uri.toString() }) { item ->
                                    MediaGridThumbnail(item) { previewItem = item }
                                }
                            }
                        }
                    }
                } else if (isLoading) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                } else if (folders.isEmpty()) {
                    EmptyGallery(onRefresh = { refreshToken++ })
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 10.dp, top = 10.dp, end = 10.dp, bottom = 104.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(folders, key = { it.key }) { folder ->
                            FolderCard(folder) { selectedFolderKey = folder.key }
                        }
                    }
                }
            }
            else -> InternalStorageBrowser()
        }
    }

    previewItem?.let { item ->
        MediaPreviewDialog(
            path = "",
            videoFileId = null,
            videoSizeBytes = 0L,
            videoChatId = null,
            videoMessageId = null,
            mimeType = item.mimeType,
            fileName = item.name,
            onDismiss = { previewItem = null },
            developerModeEnabled = developerModeEnabled,
            localUri = item.uri
        )
    }
}

@Composable
private fun MediaGridThumbnail(item: LocalMediaItem, onClick: () -> Unit) {
    val context = LocalContext.current
    val bitmapState = remember(item.uri) { mutableStateOf<Bitmap?>(null) }
    val bitmap by bitmapState
    LaunchedEffect(item.uri) {
        bitmapState.value = withContext(Dispatchers.IO) {
            runCatching {
                if (Build.VERSION.SDK_INT >= 29) {
                    context.contentResolver.loadThumbnail(item.uri, Size(360, 360), null)
                } else {
                    context.contentResolver.openInputStream(item.uri)?.use { input ->
                        BitmapFactory.decodeStream(input)
                    }
                }
            }.getOrNull()
        }
    }
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(RoundedCornerShape(7.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap!!.asImageBitmap(),
                contentDescription = item.name,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            Icon(Icons.Outlined.Image, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        if (item.isVideo) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .background(Color.Black.copy(alpha = 0.68f), CircleShape)
                    .padding(5.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.PlayArrow,
                    contentDescription = "Video",
                    tint = Color(0xFFFFFFFF),
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun FolderCard(folder: LocalMediaFolder, onClick: () -> Unit) {
    Card(
        modifier = Modifier.claySurface(androidx.compose.ui.graphics.Color(0xFF7DD4A8), RoundedCornerShape(30.dp)).clayPress(onClick),
        shape = RoundedCornerShape(30.dp),
        colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)) {
        Column(Modifier.fillMaxWidth().padding(8.dp)) {
            MediaGridThumbnail(
                LocalMediaItem(folder.thumbnailUri, folder.name, if (folder.thumbnailIsVideo) "video/*" else "image/*", 0L, folder.key, folder.name, folder.thumbnailIsVideo),
                onClick
            )
            Text(
                folder.name,
                modifier = Modifier.padding(top = 7.dp),
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                "${folder.count} media",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun PermissionPrompt(onGrant: () -> Unit) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Card(modifier = Modifier.claySurface(androidx.compose.ui.graphics.Color(0xFF7DD4A8), RoundedCornerShape(30.dp)), shape = RoundedCornerShape(30.dp), colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color.Transparent), elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)) {
            Column(
                Modifier.fillMaxWidth().padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(Icons.Outlined.Lock, contentDescription = null, modifier = Modifier.size(32.dp))
                Text("Izinkan akses foto dan video", style = MaterialTheme.typography.titleMedium)
                Text(
                    "iOGaleri memerlukan izin media agar dapat menampilkan foto dan video yang tersimpan di HP.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(modifier = Modifier.clayButton(baseColor = Color(0xFFF5B8D0)), onClick = onGrant, colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = Color(0xFF2E2A3F))) { Text("Izinkan akses") }
            }
        }
    }
}

@Composable
private fun EmptyGallery(onRefresh: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Outlined.Image, contentDescription = null, modifier = Modifier.size(36.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Belum ada foto atau video", style = MaterialTheme.typography.titleMedium)
            Button(modifier = Modifier.clayButton(baseColor = Color(0xFFF5D77A)), onClick = onRefresh, colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = Color(0xFF2E2A3F))) {
                Icon(Icons.Outlined.Refresh, contentDescription = null)
                Spacer(Modifier.size(6.dp))
                Text("Muat ulang")
            }
        }
    }
}
