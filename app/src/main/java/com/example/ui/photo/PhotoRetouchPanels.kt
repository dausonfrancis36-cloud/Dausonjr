package com.example.ui.photo

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.model.NormalizedStrokePoint
import com.example.domain.model.PhotoBlurMode
import com.example.domain.model.PhotoBlurState
import com.example.domain.model.PhotoBlurStroke
import com.example.domain.model.PhotoRetouchDefaults
import com.example.domain.model.RedEyeCorrection
import com.example.ui.theme.LocalStudioColors
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Interactive touch overlay for Red-Eye Removal (tap to fix) and Blur Effect
 * (draggable background focus circle or selective blur/eraser brush).
 */
@Composable
internal fun PhotoRetouchGestureOverlay(
    activeTab: PhotoToolTab,
    redEyeCorrections: List<RedEyeCorrection>,
    blur: PhotoBlurState,
    blurBrushSizeFraction: Float,
    blurIsEraser: Boolean,
    onAddRedEye: (Float, Float) -> Unit,
    onMoveBlurFocusLive: (Float, Float) -> Unit,
    onCommitBlurStroke: (PhotoBlurStroke) -> Unit,
    onCommitDraft: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accentColor = LocalStudioColors.current.photoAccent
    val latestTab by rememberUpdatedState(activeTab)
    val latestBlur by rememberUpdatedState(blur)
    val latestBrushSize by rememberUpdatedState(blurBrushSizeFraction)
    val latestIsEraser by rememberUpdatedState(blurIsEraser)
    val latestOnAddRedEye by rememberUpdatedState(onAddRedEye)
    val latestOnMoveFocus by rememberUpdatedState(onMoveBlurFocusLive)
    val latestOnCommitStroke by rememberUpdatedState(onCommitBlurStroke)
    val latestOnCommitDraft by rememberUpdatedState(onCommitDraft)

    var activeStroke by remember { mutableStateOf<PhotoBlurStroke?>(null) }
    var draggingFocus by remember { mutableStateOf(false) }

    val gestureModifier = modifier
        .pointerInput(Unit) {
            detectTapGestures { tap ->
                val w = size.width.toFloat().coerceAtLeast(1f)
                val h = size.height.toFloat().coerceAtLeast(1f)
                val nx = (tap.x / w).coerceIn(0f, 1f)
                val ny = (tap.y / h).coerceIn(0f, 1f)
                when (latestTab) {
                    PhotoToolTab.RED_EYE -> latestOnAddRedEye(nx, ny)
                    PhotoToolTab.BLUR -> {
                        if (latestIsEraser || latestBlur.mode == PhotoBlurMode.SELECTIVE) {
                            latestOnCommitStroke(
                                PhotoBlurStroke(
                                    id = "blr_${System.nanoTime()}",
                                    points = listOf(NormalizedStrokePoint(nx, ny)),
                                    sizeFraction = latestBrushSize,
                                    isEraser = latestIsEraser,
                                )
                            )
                        } else {
                            latestOnMoveFocus(nx, ny)
                            latestOnCommitDraft()
                        }
                    }
                    else -> Unit
                }
            }
        }
        .pointerInput(Unit) {
            detectDragGestures(
                onDragStart = { start ->
                    if (latestTab != PhotoToolTab.BLUR) return@detectDragGestures
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    val h = size.height.toFloat().coerceAtLeast(1f)
                    val nx = (start.x / w).coerceIn(0f, 1f)
                    val ny = (start.y / h).coerceIn(0f, 1f)
                    if (latestIsEraser || latestBlur.mode == PhotoBlurMode.SELECTIVE) {
                        draggingFocus = false
                        activeStroke = PhotoBlurStroke(
                            id = "blr_${System.nanoTime()}",
                            points = listOf(NormalizedStrokePoint(nx, ny)),
                            sizeFraction = latestBrushSize,
                            isEraser = latestIsEraser,
                        )
                    } else {
                        draggingFocus = true
                        latestOnMoveFocus(nx, ny)
                    }
                },
                onDragEnd = {
                    val finished = activeStroke
                    if (finished != null) {
                        activeStroke = null
                        latestOnCommitStroke(finished)
                    } else if (draggingFocus) {
                        draggingFocus = false
                        latestOnCommitDraft()
                    }
                },
                onDragCancel = {
                    activeStroke = null
                    draggingFocus = false
                },
                onDrag = { change, _ ->
                    if (latestTab != PhotoToolTab.BLUR) return@detectDragGestures
                    change.consume()
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    val h = size.height.toFloat().coerceAtLeast(1f)
                    val nx = (change.position.x / w).coerceIn(0f, 1f)
                    val ny = (change.position.y / h).coerceIn(0f, 1f)
                    val current = activeStroke
                    if (current != null) {
                        activeStroke = current.copy(points = current.points + NormalizedStrokePoint(nx, ny))
                    } else if (draggingFocus) {
                        latestOnMoveFocus(nx, ny)
                    }
                },
            )
        }

    Canvas(
        modifier = gestureModifier
            .fillMaxSize()
            .testTag("photo_retouch_overlay"),
    ) {
        val shortSide = min(size.width, size.height).coerceAtLeast(1f)
        val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)

        if (activeTab == PhotoToolTab.RED_EYE) {
            redEyeCorrections.forEach { corr ->
                val radiusPx = (corr.radiusFraction * shortSide).coerceAtLeast(6f)
                val center = Offset(corr.x * size.width, corr.y * size.height)
                drawCircle(
                    color = accentColor,
                    radius = radiusPx,
                    center = center,
                    style = Stroke(width = 1.5.dp.toPx(), pathEffect = dash),
                )
            }
        } else if (activeTab == PhotoToolTab.BLUR) {
            if (blur.mode == PhotoBlurMode.BACKGROUND && !blurIsEraser) {
                val center = Offset(blur.focusX * size.width, blur.focusY * size.height)
                val focusR = (blur.focusRadius * shortSide).coerceAtLeast(12f)
                drawCircle(
                    color = Color.White.copy(alpha = 0.85f),
                    radius = focusR,
                    center = center,
                    style = Stroke(width = 2.dp.toPx(), pathEffect = dash),
                )
                drawCircle(
                    color = accentColor,
                    radius = 5.dp.toPx(),
                    center = center,
                )
            }

            val live = activeStroke
            if (live != null && live.points.isNotEmpty()) {
                val strokeColor = if (live.isEraser) {
                    Color(0xFFF59E0B).copy(alpha = 0.50f)
                } else {
                    Color(0xFF38BDF8).copy(alpha = 0.42f)
                }
                val diameter = (live.sizeFraction * shortSide).coerceAtLeast(8f)
                if (live.points.size == 1) {
                    val pt = live.points.first()
                    drawCircle(
                        color = strokeColor,
                        radius = diameter * 0.5f,
                        center = Offset(pt.x * size.width, pt.y * size.height),
                    )
                } else {
                    val path = Path().apply {
                        val first = live.points.first()
                        moveTo(first.x * size.width, first.y * size.height)
                        for (i in 1 until live.points.size) {
                            val pt = live.points[i]
                            lineTo(pt.x * size.width, pt.y * size.height)
                        }
                    }
                    drawPath(
                        path = path,
                        color = strokeColor,
                        style = Stroke(
                            width = diameter,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                        ),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RedEyePanel(
    correctionCount: Int,
    radiusFraction: Float,
    strength: Float,
    canUndo: Boolean,
    canRedo: Boolean,
    onRadiusChange: (Float) -> Unit,
    onStrengthChange: (Float) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onClearAll: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Red-Eye Removal",
                style = MaterialTheme.typography.labelLarge,
                color = LocalStudioColors.current.photoAccent,
            )
            Text(
                text = "$correctionCount spot(s)",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Text(
            text = "Tap directly on each red eye in the photo preview. Only flash-red tones inside each ring are corrected so skin and bright catchlights stay natural.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            OutlinedButton(
                onClick = onUndo,
                enabled = canUndo,
                modifier = Modifier.testTag("photo_redeye_undo_button"),
            ) {
                Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = stringResource(R.string.photo_undo), modifier = Modifier.size(16.dp))
                Spacer(Modifier.size(4.dp))
                Text("Undo")
            }
            OutlinedButton(
                onClick = onRedo,
                enabled = canRedo,
                modifier = Modifier.testTag("photo_redeye_redo_button"),
            ) {
                Icon(Icons.AutoMirrored.Rounded.Redo, contentDescription = stringResource(R.string.photo_redo), modifier = Modifier.size(16.dp))
                Spacer(Modifier.size(4.dp))
                Text("Redo")
            }
            TextButton(
                onClick = onClearAll,
                enabled = correctionCount > 0,
                modifier = Modifier.testTag("photo_redeye_clear_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteSweep,
                    contentDescription = stringResource(R.string.photo_redeye_clear),
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.size(4.dp))
                Text("Clear All")
            }
        }

        OverlaySliderRow(
            label = "Selection Size",
            valueText = "${(radiusFraction * 100f).roundToInt()}%",
            value = radiusFraction,
            valueRange = PhotoRetouchDefaults.MIN_RED_EYE_RADIUS..PhotoRetouchDefaults.MAX_RED_EYE_RADIUS,
            onValueChange = onRadiusChange,
            onValueChangeFinished = {},
            testTag = "photo_redeye_size_slider",
        )

        OverlaySliderRow(
            label = "Correction Strength",
            valueText = "${(strength * 100f).roundToInt()}%",
            value = strength,
            valueRange = PhotoRetouchDefaults.MIN_RED_EYE_STRENGTH..PhotoRetouchDefaults.MAX_RED_EYE_STRENGTH,
            onValueChange = onStrengthChange,
            onValueChangeFinished = {},
            testTag = "photo_redeye_strength_slider",
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BlurEffectPanel(
    blur: PhotoBlurState,
    brushSizeFraction: Float,
    isEraser: Boolean,
    canUndo: Boolean,
    canRedo: Boolean,
    onSelectMode: (PhotoBlurMode) -> Unit,
    onIntensityLive: (Float) -> Unit,
    onFocusRadiusLive: (Float) -> Unit,
    onBrushSizeChange: (Float) -> Unit,
    onSetEraser: (Boolean) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onClearStrokes: () -> Unit,
    onResetBlur: () -> Unit,
    onCommitDraft: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Blur Effect",
                style = MaterialTheme.typography.labelLarge,
                color = LocalStudioColors.current.photoAccent,
            )
            TextButton(
                onClick = onResetBlur,
                enabled = blur != PhotoBlurState(),
                modifier = Modifier.testTag("photo_blur_reset_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.RestartAlt,
                    contentDescription = stringResource(R.string.photo_blur_clear),
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.size(4.dp))
                Text("Reset")
            }
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FilterChip(
                selected = blur.mode == PhotoBlurMode.BACKGROUND,
                onClick = { onSelectMode(PhotoBlurMode.BACKGROUND) },
                leadingIcon = { Icon(Icons.Rounded.CenterFocusStrong, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("Background") },
                modifier = Modifier.testTag("photo_blur_mode_background"),
            )
            FilterChip(
                selected = blur.mode == PhotoBlurMode.SELECTIVE,
                onClick = { onSelectMode(PhotoBlurMode.SELECTIVE) },
                leadingIcon = { Icon(Icons.Rounded.BlurOn, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("Selective Brush") },
                modifier = Modifier.testTag("photo_blur_mode_selective"),
            )
        }

        Text(
            text = when {
                isEraser -> "Drag across blurred areas on the preview to erase blur cleanly."
                blur.mode == PhotoBlurMode.BACKGROUND -> "Drag the focus circle on the preview to keep your subject sharp while blurring the background."
                else -> "Paint directly on the preview to blur selected areas."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        OverlaySliderRow(
            label = "Blur Intensity",
            valueText = "${(blur.intensity * 100f).roundToInt()}%",
            value = blur.intensity,
            valueRange = 0f..1f,
            onValueChange = onIntensityLive,
            onValueChangeFinished = onCommitDraft,
            testTag = "photo_blur_intensity_slider",
        )

        if (blur.mode == PhotoBlurMode.BACKGROUND && !isEraser) {
            OverlaySliderRow(
                label = "Focus Area",
                valueText = "${(blur.focusRadius * 100f).roundToInt()}%",
                value = blur.focusRadius,
                valueRange = PhotoRetouchDefaults.MIN_BLUR_FOCUS_RADIUS..PhotoRetouchDefaults.MAX_BLUR_FOCUS_RADIUS,
                onValueChange = onFocusRadiusLive,
                onValueChangeFinished = onCommitDraft,
                testTag = "photo_blur_focus_radius_slider",
            )
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FilterChip(
                selected = !isEraser,
                onClick = { onSetEraser(false) },
                leadingIcon = {
                    Icon(
                        imageVector = if (blur.mode == PhotoBlurMode.BACKGROUND) Icons.Rounded.CenterFocusStrong else Icons.Rounded.Brush,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
                label = { Text(if (blur.mode == PhotoBlurMode.BACKGROUND) "Focus" else "Blur Brush") },
                modifier = Modifier.testTag("photo_blur_tool_primary"),
            )
            FilterChip(
                selected = isEraser,
                onClick = { onSetEraser(true) },
                leadingIcon = { Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("Eraser") },
                modifier = Modifier.testTag("photo_blur_tool_eraser"),
            )
            OutlinedButton(
                onClick = onUndo,
                enabled = canUndo,
                modifier = Modifier.testTag("photo_blur_undo_button"),
            ) {
                Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = stringResource(R.string.photo_undo), modifier = Modifier.size(16.dp))
                Spacer(Modifier.size(4.dp))
                Text("Undo")
            }
            OutlinedButton(
                onClick = onRedo,
                enabled = canRedo,
                modifier = Modifier.testTag("photo_blur_redo_button"),
            ) {
                Icon(Icons.AutoMirrored.Rounded.Redo, contentDescription = stringResource(R.string.photo_redo), modifier = Modifier.size(16.dp))
                Spacer(Modifier.size(4.dp))
                Text("Redo")
            }
        }

        if (isEraser || blur.mode == PhotoBlurMode.SELECTIVE) {
            OverlaySliderRow(
                label = if (isEraser) "Eraser Size" else "Brush Size",
                valueText = "${(brushSizeFraction * 100f).roundToInt()}%",
                value = brushSizeFraction,
                valueRange = PhotoRetouchDefaults.MIN_BLUR_BRUSH_SIZE..PhotoRetouchDefaults.MAX_BLUR_BRUSH_SIZE,
                onValueChange = onBrushSizeChange,
                onValueChangeFinished = {},
                testTag = "photo_blur_brush_size_slider",
            )
        }

        if (blur.strokes.isNotEmpty()) {
            TextButton(
                onClick = onClearStrokes,
                modifier = Modifier.testTag("photo_blur_clear_strokes_button"),
            ) {
                Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.size(4.dp))
                Text("Clear Brush Strokes (${blur.strokes.size})")
            }
        }
    }
}
