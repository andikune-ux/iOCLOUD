package dev.andikune.iocloud.data.storage

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.media.MediaScannerConnection
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File
import java.util.Locale

object DownloadLocationManager {
    private const val ROOT = "iOCLOUD"
    @android.annotation.TargetApi(Build.VERSION_CODES.Q)
    private fun collection() = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    fun category(fileName: String, mimeType: String?): String {
        val name = fileName.substringAfterLast('/').lowercase(Locale.ROOT)
        val mime = mimeType.orEmpty().lowercase(Locale.ROOT)
        return when {
            name.endsWith(".apk") || mime.contains("android.package-archive") -> "Pembaruan Aplikasi"
            mime.startsWith("video/") || hasExt(name, "mp4", "mkv", "webm", "avi", "mov", "3gp", "m4v") -> "Video"
            mime.startsWith("image/") || hasExt(name, "jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif", "avif") -> "Foto"
            mime.startsWith("audio/") || hasExt(name, "mp3", "m4a", "aac", "ogg", "opus", "wav", "flac", "wma") -> "Audio"
            mime.startsWith("text/") || mime.contains("pdf") || mime.contains("word") || mime.contains("excel") || mime.contains("powerpoint") || mime.contains("zip") || mime.contains("compressed") || hasExt(name, "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "rtf", "csv", "zip", "rar", "7z") -> "Dokumen"
            else -> "Lainnya"
        }
    }

    private fun hasExt(name: String, vararg extensions: String) = extensions.any { name.endsWith(".$it") }

    fun createDestination(context: Context, originalName: String, mimeType: String?): Uri {
        val safeName = originalName.substringAfterLast('/').replace("/", "_").replace("\\", "_").replace(":", "_").replace("*", "_").replace("?", "_").replace("\"", "_").replace("<", "_").replace(">", "_").replace("|", "_").trim().ifBlank { "file-iocloud" }
        val folder = category(safeName, mimeType)
        return when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> createSharedStorageDestination(context, safeName, folder)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> createMediaStoreDestination(context, safeName, mimeType, folder)
            else -> createLegacyDestination(context, safeName, folder)
        }
    }

    private fun createMediaStoreDestination(context: Context, name: String, mimeType: String?, folder: String): Uri {
        val relativePath = "$ROOT/$folder/"
        val finalName = uniqueName(context, name, relativePath)
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, finalName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType?.takeIf { it.isNotBlank() } ?: "application/octet-stream")
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        return context.contentResolver.insert(collection(), values) ?: error("Folder tujuan iOCLOUD gagal dibuat.")
    }

    private fun uniqueName(context: Context, name: String, relativePath: String): String {
        fun exists(candidate: String): Boolean {
            val selection = MediaStore.MediaColumns.RELATIVE_PATH + "=? AND " + MediaStore.MediaColumns.DISPLAY_NAME + "=? "
            return context.contentResolver.query(collection(), arrayOf(MediaStore.MediaColumns._ID), selection, arrayOf(relativePath, candidate), null)?.use { it.moveToFirst() } ?: false
        }
        if (!exists(name)) return name
        val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
        val base = name.substring(0, dot)
        val ext = name.substring(dot)
        var index = 2
        while (exists("$base ($index)$ext")) index++
        return "$base ($index)$ext"
    }

    @android.annotation.TargetApi(Build.VERSION_CODES.R)
    @Suppress("DEPRECATION")
    private fun createSharedStorageDestination(context: Context, name: String, folder: String): Uri {
        if (!Environment.isExternalStorageManager()) {
            val appSettings = Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(appSettings) }.onFailure {
                runCatching {
                    context.startActivity(
                        Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            }
            error("Aktifkan akses semua file untuk iOCLOUD, lalu ulangi unduhan.")
        }
        return createFileProviderDestination(context, name, folder)
    }

    @Suppress("DEPRECATION")
    private fun createLegacyDestination(context: Context, name: String, folder: String): Uri {
        check(ContextCompat.checkSelfPermission(context, android.Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED) { "Izin penyimpanan belum diberikan." }
        return createFileProviderDestination(context, name, folder)
    }

    @Suppress("DEPRECATION")
    private fun createFileProviderDestination(context: Context, name: String, folder: String): Uri {
        val directory = File(Environment.getExternalStorageDirectory(), "$ROOT/$folder")
        check(directory.exists() || directory.mkdirs()) { "Folder Penyimpanan internal/iOCLOUD/$folder gagal dibuat." }
        val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
        val base = name.substring(0, dot)
        val ext = name.substring(dot)
        var target = File(directory, name)
        var index = 2
        while (target.exists()) target = File(directory, "$base ($index)$ext").also { index++ }
        check(target.createNewFile()) { "File tujuan gagal dibuat." }
        return FileProvider.getUriForFile(context, context.packageName + ".fileprovider", target)
    }

    fun publish(context: Context, uri: Uri) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && uri.authority == MediaStore.AUTHORITY) {
            val values = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            context.contentResolver.update(uri, values, null, null)
            return
        }
        run {
            val metadata = runCatching {
                context.contentResolver.query(
                    uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME, MediaStore.MediaColumns.MIME_TYPE),
                    null, null, null
                )?.use { cursor ->
                    if (!cursor.moveToFirst()) null else {
                        val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val mimeIndex = cursor.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
                        (if (nameIndex >= 0) cursor.getString(nameIndex) else null) to
                            (if (mimeIndex >= 0) cursor.getString(mimeIndex) else null)
                    }
                }
            }.getOrNull()
            val name = metadata?.first?.takeIf { it.isNotBlank() } ?: return
            val folder = category(name, metadata.second)
            @Suppress("DEPRECATION")
            val file = File(Environment.getExternalStorageDirectory(), "$ROOT/$folder/$name")
            if (file.isFile) {
                MediaScannerConnection.scanFile(
                    context, arrayOf(file.absolutePath), arrayOf(metadata.second), null
                )
            }
        }
    }

    fun discard(context: Context, uri: Uri) {
        if (uri.authority == context.packageName + ".fileprovider") {
            val segments = uri.pathSegments
            if (segments.firstOrNull() == "public_iocloud" && segments.size >= 2) {
                @Suppress("DEPRECATION")
                val target = File(
                    Environment.getExternalStorageDirectory(),
                    "$ROOT" + File.separator + segments.drop(1).joinToString(File.separator)
                )
                runCatching { target.delete() }
                return
            }
        }
        runCatching { context.contentResolver.delete(uri, null, null) }
    }
}