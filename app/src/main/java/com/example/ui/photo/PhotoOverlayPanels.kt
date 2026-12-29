package com.example.ui.photo

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatAlignLeft
import androidx.compose.material.icons.automirrored.rounded.FormatAlignRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FormatAlignCenter
import androidx.compose.material.icons.rounded.FormatBold
import androidx.compose.material.icons.rounded.FormatItalic
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.photo.PhotoOverlayRenderer
import com.example.domain.model.NormalizedStrokePoint
import com.example.domain.model.PhotoBorderState
import com.example.domain.model.PhotoBrushStroke
import com.example.domain.model.PhotoCreativeDefaults
import com.example.domain.model.PhotoEditState
import com.example.domain.model.PhotoFontFamily
import com.example.domain.model.PhotoFramePreset
import com.example.domain.model.PhotoGraphicKind
import com.example.domain.model.PhotoGraphicOverlay
import com.example.domain.model.PhotoOverlayDefaults
import com.example.domain.model.PhotoShapeType
import com.example.domain.model.PhotoStickerPreset
import com.example.domain.model.PhotoTextAlign
import com.example.domain.model.PhotoTextOverlay
import com.example.ui.theme.LocalStudioColors
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

private sealed interface DragTarget {
    data class TextTarget(val id: String) : DragTarget
    data class GraphicTarget(val id: String) : DragTarget
    data object WatermarkTarget : DragTarget
}

/**
 * Live GPU-accelerated overlay layer drawing brush strokes, stickers, shapes, text,
 * watermarks, and borders/frames using the exact same native Canvas renderer as export.
 */
