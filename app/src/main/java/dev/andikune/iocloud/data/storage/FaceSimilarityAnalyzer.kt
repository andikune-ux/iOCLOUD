package dev.andikune.iocloud.data.storage

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.tensorflow.lite.Interpreter
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream
import javax.net.ssl.HttpsURLConnection
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Local-only person similarity for Highlights.
 *
 * Only existing local thumbnail files are inspected. The Qualcomm model archive is
 * downloaded once over HTTPS and kept in app-private storage. No media, face crops,
 * or embeddings are uploaded or persisted.
 */
object FaceSimilarityAnalyzer {
    private const val MODEL_URL =
        "https://qaihub-public-assets.s3.us-west-2.amazonaws.com/qai-hub-models/models/mobile_facenet/releases/v0.70.0/mobile_facenet-tflite-float.zip"
    private const val MODEL_DIRECTORY = "highlights-face"
    private const val MODEL_FILE_NAME = "mobilefacenet.tflite"
    private const val MAX_ARCHIVE_BYTES = 20L * 1024L * 1024L
    private const val MAX_MODEL_BYTES = 12L * 1024L * 1024L
    private const val MAX_SCAN_ITEMS = 100
    private const val INPUT_SIZE = 112
    private const val SIMILARITY_THRESHOLD = 0.68f

    suspend fun buildPersonGroups(
        context: Context,
        files: List<CloudFileRecord>,
        thumbnailsByCloudId: Map<String, String>
    ): List<HighlightGroup> = withContext(Dispatchers.IO) {
        val candidates = files.asSequence()
            .filter { it.deletedAt == null && (it.mimeType.startsWith("image/") || it.mimeType.startsWith("video/")) }
            .filter { thumbnailsByCloudId[it.id]?.let { path -> File(path).isFile } == true }
            .sortedByDescending { it.createdAt }
            .take(MAX_SCAN_ITEMS)
            .toList()
        if (candidates.size < 2) return@withContext emptyList()

        val model = runCatching { ensureModel(context) }.getOrNull()
            ?: return@withContext emptyList()
        val interpreter = runCatching {
            Interpreter(model, Interpreter.Options().setNumThreads(2))
        }.getOrNull() ?: return@withContext emptyList()

        val detector = FaceDetection.getClient(
            FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
                .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
                .build()
        )

        try {
            val inputShape = interpreter.getInputTensor(0).shape()
            if (inputShape.size != 4 || inputShape[1] != INPUT_SIZE ||
                inputShape[2] != INPUT_SIZE || inputShape[3] != 3 ||
                interpreter.getInputTensor(0).dataType() != org.tensorflow.lite.DataType.FLOAT32
            ) return@withContext emptyList()

            val outputCount = interpreter.getOutputTensor(0).numElements()
            if (outputCount !in 64..1024) return@withContext emptyList()

            val embeddings = mutableListOf<Pair<CloudFileRecord, FloatArray>>()
            for (file in candidates) {
                val path = thumbnailsByCloudId[file.id] ?: continue
                val bitmap = runCatching { BitmapFactory.decodeFile(path) }.getOrNull() ?: continue
                try {
                    val faces = runCatching {
                        Tasks.await(detector.process(InputImage.fromBitmap(bitmap, 0)), 25, TimeUnit.SECONDS)
                    }.getOrNull().orEmpty()
                    val face = faces.maxByOrNull { it.boundingBox.width().toLong() * it.boundingBox.height() }
                        ?: continue
                    val crop = cropFace(bitmap, face.boundingBox, face.headEulerAngleZ) ?: continue
                    try {
                        val vector = runCatching { embed(interpreter, crop, outputCount) }.getOrNull()
                        if (vector != null) embeddings += file to vector
                    } finally {
                        crop.recycle()
                    }
                } finally {
                    bitmap.recycle()
                }
            }
            buildGroups(embeddings)
        } finally {
            detector.close()
            interpreter.close()
        }
    }

