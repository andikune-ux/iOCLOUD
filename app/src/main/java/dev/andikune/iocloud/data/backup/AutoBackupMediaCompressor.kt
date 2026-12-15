package dev.andikune.iocloud.data.backup

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.exifinterface.media.ExifInterface
import androidx.core.content.FileProvider
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.effect.Presentation
import androidx.media3.transformer.AudioEncoderSettings
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Creates a temporary medium-quality copy; the original source is never modified. */
@OptIn(androidx.media3.common.util.UnstableApi::class)
object AutoBackupMediaCompressor {

    data class PreparedMedia(val uri: Uri, val temporaryFile: File?)

    suspend fun prepare(
        context: Context,
        sourceUri: Uri,
        mimeType: String,
        originalSizeBytes: Long,
        quality: String
    ): PreparedMedia {
        if (quality != AutoBackupDatabase.QUALITY_MEDIUM) {
            return PreparedMedia(sourceUri, null)
        }
        val directory = File(context.filesDir, "iocloud/auto_backup")
        if (!directory.exists() && !directory.mkdirs()) {
            return PreparedMedia(sourceUri, null)
        }
        val output = when {
            mimeType.startsWith("image/") && mimeType != "image/gif" ->
                compressImage(context, sourceUri, directory)
            mimeType.startsWith("video/") ->
                compressVideo(context, sourceUri, directory)
            else -> null
        } ?: return PreparedMedia(sourceUri, null)

        if (!output.isFile || output.length() <= 0L ||
            (originalSizeBytes > 0L && output.length() >= originalSizeBytes)
        ) {
            output.delete()
            return PreparedMedia(sourceUri, null)
        }
        return PreparedMedia(uriForFile(context, output), output)
    }

    fun uriForFile(context: Context, file: File): Uri =
        FileProvider.getUriForFile(
            context,
            context.packageName + ".fileprovider",
            file
        )

    private fun compressImage(context: Context, uri: Uri, directory: File): File? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val boundsStream = context.contentResolver.openInputStream(uri) ?: return null
        boundsStream.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while (max(bounds.outWidth / sample, bounds.outHeight / sample) > MAX_IMAGE_DIMENSION) {
            sample *= 2
        }
        val bitmap = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null

        val orientation = context.contentResolver.openInputStream(uri)?.use {
            ExifInterface(it).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } ?: ExifInterface.ORIENTATION_NORMAL
        val degrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        val rotated = if (degrees != 0f) {
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply {
                postRotate(degrees)
            }, true).also { if (it !== bitmap) bitmap.recycle() }
        } else bitmap

        val output = File(directory, UUID.randomUUID().toString() + if (rotated.hasAlpha()) ".webp" else ".jpg")
        FileOutputStream(output).use { stream ->
            val format = if (rotated.hasAlpha()) {
                if (android.os.Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY
                else Bitmap.CompressFormat.WEBP
            } else Bitmap.CompressFormat.JPEG
            check(rotated.compress(format, IMAGE_QUALITY, stream)) { "Kompresi foto gagal." }
            stream.fd.sync()
        }
        rotated.recycle()
        output
    }.getOrNull()

    private suspend fun compressVideo(context: Context, uri: Uri, directory: File): File? {
        val retriever = MediaMetadataRetriever()
        val metadata = runCatching {
            retriever.setDataSource(context, uri)
            val rawWidth = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
            val rawHeight = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            val inputBitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull()
            if (rawWidth == null || rawHeight == null || rawWidth <= 0 || rawHeight <= 0) null
            else {
                val width = if (rotation % 180 != 0) rawHeight else rawWidth
                val height = if (rotation % 180 != 0) rawWidth else rawHeight
                Triple(width, height, inputBitrate)
            }
        }.getOrNull()
        retriever.release()
        val (width, height, inputBitrate) = metadata ?: return null

        val scale = min(1.0, MAX_VIDEO_DIMENSION.toDouble() / max(width, height).toDouble())
        val outputWidth = evenDimension((width * scale).roundToInt())
        val outputHeight = evenDimension((height * scale).roundToInt())
        val requestedBitrate = (inputBitrate ?: DEFAULT_VIDEO_BITRATE)
            .coerceAtMost(MAX_VIDEO_BITRATE)
            .coerceAtLeast(MIN_VIDEO_BITRATE)
        val output = File(directory, UUID.randomUUID().toString() + ".mp4")
        val presentation = Presentation.createForWidthAndHeight(
            outputWidth,
            outputHeight,
            Presentation.LAYOUT_SCALE_TO_FIT
        )
        val editedMedia = EditedMediaItem.Builder(MediaItem.fromUri(uri))
            .setEffects(Effects(emptyList(), listOf(presentation)))
            .build()

        val completed = runCatching {
            transcode(context, editedMedia, output, requestedBitrate)
        }.getOrDefault(false)
        if (!completed || !output.isFile || output.length() <= 0L) {
            output.delete()
            return null
        }
        return output
    }

    private suspend fun transcode(
        context: Context,
        editedMedia: EditedMediaItem,
        output: File,
        videoBitrate: Int
    ): Boolean = suspendCancellableCoroutine { continuation ->
        val mainHandler = Handler(Looper.getMainLooper())
        var transformer: Transformer? = null
        continuation.invokeOnCancellation {
            mainHandler.post { runCatching { transformer?.cancel() } }
        }
        mainHandler.post {
            if (!continuation.isActive) return@post
            try {
                val encoderFactory = DefaultEncoderFactory.Builder(context)
                    .setRequestedVideoEncoderSettings(
                        VideoEncoderSettings.Builder().setBitrate(videoBitrate).build()
                    )
                    .setRequestedAudioEncoderSettings(
                        AudioEncoderSettings.Builder().setBitrate(AUDIO_BITRATE).build()
                    )
                    .build()
                val listener = object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        if (continuation.isActive) continuation.resume(true)
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException
                    ) {
                        if (continuation.isActive) continuation.resume(false)
                    }
                }
                transformer = Transformer.Builder(context)
                    .setLooper(Looper.getMainLooper())
                    .setVideoMimeType(MimeTypes.VIDEO_H264)
                    .setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .setEncoderFactory(encoderFactory)
                    .addListener(listener)
                    .build()
                transformer?.start(editedMedia, output.absolutePath)
            } catch (_: Exception) {
                if (continuation.isActive) continuation.resume(false)
            }
        }
    }

    private fun evenDimension(value: Int): Int =
        value.coerceAtLeast(2).let { if (it % 2 == 0) it else it - 1 }

    private const val MAX_IMAGE_DIMENSION = 2560
    private const val IMAGE_QUALITY = 86
    private const val MAX_VIDEO_DIMENSION = 1280
    private const val DEFAULT_VIDEO_BITRATE = 1_800_000
    private const val MAX_VIDEO_BITRATE = 2_500_000
    private const val MIN_VIDEO_BITRATE = 650_000
    private const val AUDIO_BITRATE = 128_000
}
