package dev.andikune.iocloud.ui.screens

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import dev.andikune.iocloud.data.storage.HighlightGroup
import dev.andikune.iocloud.data.storage.CloudFileRecord
import dev.andikune.iocloud.data.telegram.TelegramTdlibDataSource
import dev.andikune.iocloud.data.telegram.TelegramVideoCache
import kotlinx.coroutines.delay
import java.io.File

private const val HIGHLIGHT_PHOTO_DURATION_MS = 5_000L

@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
@Composable
internal fun HighlightStoryViewer(
    group: HighlightGroup,
    channelChatId: Long?,
    thumbnailPaths: Map<String, String>,
    previewImagePath: String?,
    previewFileName: String,
    muted: Boolean,
    onMutedChange: (Boolean) -> Unit,
    onPreviewImage: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var currentIndex by remember(group.id) { mutableIntStateOf(0) }
    var photoElapsedMs by remember(group.id) { mutableLongStateOf(0L) }
    var videoPositionMs by remember(group.id) { mutableLongStateOf(0L) }
    var videoDurationMs by remember(group.id) { mutableLongStateOf(0L) }
    var paused by remember(group.id) { mutableStateOf(false) }
    val currentFile = group.files.getOrNull(currentIndex) ?: run {
        LaunchedEffect(group.id) { onDismiss() }
        return
    }
    val isVideo = currentFile.mimeType.startsWith("video/")
    val next: () -> Unit = {
        if (currentIndex < group.files.lastIndex) {
            currentIndex++
            photoElapsedMs = 0L
            videoPositionMs = 0L
            videoDurationMs = 0L
            paused = false
        } else {
            onDismiss()
        }
    }
    val previous: () -> Unit = {
        if (currentIndex > 0) {
            currentIndex--
            photoElapsedMs = 0L
            videoPositionMs = 0L
            videoDurationMs = 0L
            paused = false
        } else {
            photoElapsedMs = 0L
            videoPositionMs = 0L
            videoDurationMs = 0L
            paused = false
        }
    }

    val player = remember(currentFile.id, channelChatId, isVideo) {
        if (!isVideo || channelChatId == null || currentFile.telegramFileId <= 0) {
            null
        } else {
            runCatching {
                val extension = currentFile.fileName.substringAfterLast('.', "")
                    .takeIf { it.isNotBlank() }
                val fileSegment = currentFile.telegramFileId.toString() +
                    (extension?.let { ".$it" } ?: "")
                val mediaUri = Uri.parse(
                    "telegram://media/$channelChatId/${currentFile.telegramMessageId}/$fileSegment"
                )
                val upstream = TelegramTdlibDataSource.Factory()
                val cacheFactory = CacheDataSource.Factory()
                    .setCache(TelegramVideoCache.get(context))
                    .setUpstreamDataSourceFactory(upstream)
                    .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                ExoPlayer.Builder(context).build().apply {
                    volume = if (muted) 0f else 1f
                    setMediaSource(
                        ProgressiveMediaSource.Factory(cacheFactory)
                            .createMediaSource(MediaItem.fromUri(mediaUri))
                    )
                    prepare()
                    playWhenReady = true
                }
            }.getOrNull()
        }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) next()
            }
        }
        player?.addListener(listener)
        onDispose {
            player?.removeListener(listener)
            player?.release()
        }
    }

    LaunchedEffect(currentFile.id, isVideo) {
        if (!isVideo) onPreviewImage(currentFile.id)
    }

    LaunchedEffect(player, muted) {
        player?.volume = if (muted) 0f else 1f
    }

    LaunchedEffect(currentFile.id, player, paused) {
        if (isVideo && player != null) {
            if (paused) player.pause() else player.play()
            while (true) {
                videoPositionMs = player.currentPosition.coerceAtLeast(0L)
                videoDurationMs = player.duration.takeIf { it > 0L } ?: 0L
                delay(100L)
            }
        } else if (!isVideo) {
            while (photoElapsedMs < HIGHLIGHT_PHOTO_DURATION_MS) {
                if (!paused) {
                    photoElapsedMs = (photoElapsedMs + 50L).coerceAtMost(HIGHLIGHT_PHOTO_DURATION_MS)
                }
                delay(50L)
            }
            next()
        }
    }

    val progress = if (isVideo) {
        if (videoDurationMs > 0L) (videoPositionMs.toFloat() / videoDurationMs).coerceIn(0f, 1f) else 0f
    } else {
        (photoElapsedMs.toFloat() / HIGHLIGHT_PHOTO_DURATION_MS).coerceIn(0f, 1f)
    }
    val imagePath = if (previewFileName == currentFile.fileName && !previewImagePath.isNullOrBlank()) {
        previewImagePath
    } else {
        thumbnailPaths[currentFile.id]
    }
    val bitmap = remember(imagePath) {
        imagePath?.let { path ->
            runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        var verticalDrag by remember(currentFile.id) { mutableFloatStateOf(0f) }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .pointerInput(currentFile.id) {
                    detectVerticalDragGestures(
                        onVerticalDrag = { _, amount -> verticalDrag += amount },
                        onDragEnd = {
                            if (verticalDrag > 90f) onDismiss()
                            verticalDrag = 0f
                        },
                        onDragCancel = { verticalDrag = 0f }
                    )
                }
                .padding(horizontal = 12.dp, vertical = 12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                group.files.forEachIndexed { index, _ ->
                    val segmentProgress = when {
                        index < currentIndex -> 1f
                        index > currentIndex -> 0f
                        else -> progress
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(3.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.30f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(segmentProgress)
                                .background(Color.White)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        group.title,
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                    Text(
                        "${currentIndex + 1} / ${group.files.size} · ${currentFile.fileName}",
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 10.sp,
                        maxLines = 1
                    )
                }
                if (isVideo) {
                    IconButton(
                        onClick = { onMutedChange(!muted) },
                        modifier = Modifier.size(42.dp)
                    ) {
                        Icon(
                            if (muted) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp,
                            contentDescription = if (muted) "Aktifkan suara video" else "Bisukan video",
                            tint = Color.White
                        )
                    }
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(42.dp)) {
                    Icon(Icons.Filled.Close, contentDescription = "Tutup Highlight", tint = Color.White)
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .pointerInput(currentFile.id, paused) {
                        detectTapGestures(
                            onPress = {
                                tryAwaitRelease()
                                if (paused) {
                                    paused = false
                                    player?.play()
                                }
                            },
                            onLongPress = {
                                paused = true
                                player?.pause()
                            },
                            onTap = { position ->
                                if (position.x < size.width / 2f) previous() else next()
                            }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                if (isVideo && player != null) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { viewContext ->
                            PlayerView(viewContext).apply {
                                this.player = player
                                useController = false
                                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                                setShutterBackgroundColor(android.graphics.Color.BLACK)
                            }
                        },
                        update = { it.player = player }
                    )
                } else if (bitmap != null) {
                    Image(
                        bitmap = bitmap,
                        contentDescription = currentFile.fileName,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit
                    )
                } else {
                    Text(
                        if (isVideo) "Video sedang disiapkan…" else "Foto sedang dimuat…",
                        color = Color.White.copy(alpha = 0.75f),
                        fontSize = 13.sp
                    )
                }
                if (paused) {
                    Text("Dijeda", color = Color.White, fontSize = 12.sp)
                }
            }

            Spacer(Modifier.height(8.dp))
            Text(
                "Ketuk kanan/kiri untuk berpindah · Tahan untuk jeda · Geser ke bawah untuk keluar",
                modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                color = Color.White.copy(alpha = 0.65f),
                fontSize = 9.sp
            )
        }
    }
}