    private fun ensureModel(context: Context): File {
        val directory = File(context.filesDir, MODEL_DIRECTORY).apply { mkdirs() }
        val model = File(directory, MODEL_FILE_NAME)
        if (model.isFile && model.length() > 100_000L) return model

        val connection = (URL(MODEL_URL).openConnection() as HttpsURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            requestMethod = "GET"
        }
        val temporary = File(directory, "$MODEL_FILE_NAME.tmp")
        try {
            connection.connect()
            check(connection.responseCode in 200..299) { "Model server returned HTTP ${connection.responseCode}" }
            check(connection.url.host == "qaihub-public-assets.s3.us-west-2.amazonaws.com") {
                "Unexpected model download host"
            }
            ZipInputStream(BufferedInputStream(connection.inputStream)).use { zip ->
                var totalBytes = 0L
                var entry = zip.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory && entry.name.endsWith(".tflite", ignoreCase = true)) {
                        FileOutputStream(temporary).use { output ->
                            val buffer = ByteArray(8192)
                            var count: Int
                            while (zip.read(buffer).also { count = it } > 0) {
                                totalBytes += count
                                check(totalBytes <= MAX_MODEL_BYTES) { "Face model archive entry is too large" }
                                output.write(buffer, 0, count)
                            }
                        }
                        break
                    }
                    entry = zip.nextEntry
                }
            }
            check(temporary.isFile && temporary.length() in 100_000L..MAX_MODEL_BYTES) {
                "A valid TFLite model was not found in the official archive"
            }
            if (model.exists()) model.delete()
            check(temporary.renameTo(model)) { "Unable to store the face model" }
            return model
        } finally {
            connection.disconnect()
            temporary.delete()
        }
    }

    private fun cropFace(source: Bitmap, bounds: android.graphics.Rect, angle: Float): Bitmap? =
        runCatching {
            val side = max(bounds.width(), bounds.height()).coerceAtLeast(1)
            val expanded = (side * 1.35f).toInt().coerceAtLeast(1)
            val centerX = bounds.centerX()
            val centerY = bounds.centerY()
            val left = (centerX - expanded / 2).coerceIn(0, source.width - 1)
            val top = (centerY - expanded / 2).coerceIn(0, source.height - 1)
            val right = (centerX + expanded / 2).coerceIn(left + 1, source.width)
            val bottom = (centerY + expanded / 2).coerceIn(top + 1, source.height)
            val raw = Bitmap.createBitmap(source, left, top, right - left, bottom - top)
            val rotated = if (kotlin.math.abs(angle) > 1f) {
                val matrix = Matrix().apply { postRotate(-angle) }
                Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true).also {
                    if (it !== raw) raw.recycle()
                }
            } else raw
            Bitmap.createScaledBitmap(rotated, INPUT_SIZE, INPUT_SIZE, true).also {
                if (it !== rotated) rotated.recycle()
            }
        }.getOrNull()

    private fun embed(interpreter: Interpreter, face: Bitmap, outputCount: Int): FloatArray? {
        val input = ByteBuffer.allocateDirect(INPUT_SIZE * INPUT_SIZE * 3 * 4)
            .order(ByteOrder.nativeOrder())
        for (y in 0 until INPUT_SIZE) {
            for (x in 0 until INPUT_SIZE) {
                val pixel = face.getPixel(x, y)
                input.putFloat(((pixel shr 16 and 0xFF) / 127.5f) - 1f)
                input.putFloat(((pixel shr 8 and 0xFF) / 127.5f) - 1f)
                input.putFloat(((pixel and 0xFF) / 127.5f) - 1f)
            }
        }
        input.rewind()
        val output = ByteBuffer.allocateDirect(outputCount * 4).order(ByteOrder.nativeOrder())
        interpreter.run(input, output)
        output.rewind()
        val values = FloatArray(outputCount)
        output.asFloatBuffer().get(values)
        val norm = sqrt(values.sumOf { (it * it).toDouble() }).toFloat()
        if (norm <= 0f || !norm.isFinite()) return null
        return FloatArray(values.size) { values[it] / norm }
    }

    private fun buildGroups(
        embeddings: List<Pair<CloudFileRecord, FloatArray>>
    ): List<HighlightGroup> {
        val remaining = embeddings.toMutableList()
        val groups = mutableListOf<HighlightGroup>()
        while (remaining.isNotEmpty() && groups.size < 3) {
            val seed = remaining.removeAt(0)
            val matches = remaining.filter { cosine(seed.second, it.second) >= SIMILARITY_THRESHOLD }
            if (matches.isEmpty()) continue
            remaining.removeAll(matches.toSet())
            val members = (listOf(seed) + matches).map { it.first }.distinctBy { it.id }
                .sortedByDescending { it.createdAt }
            if (members.size >= 2) {
                groups += HighlightGroup(
                    id = "person:${members.first().id}",
                    title = "Orang yang sama",
                    subtitle = "${members.size} foto dan video dengan wajah serupa",
                    files = members,
                    kind = HighlightGroup.Kind.PERSON
                )
            }
        }
        return groups
    }

    internal fun cosine(first: FloatArray, second: FloatArray): Float {
        if (first.size != second.size || first.isEmpty()) return -1f
        var dot = 0f
        for (index in first.indices) dot += first[index] * second[index]
        return dot
    }
}