@Composable
internal fun PhotoOverlaysLayer(
    editState: PhotoEditState,
    activeTab: PhotoToolTab,
    selectedTextId: String?,
    selectedGraphicId: String?,
    onSelectText: (String?) -> Unit,
    onSelectGraphic: (String?) -> Unit,
    onMoveTextLive: (String, Float, Float) -> Unit,
    onMoveGraphicLive: (String, Float, Float) -> Unit,
    onCommitDraft: () -> Unit,
    watermarkRawBitmap: Bitmap? = null,
    watermarkPreviewRevision: Int = 0,
    brushColorArgb: Long = 0xFFEF4444L,
    brushSizeFraction: Float = 0.015f,
    brushOpacity: Float = 1f,
    brushIsEraser: Boolean = false,
    onCommitBrushStroke: (PhotoBrushStroke) -> Unit = {},
    onMoveWatermarkLive: (Float, Float) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    val interactive = activeTab == PhotoToolTab.TEXT ||
        activeTab == PhotoToolTab.STICKERS ||
        activeTab == PhotoToolTab.DRAW ||
        activeTab == PhotoToolTab.WATERMARK
    val latestState by rememberUpdatedState(editState)
    val latestTab by rememberUpdatedState(activeTab)
    val latestSelectedTextId by rememberUpdatedState(selectedTextId)
    val latestSelectedGraphicId by rememberUpdatedState(selectedGraphicId)
    val latestBrushColor by rememberUpdatedState(brushColorArgb)
    val latestBrushSize by rememberUpdatedState(brushSizeFraction)
    val latestBrushOpacity by rememberUpdatedState(brushOpacity)
    val latestBrushEraser by rememberUpdatedState(brushIsEraser)
    val latestOnCommitStroke by rememberUpdatedState(onCommitBrushStroke)
    val latestOnMoveWatermark by rememberUpdatedState(onMoveWatermarkLive)
    val accentColor = LocalStudioColors.current.photoAccent
    var dragTarget by remember { mutableStateOf<DragTarget?>(null) }
    var activeBrushStroke by remember { mutableStateOf<PhotoBrushStroke?>(null) }

    val gestureModifier = when {
        activeTab == PhotoToolTab.DRAW -> {
            modifier
                .pointerInput(Unit) {
                    detectTapGestures { tap ->
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        val pt = NormalizedStrokePoint(
                            x = (tap.x / w).coerceIn(0f, 1f),
                            y = (tap.y / h).coerceIn(0f, 1f),
                        )
                        latestOnCommitStroke(
                            PhotoBrushStroke(
                                id = "stk_${System.nanoTime()}",
                                points = listOf(pt),
                                colorArgb = latestBrushColor,
                                sizeFraction = latestBrushSize,
                                opacity = latestBrushOpacity,
                                isEraser = latestBrushEraser,
                            )
                        )
                    }
                }
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { start ->
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            val h = size.height.toFloat().coerceAtLeast(1f)
                            val pt = NormalizedStrokePoint(
                                x = (start.x / w).coerceIn(0f, 1f),
                                y = (start.y / h).coerceIn(0f, 1f),
                            )
                            activeBrushStroke = PhotoBrushStroke(
                                id = "str_${System.nanoTime()}",
                                points = listOf(pt),
                                colorArgb = latestBrushColor,
                                sizeFraction = latestBrushSize,
                                opacity = latestBrushOpacity,
                                isEraser = latestBrushEraser,
                            )
                        },
                        onDragEnd = {
                            activeBrushStroke?.let { finished ->
                                activeBrushStroke = null
                                latestOnCommitStroke(finished)
                            }
                        },
                        onDragCancel = {
                            activeBrushStroke = null
                        },
                        onDrag = { change, _ ->
                            val current = activeBrushStroke ?: return@detectDragGestures
                            change.consume()
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            val h = size.height.toFloat().coerceAtLeast(1f)
                            val pt = NormalizedStrokePoint(
                                x = (change.position.x / w).coerceIn(0f, 1f),
                                y = (change.position.y / h).coerceIn(0f, 1f),
                            )
                            activeBrushStroke = current.copy(points = current.points + pt)
                        },
                    )
                }
        }
        interactive -> {
            modifier
                .pointerInput(Unit) {
                    detectTapGestures { tap ->
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        val nx = tap.x / w
                        val ny = tap.y / h
                        when (latestTab) {
                            PhotoToolTab.TEXT -> {
                                val hit = latestState.textOverlays.lastOrNull {
                                    hypot(nx - it.x, ny - it.y) <= 0.16f
                                }
                                onSelectText(hit?.id)
                            }
                            PhotoToolTab.STICKERS -> {
                                val hit = latestState.graphicOverlays.lastOrNull {
                                    hypot(nx - it.x, ny - it.y) <= (it.sizeFraction * 0.7f).coerceAtLeast(0.11f)
                                }
                                onSelectGraphic(hit?.id)
                            }
                            else -> Unit
                        }
                    }
                }
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { start ->
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            val h = size.height.toFloat().coerceAtLeast(1f)
                            val nx = start.x / w
                            val ny = start.y / h
                            dragTarget = when (latestTab) {
                                PhotoToolTab.TEXT -> {
                                    val hit = latestState.textOverlays.lastOrNull {
                                        hypot(nx - it.x, ny - it.y) <= 0.18f
                                    } ?: latestSelectedTextId?.let { id ->
                                        latestState.textOverlays.firstOrNull { it.id == id }
                                    }
                                    hit?.let {
                                        onSelectText(it.id)
                                        DragTarget.TextTarget(it.id)
                                    }
                                }
                                PhotoToolTab.STICKERS -> {
                                    val hit = latestState.graphicOverlays.lastOrNull {
                                        hypot(nx - it.x, ny - it.y) <= (it.sizeFraction * 0.75f).coerceAtLeast(0.12f)
                                    } ?: latestSelectedGraphicId?.let { id ->
                                        latestState.graphicOverlays.firstOrNull { it.id == id }
                                    }
                                    hit?.let {
                                        onSelectGraphic(it.id)
                                        DragTarget.GraphicTarget(it.id)
                                    }
                                }
                                PhotoToolTab.WATERMARK -> {
                                    if (latestState.watermark.isActive) DragTarget.WatermarkTarget else null
                                }
                                else -> null
                            }
                        },
                        onDragEnd = {
                            if (dragTarget != null) {
                                dragTarget = null
                                onCommitDraft()
                            }
                        },
                        onDragCancel = {
                            if (dragTarget != null) {
                                dragTarget = null
                                onCommitDraft()
                            }
                        },
                        onDrag = { change, dragAmount ->
                            val target = dragTarget ?: return@detectDragGestures
                            change.consume()
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            val h = size.height.toFloat().coerceAtLeast(1f)
                            val dx = dragAmount.x / w
                            val dy = dragAmount.y / h
                            when (target) {
                                is DragTarget.TextTarget -> {
                                    val item = latestState.textOverlays.firstOrNull { it.id == target.id } ?: return@detectDragGestures
                                    onMoveTextLive(item.id, item.x + dx, item.y + dy)
                                }
                                is DragTarget.GraphicTarget -> {
                                    val item = latestState.graphicOverlays.firstOrNull { it.id == target.id } ?: return@detectDragGestures
                                    onMoveGraphicLive(item.id, item.x + dx, item.y + dy)
                                }
                                DragTarget.WatermarkTarget -> {
                                    val nx = (change.position.x / w).coerceIn(0f, 1f)
                                    val ny = (change.position.y / h).coerceIn(0f, 1f)
                                    latestOnMoveWatermark(nx, ny)
                                }
                            }
                        },
                    )
                }
        }
        else -> modifier
    }

    // Read revision so Canvas invalidates when watermark logo finishes decoding off-thread.
    val wmRevision = watermarkPreviewRevision
    Canvas(
        modifier = gestureModifier
            .fillMaxSize()
            .testTag("photo_overlays_canvas"),
    ) {
        @Suppress("UNUSED_EXPRESSION")
        wmRevision
        drawIntoCanvas { canvas ->
            PhotoOverlayRenderer.drawAllOverlays(
                canvas = canvas.nativeCanvas,
                width = size.width,
                height = size.height,
                state = editState,
                watermarkBitmap = watermarkRawBitmap,
                activeBrushStroke = activeBrushStroke,
            )
        }

        val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
        if (activeTab == PhotoToolTab.TEXT && selectedTextId != null) {
            val selected = editState.textOverlays.firstOrNull { it.id == selectedTextId }
            if (selected != null) {
                drawCircle(
                    color = accentColor,
                    radius = (min(size.width, size.height) * 0.08f).coerceAtLeast(18f),
                    center = Offset(selected.x * size.width, selected.y * size.height),
                    style = Stroke(width = 2.dp.toPx(), pathEffect = dash),
                )
            }
        } else if (activeTab == PhotoToolTab.STICKERS && selectedGraphicId != null) {
            val selected = editState.graphicOverlays.firstOrNull { it.id == selectedGraphicId }
            if (selected != null) {
                val radius = (min(size.width, size.height) * selected.sizeFraction * 0.58f).coerceAtLeast(18f)
                drawCircle(
                    color = accentColor,
                    radius = radius,
                    center = Offset(selected.x * size.width, selected.y * size.height),
                    style = Stroke(width = 2.dp.toPx(), pathEffect = dash),
                )
            }
        } else if (activeTab == PhotoToolTab.WATERMARK && editState.watermark.isActive) {
            val (cx, cy) = PhotoCreativeDefaults.computeWatermarkCenter(
                width = size.width,
                height = size.height,
                boxW = min(size.width, size.height) * editState.watermark.sizeFraction,
                boxH = min(size.width, size.height) * editState.watermark.sizeFraction * 0.45f,
                watermark = editState.watermark,
            )
            drawCircle(
                color = accentColor,
                radius = 20.dp.toPx(),
                center = Offset(cx, cy),
                style = Stroke(width = 1.5.dp.toPx(), pathEffect = dash),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TextOverlayPanel(
    textOverlays: List<PhotoTextOverlay>,
    selectedTextId: String?,
    onAddText: () -> Unit,
    onSelectText: (String) -> Unit,
    onTextContentChange: (String) -> Unit,
    onFontChange: (PhotoFontFamily) -> Unit,
    onSizeLive: (Float) -> Unit,
    onColorChange: (Long) -> Unit,
    onAlignmentChange: (PhotoTextAlign) -> Unit,
    onToggleBold: () -> Unit,
    onToggleItalic: () -> Unit,
    onRotationLive: (Float) -> Unit,
    onToggleBackground: () -> Unit,
    onBackgroundColorChange: (Long) -> Unit,
    onToggleShadow: () -> Unit,
    onDeleteText: (String) -> Unit,
    onCommitDraft: () -> Unit,
) {
    val selected = textOverlays.firstOrNull { it.id == selectedTextId } ?: textOverlays.lastOrNull()

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Text & Typography",
                style = MaterialTheme.typography.labelLarge,
                color = LocalStudioColors.current.photoAccent,
            )
            Button(
                onClick = onAddText,
                modifier = Modifier.testTag("photo_text_add_button"),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.size(4.dp))
                Text("Add Text")
            }
        }

        if (textOverlays.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(textOverlays, key = { it.id }) { item ->
                    FilterChip(
                        selected = item.id == selected?.id,
                        onClick = { onSelectText(item.id) },
                        label = {
                            Text(
                                text = item.text.ifBlank { "Text" },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        modifier = Modifier.testTag("photo_text_chip_${item.id}"),
                    )
                }
            }
        }

        if (selected == null) {
            Text(
                text = "Tap Add Text to place editable text on your photo. Drag directly on the preview to reposition.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = selected.text,
                onValueChange = onTextContentChange,
                label = { Text("Text Content") },
                singleLine = false,
                maxLines = 3,
                modifier = Modifier
                    .weight(1f)
                    .testTag("photo_text_content_input"),
            )
            IconButton(
                onClick = { onDeleteText(selected.id) },
                modifier = Modifier.testTag("photo_text_delete_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Delete,
                    contentDescription = stringResource(R.string.photo_delete_text),
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        }

        Text("Font", style = MaterialTheme.typography.labelMedium)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(PhotoFontFamily.entries, key = { it.name }) { family ->
                FilterChip(
                    selected = selected.fontFamily == family,
                    onClick = { onFontChange(family) },
                    label = { Text(family.label) },
                    modifier = Modifier.testTag("photo_text_font_${family.name.lowercase()}"),
                )
            }
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FilterChip(
                selected = selected.bold,
                onClick = onToggleBold,
                leadingIcon = { Icon(Icons.Rounded.FormatBold, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("Bold") },
                modifier = Modifier.testTag("photo_text_bold_chip"),
            )
            FilterChip(
                selected = selected.italic,
                onClick = onToggleItalic,
                leadingIcon = { Icon(Icons.Rounded.FormatItalic, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("Italic") },
                modifier = Modifier.testTag("photo_text_italic_chip"),
            )
            FilterChip(
                selected = selected.alignment == PhotoTextAlign.LEFT,
                onClick = { onAlignmentChange(PhotoTextAlign.LEFT) },
                label = { Icon(Icons.AutoMirrored.Rounded.FormatAlignLeft, contentDescription = "Align left", modifier = Modifier.size(18.dp)) },
                modifier = Modifier.testTag("photo_text_align_left"),
            )
            FilterChip(
                selected = selected.alignment == PhotoTextAlign.CENTER,
                onClick = { onAlignmentChange(PhotoTextAlign.CENTER) },
                label = { Icon(Icons.Rounded.FormatAlignCenter, contentDescription = "Align center", modifier = Modifier.size(18.dp)) },
                modifier = Modifier.testTag("photo_text_align_center"),
            )
            FilterChip(
                selected = selected.alignment == PhotoTextAlign.RIGHT,
                onClick = { onAlignmentChange(PhotoTextAlign.RIGHT) },
                label = { Icon(Icons.AutoMirrored.Rounded.FormatAlignRight, contentDescription = "Align right", modifier = Modifier.size(18.dp)) },
                modifier = Modifier.testTag("photo_text_align_right"),
            )
        }

        OverlaySliderRow(
            label = "Font Size",
            valueText = "${selected.fontSizeSp.roundToInt()} pt",
            value = selected.fontSizeSp,
            valueRange = PhotoOverlayDefaults.MIN_FONT_SIZE_SP..PhotoOverlayDefaults.MAX_FONT_SIZE_SP,
            onValueChange = onSizeLive,
            onValueChangeFinished = onCommitDraft,
            testTag = "photo_text_size_slider",
        )
        OverlaySliderRow(
            label = "Rotation",
            valueText = "${selected.rotationDegrees.roundToInt()}°",
            value = selected.rotationDegrees,
            valueRange = -180f..180f,
            onValueChange = onRotationLive,
            onValueChangeFinished = onCommitDraft,
            testTag = "photo_text_rotation_slider",
        )

        Text("Text Color", style = MaterialTheme.typography.labelMedium)
        ColorSwatchRow(
            colors = PhotoOverlayDefaults.textColorPalette,
            selectedColorArgb = selected.colorArgb,
            onSelect = onColorChange,
            tagPrefix = "photo_text_color",
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Shadow", style = MaterialTheme.typography.bodySmall)
            Switch(
                checked = selected.hasShadow,
                onCheckedChange = { onToggleShadow() },
                modifier = Modifier.testTag("photo_text_shadow_switch"),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Text Background", style = MaterialTheme.typography.bodySmall)
            Switch(
                checked = selected.hasBackground,
                onCheckedChange = { onToggleBackground() },
                modifier = Modifier.testTag("photo_text_bg_switch"),
            )
        }
        if (selected.hasBackground) {
            ColorSwatchRow(
                colors = PhotoOverlayDefaults.textBackgroundPalette,
                selectedColorArgb = selected.backgroundColorArgb,
                onSelect = onBackgroundColorChange,
                tagPrefix = "photo_text_bg_color",
            )
        }
    }
}

@Composable
internal fun BordersAndFramesPanel(
    border: PhotoBorderState,
    onSelectPreset: (PhotoFramePreset) -> Unit,
    onThicknessLive: (Float) -> Unit,
    onColorChange: (Long) -> Unit,
    onCornerRadiusLive: (Float) -> Unit,
    onResetBorder: () -> Unit,
    onCommitDraft: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Borders & Frames",
                style = MaterialTheme.typography.labelLarge,
                color = LocalStudioColors.current.photoAccent,
            )
            TextButton(
                onClick = onResetBorder,
                enabled = border.isActive,
                modifier = Modifier.testTag("photo_border_reset_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.RestartAlt,
                    contentDescription = stringResource(R.string.photo_reset_border),
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.size(4.dp))
                Text("Remove")
            }
        }

        Text("Frame Presets", style = MaterialTheme.typography.labelMedium)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(PhotoFramePreset.entries, key = { it.name }) { preset ->
                val selected = border.preset == preset
                FilterChip(
                    selected = selected,
                    onClick = { onSelectPreset(preset) },
                    label = { Text(preset.label) },
                    modifier = Modifier.testTag("photo_frame_preset_${preset.name.lowercase()}"),
                )
            }
        }

        OverlaySliderRow(
            label = "Border Thickness",
            valueText = "${(border.thickness * 100f).roundToInt()}%",
            value = border.thickness,
            valueRange = 0f..PhotoOverlayDefaults.MAX_BORDER_THICKNESS,
            onValueChange = onThicknessLive,
            onValueChangeFinished = onCommitDraft,
            testTag = "photo_border_thickness_slider",
        )
        OverlaySliderRow(
            label = "Corner Roundness",
            valueText = "${(border.cornerRadius * 100f).roundToInt()}%",
            value = border.cornerRadius,
            valueRange = 0f..PhotoOverlayDefaults.MAX_CORNER_RADIUS,
            onValueChange = onCornerRadiusLive,
            onValueChangeFinished = onCommitDraft,
            testTag = "photo_border_radius_slider",
        )

        Text("Border Color", style = MaterialTheme.typography.labelMedium)
        ColorSwatchRow(
            colors = PhotoOverlayDefaults.borderColorPalette,
            selectedColorArgb = border.colorArgb,
            onSelect = onColorChange,
            tagPrefix = "photo_border_color",
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StickersAndShapesPanel(
    graphicOverlays: List<PhotoGraphicOverlay>,
    selectedGraphicId: String?,
    onAddSticker: (PhotoStickerPreset) -> Unit,
    onAddShape: (PhotoShapeType) -> Unit,
    onSelectGraphic: (String) -> Unit,
    onSizeLive: (Float) -> Unit,
    onRotationLive: (Float) -> Unit,
    onColorChange: (Long) -> Unit,
    onToggleFilled: () -> Unit,
    onDeleteGraphic: (String) -> Unit,
    onCommitDraft: () -> Unit,
) {
    val selected = graphicOverlays.firstOrNull { it.id == selectedGraphicId } ?: graphicOverlays.lastOrNull()

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "Stickers & Shapes",
            style = MaterialTheme.typography.labelLarge,
            color = LocalStudioColors.current.photoAccent,
        )

        Text("Built-in Stickers (Offline)", style = MaterialTheme.typography.labelMedium)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(PhotoStickerPreset.entries, key = { it.name }) { preset ->
                FilledTonalButton(
                    onClick = { onAddSticker(preset) },
                    modifier = Modifier.testTag("photo_add_sticker_${preset.name.lowercase()}"),
                ) {
                    Text(preset.label)
                }
            }
        }

        Text("Basic Shapes", style = MaterialTheme.typography.labelMedium)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PhotoShapeType.entries.forEach { shape ->
                OutlinedButton(
                    onClick = { onAddShape(shape) },
                    modifier = Modifier.testTag("photo_add_shape_${shape.name.lowercase()}"),
                ) {
                    Text(shape.label)
                }
            }
        }

        if (graphicOverlays.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(graphicOverlays, key = { it.id }) { item ->
                    val label = if (item.kind == PhotoGraphicKind.STICKER) {
                        item.stickerPreset?.label ?: "Sticker"
                    } else {
                        item.shapeType?.label ?: "Shape"
                    }
                    FilterChip(
                        selected = item.id == selected?.id,
                        onClick = { onSelectGraphic(item.id) },
                        label = { Text(label) },
                        modifier = Modifier.testTag("photo_graphic_chip_${item.id}"),
                    )
                }
            }
        }

        if (selected == null) {
            Text(
                text = "Add a sticker or shape, then drag directly on the photo preview to reposition.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val selectedLabel = if (selected.kind == PhotoGraphicKind.STICKER) {
                selected.stickerPreset?.label ?: "Sticker"
            } else {
                selected.shapeType?.label ?: "Shape"
            }
            Text("Selected: $selectedLabel", style = MaterialTheme.typography.labelMedium)
            IconButton(
                onClick = { onDeleteGraphic(selected.id) },
                modifier = Modifier.testTag("photo_graphic_delete_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Delete,
                    contentDescription = stringResource(R.string.photo_delete_graphic),
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        }

        OverlaySliderRow(
            label = "Size",
            valueText = "${(selected.sizeFraction * 100f).roundToInt()}%",
            value = selected.sizeFraction,
            valueRange = PhotoOverlayDefaults.MIN_GRAPHIC_SIZE..PhotoOverlayDefaults.MAX_GRAPHIC_SIZE,
            onValueChange = onSizeLive,
            onValueChangeFinished = onCommitDraft,
            testTag = "photo_graphic_size_slider",
        )
        OverlaySliderRow(
            label = "Rotation",
            valueText = "${selected.rotationDegrees.roundToInt()}°",
            value = selected.rotationDegrees,
            valueRange = -180f..180f,
            onValueChange = onRotationLive,
            onValueChangeFinished = onCommitDraft,
            testTag = "photo_graphic_rotation_slider",
        )

        if (selected.kind == PhotoGraphicKind.SHAPE) {
            Text("Shape Color", style = MaterialTheme.typography.labelMedium)
            ColorSwatchRow(
                colors = PhotoOverlayDefaults.shapeColorPalette,
                selectedColorArgb = selected.colorArgb,
                onSelect = onColorChange,
                tagPrefix = "photo_shape_color",
            )
            if (selected.shapeType != PhotoShapeType.ARROW && selected.shapeType != PhotoShapeType.LINE) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Filled Shape", style = MaterialTheme.typography.bodySmall)
                    Switch(
                        checked = selected.filled,
                        onCheckedChange = { onToggleFilled() },
                        modifier = Modifier.testTag("photo_shape_filled_switch"),
                    )
                }
            }
        }
    }
}

@Composable
internal fun ColorSwatchRow(
    colors: List<Long>,
    selectedColorArgb: Long,
    onSelect: (Long) -> Unit,
    tagPrefix: String,
) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(colors.size) { index ->
            val argb = colors[index]
            val selected = argb == selectedColorArgb
            val swatchColor = Color(argb.toInt())
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(swatchColor)
                    .border(
                        BorderStroke(
                            width = if (selected) 2.5.dp else 1.dp,
                            color = if (selected) LocalStudioColors.current.photoAccent else MaterialTheme.colorScheme.outlineVariant,
                        ),
                        shape = CircleShape,
                    )
                    .clickable { onSelect(argb) }
                    .testTag("${tagPrefix}_$index"),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) {
                    val lum = swatchColor.red * 0.299f + swatchColor.green * 0.587f + swatchColor.blue * 0.114f
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = "Selected color",
                        tint = if (lum > 0.6f) Color.Black else Color.White,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun OverlaySliderRow(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    testTag: String,
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = label, style = MaterialTheme.typography.labelLarge)
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelMedium,
                color = LocalStudioColors.current.photoAccent,
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            onValueChangeFinished = onValueChangeFinished,
            modifier = Modifier.testTag(testTag),
        )
    }
}
