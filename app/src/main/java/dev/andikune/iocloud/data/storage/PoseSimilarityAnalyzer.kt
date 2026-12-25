package dev.andikune.iocloud.data.storage

import android.content.Context
import android.net.Uri
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.pose.PoseDetection
import com.google.mlkit.vision.pose.PoseLandmark
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.sqrt

/**
 * Offline pose grouping from thumbnails already present in iOCLOUD's cache.
 * It stores only normalized body-joint coordinates in a bounded in-memory cache.
 * It does not inspect facial landmarks or identify people.
 */
object PoseSimilarityAnalyzer {
    private const val MAX_CANDIDATES = 12
    private const val MAX_CACHE_ENTRIES = 180
    private const val POSE_DISTANCE_LIMIT = 0.18f
    private const val MIN_SHARED_LANDMARKS = 8

    private val landmarkTypes = intArrayOf(
        PoseLandmark.LEFT_SHOULDER,
        PoseLandmark.RIGHT_SHOULDER,
        PoseLandmark.LEFT_ELBOW,
        PoseLandmark.RIGHT_ELBOW,
        PoseLandmark.LEFT_WRIST,
        PoseLandmark.RIGHT_WRIST,
        PoseLandmark.LEFT_HIP,
        PoseLandmark.RIGHT_HIP,
        PoseLandmark.LEFT_KNEE,
        PoseLandmark.RIGHT_KNEE,
        PoseLandmark.LEFT_ANKLE,
        PoseLandmark.RIGHT_ANKLE
    )

    private val signatureCache = object : LinkedHashMap<String, FloatArray?>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, FloatArray?>?): Boolean =
            size > MAX_CACHE_ENTRIES
    }

    suspend fun buildGroups(
        context: Context,
        files: List<CloudFileRecord>,
        thumbnailsByCloudId: Map<String, String>
    ): List<HighlightGroup> = withContext(Dispatchers.IO) {
        val candidates = files.asSequence()
            .filter { it.deletedAt == null && (it.mimeType.startsWith("image/") || it.mimeType.startsWith("video/")) }
            .mapNotNull { file ->
                val path = thumbnailsByCloudId[file.id] ?: return@mapNotNull null
                val thumbnail = File(path)
                if (!thumbnail.isFile || thumbnail.length() <= 0L) return@mapNotNull null
                Triple(file, thumbnail, cacheKey(file.id, thumbnail))
            }
            .sortedByDescending { it.first.createdAt }
            .take(MAX_CANDIDATES)
            .toList()

        if (candidates.isEmpty()) return@withContext emptyList()

        val uncached = candidates.filter { (_, _, key) ->
            synchronized(signatureCache) { !signatureCache.containsKey(key) }
        }
        if (uncached.isNotEmpty()) {
            val detector = PoseDetection.getClient(
                PoseDetectorOptions.Builder()
                    .setDetectorMode(PoseDetectorOptions.SINGLE_IMAGE_MODE)
                    .build()
            )
            try {
                uncached.forEach { (_, thumbnail, key) ->
                    val signature = runCatching {
                        val input = InputImage.fromFilePath(context, Uri.fromFile(thumbnail))
                        val pose = Tasks.await(detector.process(input), 12, TimeUnit.SECONDS)
                        signatureFromLandmarks(pose.allPoseLandmarks)
                    }.getOrNull()
                    synchronized(signatureCache) { signatureCache[key] = signature }
                }
            } finally {
                detector.close()
            }
        }

        val detected = candidates.mapNotNull { (file, _, key) ->
            val signature = synchronized(signatureCache) { signatureCache[key] }
            signature?.let { file to it }
        }
        createGroups(detected)
    }

    private fun cacheKey(fileId: String, file: File): String =
        "$fileId:${file.length()}:${file.lastModified()}"

    private fun signatureFromLandmarks(landmarks: List<PoseLandmark>): FloatArray? {
        val byType = landmarks.associateBy { it.landmarkType }
        val points = landmarkTypes.map { type ->
            val landmark = byType[type]
            if (landmark == null || landmark.inFrameLikelihood < 0.35f) null
            else landmark.position.x to landmark.position.y
        }
        val valid = points.filterNotNull()
        if (valid.size < MIN_SHARED_LANDMARKS) return null

        val centerX = valid.map { it.first }.average().toFloat()
        val centerY = valid.map { it.second }.average().toFloat()
        val scale = valid.maxOf { (x, y) ->
            maxOf(kotlin.math.abs(x - centerX), kotlin.math.abs(y - centerY))
        }.coerceAtLeast(1f)

        return FloatArray(landmarkTypes.size * 2) { index ->
            val point = points[index / 2] ?: return@FloatArray Float.NaN
            if (index % 2 == 0) (point.first - centerX) / scale
            else (point.second - centerY) / scale
        }
    }

    internal fun poseDistance(first: FloatArray, second: FloatArray): Float? {
        if (first.size != second.size || first.size % 2 != 0) return null
        var total = 0f
        var count = 0
        for (index in first.indices step 2) {
            val ax = first[index]
            val ay = first[index + 1]
            val bx = second[index]
            val by = second[index + 1]
            if (ax.isFinite() && ay.isFinite() && bx.isFinite() && by.isFinite()) {
                total += sqrt((ax - bx) * (ax - bx) + (ay - by) * (ay - by))
                count++
            }
        }
        if (count < MIN_SHARED_LANDMARKS) return null
        return total / count
    }

    private fun createGroups(detected: List<Pair<CloudFileRecord, FloatArray>>): List<HighlightGroup> {
        val remaining = detected.toMutableList()
        val groups = mutableListOf<HighlightGroup>()
        while (remaining.isNotEmpty() && groups.size < 2) {
            val seed = remaining.removeAt(0)
            val matches = remaining.filter { candidate ->
                (poseDistance(seed.second, candidate.second) ?: Float.MAX_VALUE) <= POSE_DISTANCE_LIMIT
            }
            if (matches.isEmpty()) continue
            remaining.removeAll(matches.toSet())
            val members = (listOf(seed) + matches)
                .map { it.first }
                .distinctBy { it.id }
                .sortedByDescending { it.createdAt }
            if (members.size >= 2) {
                groups += HighlightGroup(
                    id = "pose:${members.first().id}",
                    title = "Pose serupa",
                    subtitle = "${members.size} foto dan video dengan posisi tubuh serupa",
                    files = members,
                    kind = HighlightGroup.Kind.POSE
                )
            }
        }
        return groups
    }
}