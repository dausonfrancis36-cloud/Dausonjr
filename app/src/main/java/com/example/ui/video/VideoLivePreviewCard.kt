package com.example.ui.video

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RenderEffect
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.view.Surface
import android.view.TextureView
import android.view.View
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.domain.video.VideoEditMath
import com.example.domain.video.VideoFilterPreset
import com.example.domain.video.VideoPlaybackMode
import com.example.domain.video.VideoTimelineSegment
import com.example.domain.video.VideoTrimMath
import com.example.domain.video.VideoWatermarkCorner
import com.example.ui.theme.LocalStudioColors
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * Prominent, pinned GPU-accelerated Live Video Preview built on TextureView + MediaPlayer.
 * Supports real-time non-destructive preview of:
 * - Crop/Zoom, Pan, 90° Rotation, Horizontal/Vertical Flip, Aspect Ratio framing
 * - Color Filters, Brightness, Contrast, Saturation, Temperature (ColorMatrix)
 * - Variable Playback Speed (PlaybackParams) & synchronized Audio Volume / Mute / Fades
 * - Text Overlays and Watermark rendered directly over the live video frame
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VideoLivePreviewCard(
    activeSegment: VideoTimelineSegment,
    clipOffsetMs: Long,
    timelinePositionMs: Long,
    totalTimelineDurationMs: Long,
    playbackMode: VideoPlaybackMode,
    isPlaying: Boolean,
    pollIntervalMs: Long,
    seekRequest: VideoSeekRequest?,
    maxViewportHeight: Dp,
    onSeekConsumed: (Long) -> Unit,
    onPlayerProgress: (segmentId: String, sourcePositionMs: Long) -> Unit,
    onPlayingChanged: (Boolean) -> Unit,
    onPlaybackError: (String) -> Unit,
    onJumpToStart: () -> Unit,
    onJumpToEnd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val studioColors = LocalStudioColors.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val edits = activeSegment.edits

    var textureViewRef by remember { mutableStateOf<TextureView?>(null) }
    var mediaPlayerRef by remember { mutableStateOf<MediaPlayer?>(null) }
    var surfaceRef by remember { mutableStateOf<Surface?>(null) }
    var loadedUri by remember { mutableStateOf<String?>(null) }
    var isPrepared by remember { mutableStateOf(false) }
    var sourceAspect by remember(activeSegment.sourceUri) {
        val ratio = if (activeSegment.width > 0 && activeSegment.height > 0) {
            val rotated90 = activeSegment.effectiveRotationDegrees % 180 != 0
            val w = if (rotated90) activeSegment.height else activeSegment.width
            val h = if (rotated90) activeSegment.width else activeSegment.height
            (w.toFloat() / h.toFloat()).coerceIn(0.45f, 2.35f)
        } else {
            16f / 9f
        }
        mutableFloatStateOf(ratio)
    }

    val colorMatrixValues = remember(
        edits.filterPreset,
        edits.brightness,
        edits.contrast,
        edits.saturation,
        edits.temperature,
    ) {
        VideoEditMath.buildColorMatrixValues(edits)
    }

    val hardwarePaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }

    fun applyColorFilterToView(tv: TextureView?) {
        if (tv == null) return
        if (!edits.hasColorEdits) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                tv.setRenderEffect(null)
            }
            hardwarePaint.colorFilter = null
            runCatching { tv.setLayerPaint(null) }
            tv.invalidate()
            return
        }
        val filter = ColorMatrixColorFilter(ColorMatrix(colorMatrixValues))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            tv.setRenderEffect(RenderEffect.createColorFilterEffect(filter))
        } else {
            hardwarePaint.colorFilter = filter
            runCatching {
                tv.setLayerType(View.LAYER_TYPE_HARDWARE, hardwarePaint)
                tv.setLayerPaint(hardwarePaint)
            }
            tv.invalidate()
        }
    }

    fun releasePlayer() {
        val mp = mediaPlayerRef
        mediaPlayerRef = null
        loadedUri = null
        isPrepared = false
        if (mp != null) {
            runCatching { if (mp.isPlaying) mp.stop() }
            runCatching { mp.release() }
        }
    }

    fun prepareUriIfNeeded(surface: Surface?, uriString: String) {
        if (surface == null || !surface.isValid) return
        if (loadedUri == uriString && mediaPlayerRef != null) return

        releasePlayer()
        loadedUri = uriString
        isPrepared = false

        val mp = MediaPlayer()
        mediaPlayerRef = mp
        runCatching {
            mp.setSurface(surface)
            mp.setDataSource(context, Uri.parse(uriString))
            mp.setOnPreparedListener { player ->
                if (mediaPlayerRef !== player) return@setOnPreparedListener
                isPrepared = true
                val w = player.videoWidth
                val h = player.videoHeight
                if (w > 0 && h > 0) {
                    val rotated90 = activeSegment.effectiveRotationDegrees % 180 != 0
                    val effW = if (rotated90) h else w
                    val effH = if (rotated90) w else h
                    sourceAspect = (effW.toFloat() / effH.toFloat()).coerceIn(0.45f, 2.35f)
                }
                val gain = VideoEditMath.effectiveAudioVolume(edits, clipOffsetMs, activeSegment.durationMs)
                runCatching { player.setVolume(gain, gain) }
                val targetSeek = seekRequest?.takeIf { it.sourceUri == uriString }?.sourcePositionMs
                    ?: activeSegment.trimStartMs
                runCatching { player.seekTo(targetSeek.toInt()) }
            }
            mp.setOnCompletionListener {
                onPlayerProgress(activeSegment.id, activeSegment.trimEndMs)
            }
            mp.setOnErrorListener { _, what, extra ->
                isPrepared = false
                onPlayingChanged(false)
                onPlaybackError("Android MediaPlayer error ($what/$extra). Format may not be playable on this device.")
                true
            }
            mp.prepareAsync()
        }.onFailure { err ->
            isPrepared = false
            onPlaybackError(err.localizedMessage ?: "Unable to open video URI.")
        }
    }

    // Re-apply GPU color filter immediately whenever color sliders or preset change
    LaunchedEffect(textureViewRef, colorMatrixValues, edits.hasColorEdits) {
        applyColorFilterToView(textureViewRef)
    }

    // Keep audio volume/mute/fade updated in real time
    LaunchedEffect(
        isPrepared,
        edits.volume,
        edits.isMuted,
        edits.fadeInMs,
        edits.fadeOutMs,
        clipOffsetMs,
        activeSegment.durationMs,
    ) {
        val mp = mediaPlayerRef ?: return@LaunchedEffect
        if (!isPrepared) return@LaunchedEffect
        val gain = VideoEditMath.effectiveAudioVolume(edits, clipOffsetMs, activeSegment.durationMs)
        runCatching { mp.setVolume(gain, gain) }
    }

    // Pause cleanly on background lifecycle events
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                mediaPlayerRef?.let { mp ->
                    runCatching { if (mp.isPlaying) mp.pause() }
                }
                onPlayingChanged(false)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Release MediaPlayer & Surface cleanly on screen dispose
    DisposableEffect(Unit) {
        onDispose {
            releasePlayer()
            runCatching { surfaceRef?.release() }
            surfaceRef = null
            textureViewRef = null
        }
    }

    // Trigger source switch when active clip URI changes
    LaunchedEffect(activeSegment.sourceUri, surfaceRef) {
        prepareUriIfNeeded(surfaceRef, activeSegment.sourceUri)
    }

    // Execute explicit seek requests (scrubber, trim sliders, split, delete, jump)
    LaunchedEffect(seekRequest?.id, isPrepared, loadedUri) {
        val req = seekRequest ?: return@LaunchedEffect
        val mp = mediaPlayerRef ?: return@LaunchedEffect
        if (isPrepared && loadedUri == req.sourceUri) {
            runCatching { mp.seekTo(req.sourcePositionMs.toInt()) }
            onSeekConsumed(req.id)
        }
    }

    // Synchronize play/pause, variable speed, fade envelope, and timeline polling
    LaunchedEffect(
        isPlaying,
        isPrepared,
        activeSegment.id,
        activeSegment.sourceUri,
        activeSegment.trimStartMs,
        activeSegment.trimEndMs,
        edits.speed,
        playbackMode,
        pollIntervalMs,
    ) {
        val mp = mediaPlayerRef ?: return@LaunchedEffect
        if (!isPrepared || loadedUri != activeSegment.sourceUri) return@LaunchedEffect

        if (isPlaying) {
            val pos = runCatching { mp.currentPosition.toLong() }.getOrDefault(activeSegment.trimStartMs)
            if (pos < activeSegment.trimStartMs || pos >= activeSegment.trimEndMs - 60L) {
                runCatching { mp.seekTo(activeSegment.trimStartMs.toInt()) }
            }
            runCatching {
                val params = mp.playbackParams
                params.speed = edits.speed.coerceIn(0.25f, 2.5f)
                mp.playbackParams = params
            }
            val startGain = VideoEditMath.effectiveAudioVolume(edits, clipOffsetMs, activeSegment.durationMs)
            runCatching { mp.setVolume(startGain, startGain) }
            runCatching { mp.start() }

            while (true) {
                delay(pollIntervalMs.coerceIn(50L, 250L))
                val now = runCatching { mp.currentPosition.toLong() }.getOrDefault(activeSegment.trimStartMs)
                val offset = (now - activeSegment.trimStartMs).coerceIn(0L, activeSegment.durationMs)
                val gain = VideoEditMath.effectiveAudioVolume(edits, offset, activeSegment.durationMs)
                runCatching { mp.setVolume(gain, gain) }
                onPlayerProgress(activeSegment.id, now)
            }
        } else {
            runCatching { if (mp.isPlaying) mp.pause() }
        }
    }

    // Compute live preview framing aspect ratio from user preset or source aspect
    val frameAspect = remember(edits.aspectRatio, sourceAspect, edits.rotationDegrees) {
        edits.aspectRatio.ratio ?: run {
            val base = if (edits.rotationDegrees % 180 != 0) 1f / sourceAspect else sourceAspect
            base.coerceIn(0.45f, 2.35f)
        }
    }

    Surface(
        color = Color(0xFF07090F),
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        modifier = modifier.testTag("video_live_preview_card"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // Prominent Video Stage
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 148.dp, max = maxViewportHeight)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.Black),
                contentAlignment = Alignment.Center,
            ) {
                val maxW = maxWidth
                val maxH = maxHeight
                val stageAspect = if (maxH.value > 0f) maxW.value / maxH.value else 16f / 9f
                val frameModifier = if (frameAspect >= stageAspect) {
                    Modifier.fillMaxWidth().aspectRatio(frameAspect)
                } else {
                    Modifier.fillMaxHeight().aspectRatio(frameAspect)
                }

                // Cropped/Framed Viewport holding live transformed video + overlays
                Box(
                    modifier = frameModifier
                        .clipToBounds()
                        .background(Color(0xFF0E1118))
                        .testTag("video_live_preview_frame"),
                    contentAlignment = Alignment.Center,
                ) {
                    AndroidView(
                        factory = { ctx ->
                            TextureView(ctx).apply {
                                textureViewRef = this
                                isOpaque = false
                                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                    override fun onSurfaceTextureAvailable(
                                        surfaceTexture: SurfaceTexture,
                                        width: Int,
                                        height: Int,
                                    ) {
                                        val s = Surface(surfaceTexture)
                                        surfaceRef = s
                                        applyColorFilterToView(this@apply)
                                        prepareUriIfNeeded(s, activeSegment.sourceUri)
                                    }

                                    override fun onSurfaceTextureSizeChanged(
                                        surfaceTexture: SurfaceTexture,
                                        width: Int,
                                        height: Int,
                                    ) = Unit

                                    override fun onSurfaceTextureDestroyed(surfaceTexture: SurfaceTexture): Boolean {
                                        releasePlayer()
                                        runCatching { surfaceRef?.release() }
                                        surfaceRef = null
                                        return true
                                    }

                                    override fun onSurfaceTextureUpdated(surfaceTexture: SurfaceTexture) = Unit
                                }
                            }
                        },
                        update = { tv ->
                            textureViewRef = tv
                            applyColorFilterToView(tv)
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                val zoom = edits.cropZoom.coerceIn(1f, 2.5f)
                                scaleX = zoom * if (edits.flipHorizontal) -1f else 1f
                                scaleY = zoom * if (edits.flipVertical) -1f else 1f
                                rotationZ = edits.rotationDegrees.toFloat()
                                val maxPanX = size.width * ((zoom - 1f) * 0.5f)
                                val maxPanY = size.height * ((zoom - 1f) * 0.5f)
                                translationX = edits.panX.coerceIn(-1f, 1f) * maxPanX
                                translationY = edits.panY.coerceIn(-1f, 1f) * maxPanY
                            }
                            .testTag("video_trim_preview_player"),
                    )

                    // Live Text Overlays synced inside framed canvas
                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val canvasW = constraints.maxWidth.toFloat()
                        val canvasH = constraints.maxHeight.toFloat()
                        edits.textOverlays.forEachIndexed { index, overlay ->
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("video_preview_text_overlay_$index"),
                            ) {
                                val px = ((overlay.offsetXFraction - 0.5f) * canvasW * 0.72f).roundToInt()
                                val py = ((overlay.offsetYFraction - 0.5f) * canvasH * 0.78f).roundToInt()
                                Surface(
                                    color = if (overlay.hasBackground) {
                                        Color.Black.copy(alpha = 0.58f * overlay.opacity.coerceIn(0.1f, 1f))
                                    } else {
                                        Color.Transparent
                                    },
                                    shape = RoundedCornerShape(6.dp),
                                    modifier = Modifier
                                        .align(Alignment.Center)
                                        .offset { IntOffset(px, py) }
                                        .alpha(overlay.opacity.coerceIn(0.1f, 1f)),
                                ) {
                                    Text(
                                        text = overlay.text,
                                        color = Color(overlay.colorArgb.toInt()),
                                        fontSize = overlay.sizeSp.coerceIn(10f, 44f).sp,
                                        fontWeight = FontWeight.SemiBold,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    )
                                }
                            }
                        }

                        // Live Watermark Overlay
                        if (edits.watermark.enabled && edits.watermark.text.isNotBlank()) {
                            val wmAlign = when (edits.watermark.corner) {
                                VideoWatermarkCorner.TOP_START -> Alignment.TopStart
                                VideoWatermarkCorner.TOP_END -> Alignment.TopEnd
                                VideoWatermarkCorner.BOTTOM_START -> Alignment.BottomStart
                                VideoWatermarkCorner.BOTTOM_END -> Alignment.BottomEnd
                            }
                            Text(
                                text = edits.watermark.text,
                                color = Color.White.copy(alpha = edits.watermark.opacity.coerceIn(0.15f, 1f)),
                                fontSize = edits.watermark.sizeSp.coerceIn(9f, 24f).sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .align(wmAlign)
                                    .padding(8.dp)
                                    .background(Color.Black.copy(alpha = 0.28f), RoundedCornerShape(4.dp))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                                    .testTag("video_preview_watermark"),
                            )
                        }
                    }

                    if (!isPrepared) {
                        CircularProgressIndicator(
                            color = studioColors.videoAccent,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                }

                // Active Live-Edit Status Badges (Top-Left)
                val badges = remember(edits, playbackMode, isPlaying) {
                    buildList {
                        if (playbackMode == VideoPlaybackMode.SELECTED_CLIP && isPlaying) add("TRIM PREVIEW")
                        if (edits.filterPreset != VideoFilterPreset.ORIGINAL) add(edits.filterPreset.label.uppercase())
                        if (edits.hasSpeedEdits) add(VideoEditMath.formatSpeed(edits.speed))
                        if (edits.isMuted) add("MUTED")
                        if (edits.aspectRatio.ratio != null) add(edits.aspectRatio.label)
                        if (edits.rotationDegrees != 0) add("${edits.rotationDegrees}°")
                    }
                }
                if (badges.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(6.dp)
                            .testTag("video_live_edit_badges"),
                    ) {
                        badges.take(4).forEach { badge ->
                            Surface(
                                color = Color.Black.copy(alpha = 0.72f),
                                shape = RoundedCornerShape(4.dp),
                                border = BorderStroke(0.5.dp, studioColors.videoAccent.copy(alpha = 0.55f)),
                            ) {
                                Text(
                                    text = badge,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = studioColors.videoAccent,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                }
            }

            // Compact Playback Transport Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = VideoTrimMath.formatTrimTimestamp(timelinePositionMs),
                    style = MaterialTheme.typography.labelMedium,
                    color = studioColors.videoAccent,
                    modifier = Modifier.testTag("video_playback_position_text"),
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = onJumpToStart,
                        enabled = isPrepared,
                        modifier = Modifier.testTag("video_trim_jump_start_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipPrevious,
                            contentDescription = "Jump to clip start",
                            tint = Color.White,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    Surface(
                        onClick = { if (isPrepared) onPlayingChanged(!isPlaying) },
                        shape = MaterialTheme.shapes.extraLarge,
                        color = if (isPrepared) studioColors.videoAccent else Color.White.copy(alpha = 0.16f),
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("video_trim_play_pause_button"),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (isPlaying) "Pause preview" else "Play timeline preview",
                                tint = if (isPrepared) Color(0xFF0A0D14) else Color.White.copy(alpha = 0.55f),
                                modifier = Modifier.size(26.dp),
                            )
                        }
                    }
                    IconButton(
                        onClick = onJumpToEnd,
                        enabled = isPrepared,
                        modifier = Modifier.testTag("video_trim_jump_end_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = "Jump to clip end",
                            tint = Color.White,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }

                Text(
                    text = VideoTrimMath.formatTrimTimestamp(totalTimelineDurationMs),
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.72f),
                    modifier = Modifier.testTag("video_total_duration_text"),
                )
            }
        }
    }
}
