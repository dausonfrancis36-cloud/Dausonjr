package com.example.ui.photo

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatAlignLeft
import androidx.compose.material.icons.automirrored.rounded.FormatAlignRight
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.FormatAlignCenter
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.photo.PhotoCollageRenderer
import com.example.domain.model.CollageLayout
import com.example.domain.model.PhotoCollageState
import com.example.domain.model.PhotoCreativeDefaults
import com.example.domain.model.PhotoFontFamily
import com.example.domain.model.PhotoOverlayDefaults
import com.example.domain.model.PhotoTextAlign
import com.example.domain.model.PhotoWatermarkPosition
import com.example.domain.model.PhotoWatermarkState
import com.example.domain.model.PhotoWatermarkType
import com.example.ui.theme.LocalStudioColors
import kotlin.math.min
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DrawingBrushPanel(
    brushColorArgb: Long,
    brushSizeFraction: Float,
    brushOpacity: Float,
    brushIsEraser: Boolean,
    strokeCount: Int,
    canUndo: Boolean,
    canRedo: Boolean,
    onSelectColor: (Long) -> Unit,
    onSizeChange: (Float) -> Unit,
    onOpacityChange: (Float) -> Unit,
    onSetEraser: (Boolean) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onClearAll: () -> Unit,
) {
    var showClearConfirm by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Drawing Brush",
                style = MaterialTheme.typography.labelLarge,
                color = LocalStudioColors.current.photoAccent,
            )
            Text(
                text = "$strokeCount stroke(s)",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Text(
            text = "Draw directly on the photo preview with touch. Switch to Eraser to remove strokes cleanly.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FilterChip(
                selected = !brushIsEraser,
                onClick = { onSetEraser(false) },
                leadingIcon = { Icon(Icons.Rounded.Brush, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("Brush") },
                modifier = Modifier.testTag("photo_draw_mode_brush"),
            )
            FilterChip(
                selected = brushIsEraser,
                onClick = { onSetEraser(true) },
                leadingIcon = { Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("Eraser") },
                modifier = Modifier.testTag("photo_draw_mode_eraser"),
            )
            OutlinedButton(
                onClick = onUndo,
                enabled = canUndo,
                modifier = Modifier.testTag("photo_draw_undo_button"),
            ) {
                Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = stringResource(R.string.photo_undo), modifier = Modifier.size(16.dp))
                Spacer(Modifier.size(4.dp))
                Text("Undo")
            }
            OutlinedButton(
                onClick = onRedo,
                enabled = canRedo,
                modifier = Modifier.testTag("photo_draw_redo_button"),
            ) {
                Icon(Icons.AutoMirrored.Rounded.Redo, contentDescription = stringResource(R.string.photo_redo), modifier = Modifier.size(16.dp))
                Spacer(Modifier.size(4.dp))
                Text("Redo")
            }
            TextButton(
                onClick = { showClearConfirm = true },
                enabled = strokeCount > 0,
                modifier = Modifier.testTag("photo_draw_clear_all_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteSweep,
                    contentDescription = stringResource(R.string.photo_draw_clear_all),
                    tint = if (strokeCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.size(4.dp))
                Text("Clear All")
            }
        }

        if (!brushIsEraser) {
            Text("Brush Color", style = MaterialTheme.typography.labelMedium)
            ColorSwatchRow(
                colors = PhotoCreativeDefaults.brushColorPalette,
                selectedColorArgb = brushColorArgb,
                onSelect = onSelectColor,
                tagPrefix = "photo_draw_color",
            )
        }

        OverlaySliderRow(
            label = if (brushIsEraser) "Eraser Size" else "Brush Size",
            valueText = "${(brushSizeFraction * 1000f).roundToInt()}",
            value = brushSizeFraction,
            valueRange = PhotoCreativeDefaults.MIN_BRUSH_SIZE..PhotoCreativeDefaults.MAX_BRUSH_SIZE,
            onValueChange = onSizeChange,
            onValueChangeFinished = {},
            testTag = "photo_draw_size_slider",
        )

        if (!brushIsEraser) {
            OverlaySliderRow(
                label = "Opacity",
                valueText = "${(brushOpacity * 100f).roundToInt()}%",
                value = brushOpacity,
                valueRange = 0.05f..1f,
                onValueChange = onOpacityChange,
                onValueChangeFinished = {},
                testTag = "photo_draw_opacity_slider",
            )
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("Clear all brush strokes?") },
            text = { Text("This removes all freehand drawings from the photo. You can still undo immediately afterward.") },
            confirmButton = {
                Button(
                    onClick = {
                        showClearConfirm = false
                        onClearAll()
                    },
                    modifier = Modifier.testTag("photo_draw_clear_confirm_button"),
                ) {
                    Text("Clear All")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WatermarkPanel(
    watermark: PhotoWatermarkState,
    hasSavedPreset: Boolean,
    onSetType: (PhotoWatermarkType) -> Unit,
    onTextChange: (String) -> Unit,
    onImportLogo: () -> Unit,
    onSetPosition: (PhotoWatermarkPosition) -> Unit,
    onSizeLive: (Float) -> Unit,
    onRotationLive: (Float) -> Unit,
    onOpacityLive: (Float) -> Unit,
    onMarginLive: (Float) -> Unit,
    onColorChange: (Long) -> Unit,
    onFontChange: (PhotoFontFamily) -> Unit,
    onAlignmentChange: (PhotoTextAlign) -> Unit,
    onSavePreferred: () -> Unit,
    onApplySaved: () -> Unit,
    onRemove: () -> Unit,
    onCommitDraft: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Watermark",
                style = MaterialTheme.typography.labelLarge,
                color = LocalStudioColors.current.photoAccent,
            )
            TextButton(
                onClick = onRemove,
                enabled = watermark.type != PhotoWatermarkType.NONE,
                modifier = Modifier.testTag("photo_watermark_remove_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.RestartAlt,
                    contentDescription = stringResource(R.string.photo_watermark_remove),
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.size(4.dp))
                Text("Remove")
            }
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PhotoWatermarkType.entries.forEach { type ->
                FilterChip(
                    selected = watermark.type == type,
                    onClick = { onSetType(type) },
                    label = { Text(type.label) },
                    modifier = Modifier.testTag("photo_watermark_type_${type.name.lowercase()}"),
                )
            }
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FilledTonalButton(
                onClick = onSavePreferred,
                enabled = watermark.isActive,
                modifier = Modifier.testTag("photo_watermark_save_default_button"),
            ) {
                Icon(Icons.Rounded.BookmarkAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.size(4.dp))
                Text("Save Default")
            }
            OutlinedButton(
                onClick = onApplySaved,
                enabled = hasSavedPreset,
                modifier = Modifier.testTag("photo_watermark_apply_saved_button"),
            ) {
                Icon(Icons.Rounded.BookmarkAdded, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.size(4.dp))
                Text("Apply Saved")
            }
        }

        when (watermark.type) {
            PhotoWatermarkType.NONE -> {
                Text(
                    text = "Add a text copyright mark or import a logo PNG/JPEG. Drag directly on the preview to position, and reuse saved defaults on photos and collages.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                return@Column
            }
            PhotoWatermarkType.TEXT -> {
                OutlinedTextField(
                    value = watermark.text,
                    onValueChange = onTextChange,
                    label = { Text("Watermark Text") },
                    singleLine = false,
                    maxLines = 2,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("photo_watermark_text_input"),
                )
            }
            PhotoWatermarkType.IMAGE -> {
                Button(
                    onClick = onImportLogo,
                    modifier = Modifier.testTag("photo_watermark_import_logo_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Image,
                        contentDescription = stringResource(R.string.photo_watermark_import_logo),
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.size(6.dp))
                    Text(if (watermark.imageUri == null) "Import Logo" else "Replace Logo")
                }
            }
        }

        Text("Position (or drag on preview)", style = MaterialTheme.typography.labelMedium)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PhotoWatermarkPosition.entries.filter { it != PhotoWatermarkPosition.CUSTOM }.forEach { pos ->
                FilterChip(
                    selected = watermark.position == pos,
                    onClick = { onSetPosition(pos) },
                    label = { Text(pos.label) },
                    modifier = Modifier.testTag("photo_watermark_pos_${pos.name.lowercase()}"),
                )
            }
        }

        OverlaySliderRow(
            label = "Size",
            valueText = "${(watermark.sizeFraction * 100f).roundToInt()}%",
            value = watermark.sizeFraction,
            valueRange = PhotoCreativeDefaults.MIN_WATERMARK_SIZE..PhotoCreativeDefaults.MAX_WATERMARK_SIZE,
            onValueChange = onSizeLive,
            onValueChangeFinished = onCommitDraft,
            testTag = "photo_watermark_size_slider",
        )
        OverlaySliderRow(
            label = "Opacity",
            valueText = "${(watermark.opacity * 100f).roundToInt()}%",
            value = watermark.opacity,
            valueRange = 0.05f..1f,
            onValueChange = onOpacityLive,
            onValueChangeFinished = onCommitDraft,
            testTag = "photo_watermark_opacity_slider",
        )
        OverlaySliderRow(
            label = "Rotation",
            valueText = "${watermark.rotationDegrees.roundToInt()}°",
            value = watermark.rotationDegrees,
            valueRange = -180f..180f,
            onValueChange = onRotationLive,
            onValueChangeFinished = onCommitDraft,
            testTag = "photo_watermark_rotation_slider",
        )
        OverlaySliderRow(
            label = "Margin",
            valueText = "${(watermark.marginFraction * 100f).roundToInt()}%",
            value = watermark.marginFraction,
            valueRange = 0f..0.25f,
            onValueChange = onMarginLive,
            onValueChangeFinished = onCommitDraft,
            testTag = "photo_watermark_margin_slider",
        )

        if (watermark.type == PhotoWatermarkType.TEXT) {
            Text("Text Color", style = MaterialTheme.typography.labelMedium)
            ColorSwatchRow(
                colors = PhotoOverlayDefaults.textColorPalette,
                selectedColorArgb = watermark.colorArgb,
                onSelect = onColorChange,
                tagPrefix = "photo_watermark_color",
            )
            Text("Font", style = MaterialTheme.typography.labelMedium)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(PhotoFontFamily.entries, key = { it.name }) { family ->
                    FilterChip(
                        selected = watermark.fontFamily == family,
                        onClick = { onFontChange(family) },
                        label = { Text(family.label) },
                        modifier = Modifier.testTag("photo_watermark_font_${family.name.lowercase()}"),
                    )
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = watermark.alignment == PhotoTextAlign.LEFT,
                    onClick = { onAlignmentChange(PhotoTextAlign.LEFT) },
                    label = { Icon(Icons.AutoMirrored.Rounded.FormatAlignLeft, contentDescription = "Align left", modifier = Modifier.size(18.dp)) },
                )
                FilterChip(
                    selected = watermark.alignment == PhotoTextAlign.CENTER,
                    onClick = { onAlignmentChange(PhotoTextAlign.CENTER) },
                    label = { Icon(Icons.Rounded.FormatAlignCenter, contentDescription = "Align center", modifier = Modifier.size(18.dp)) },
                )
                FilterChip(
                    selected = watermark.alignment == PhotoTextAlign.RIGHT,
                    onClick = { onAlignmentChange(PhotoTextAlign.RIGHT) },
                    label = { Icon(Icons.AutoMirrored.Rounded.FormatAlignRight, contentDescription = "Align right", modifier = Modifier.size(18.dp)) },
                )
            }
        }
    }
}

@Composable
internal fun CollagePreviewStage(
    collage: PhotoCollageState,
    collageRenderer: PhotoCollageRenderer?,
    slotBitmaps: Map<String, Bitmap>,
    collagePreviewRevision: Int,
    watermark: PhotoWatermarkState,
    watermarkRawBitmap: Bitmap?,
    watermarkPreviewRevision: Int,
    selectedSlotId: String?,
    isLoadingCollage: Boolean,
    onPickPhotos: () -> Unit,
    onSelectSlot: (String?) -> Unit,
    onPanSlotLive: (String, Float, Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val accentColor = LocalStudioColors.current.photoAccent
    val latestCollage by rememberUpdatedState(collage)
    var activePanSlotId by remember { mutableStateOf<String?>(null) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .padding(12.dp),
        contentAlignment = Alignment.Center,
    ) {
        when {
            isLoadingCollage -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(color = accentColor)
                    Text(
                        text = "Loading collage photos...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            collage.slots.isEmpty() -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(16.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GridView,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(44.dp),
                    )
                    Text(
                        text = "Create a Photo Collage",
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Text(
                        text = "Select 2 to 6 photos to combine in built-in layouts with custom spacing, rounded corners, background color, and optional watermark.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = onPickPhotos,
                        modifier = Modifier.testTag("photo_collage_stage_pick_button"),
                    ) {
                        Text("Select 2–6 Photos")
                    }
                }
            }
            else -> {
                BoxWithConstraints(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    val squareMod = if (maxWidth <= maxHeight) {
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                    } else {
                        Modifier
                            .fillMaxHeight()
                            .aspectRatio(1f, matchHeightConstraintsFirst = true)
                    }

                    val rev = collagePreviewRevision + watermarkPreviewRevision
                    Canvas(
                        modifier = squareMod
                            .clip(MaterialTheme.shapes.small)
                            .testTag("photo_collage_preview_canvas")
                            .pointerInput(Unit) {
                                detectTapGestures { tap ->
                                    val w = size.width.toFloat().coerceAtLeast(1f)
                                    val h = size.height.toFloat().coerceAtLeast(1f)
                                    val nx = tap.x / w
                                    val ny = tap.y / h
                                    val cells = PhotoCreativeDefaults.layoutCells(latestCollage.layout)
                                    val idx = cells.indexOfFirst { nx in it.left..it.right && ny in it.top..it.bottom }
                                    onSelectSlot(latestCollage.slots.getOrNull(idx)?.id)
                                }
                            }
                            .pointerInput(Unit) {
                                detectDragGestures(
                                    onDragStart = { start ->
                                        val w = size.width.toFloat().coerceAtLeast(1f)
                                        val h = size.height.toFloat().coerceAtLeast(1f)
                                        val nx = start.x / w
                                        val ny = start.y / h
                                        val cells = PhotoCreativeDefaults.layoutCells(latestCollage.layout)
                                        val idx = cells.indexOfFirst { nx in it.left..it.right && ny in it.top..it.bottom }
                                        activePanSlotId = latestCollage.slots.getOrNull(idx)?.id
                                        activePanSlotId?.let(onSelectSlot)
                                    },
                                    onDragEnd = { activePanSlotId = null },
                                    onDragCancel = { activePanSlotId = null },
                                    onDrag = { change, dragAmount ->
                                        val slotId = activePanSlotId ?: return@detectDragGestures
                                        change.consume()
                                        val shortSide = min(size.width, size.height).toFloat().coerceAtLeast(1f)
                                        onPanSlotLive(slotId, (dragAmount.x / shortSide) * 2.5f, (dragAmount.y / shortSide) * 2.5f)
                                    },
                                )
                            },
                    ) {
                        @Suppress("UNUSED_EXPRESSION")
                        rev
                        drawIntoCanvas { canvas ->
                            collageRenderer?.drawCollageToCanvas(
                                canvas = canvas.nativeCanvas,
                                width = size.width,
                                height = size.height,
                                collage = collage,
                                slotBitmaps = slotBitmaps,
                                watermark = watermark,
                                watermarkBitmap = watermarkRawBitmap,
                            )
                        }

                        if (selectedSlotId != null) {
                            val cells = PhotoCreativeDefaults.layoutCells(collage.layout)
                            val idx = collage.slots.indexOfFirst { it.id == selectedSlotId }
                            val cell = cells.getOrNull(idx)
                            if (cell != null) {
                                val shortSide = min(size.width, size.height)
                                val spacingPx = shortSide * collage.spacingFraction
                                val px = PhotoCreativeDefaults.computeCellPixelRect(size.width, size.height, cell, spacingPx)
                                drawRect(
                                    color = accentColor,
                                    topLeft = Offset(px.left, px.top),
                                    size = Size(px.right - px.left, px.bottom - px.top),
                                    style = Stroke(width = 2.5.dp.toPx()),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CollagePanel(
    collage: PhotoCollageState,
    selectedSlotId: String?,
    isLoadingCollage: Boolean,
    isExportingCollage: Boolean,
    hasActiveWatermark: Boolean,
    onPickPhotos: () -> Unit,
    onSelectLayout: (CollageLayout) -> Unit,
    onSpacingChange: (Float) -> Unit,
    onCornerRadiusChange: (Float) -> Unit,
    onBackgroundColorChange: (Long) -> Unit,
    onToggleWatermark: () -> Unit,
    onResetSlotPosition: (String) -> Unit,
    onClearCollage: () -> Unit,
    onExportCollage: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Photo Collage",
                style = MaterialTheme.typography.labelLarge,
                color = LocalStudioColors.current.photoAccent,
            )
            Text(
                text = "${collage.slots.size}/6 photos",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Button(
                onClick = onPickPhotos,
                enabled = !isLoadingCollage && !isExportingCollage,
                modifier = Modifier.testTag("photo_collage_pick_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.GridView,
                    contentDescription = stringResource(R.string.photo_collage_pick_photos),
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.size(6.dp))
                Text(if (collage.slots.isEmpty()) "Select 2–6 Photos" else "Change Photos")
            }

            Button(
                onClick = onExportCollage,
                enabled = collage.hasEnoughPhotos && !isExportingCollage,
                modifier = Modifier.testTag("photo_collage_export_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.FileUpload,
                    contentDescription = stringResource(R.string.photo_collage_export),
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.size(4.dp))
                Text(if (isExportingCollage) "Exporting..." else "Export Collage")
            }

            if (collage.slots.isNotEmpty()) {
                TextButton(
                    onClick = onClearCollage,
                    enabled = !isExportingCollage,
                    modifier = Modifier.testTag("photo_collage_clear_button"),
                ) {
                    Text("Clear")
                }
            }
        }

        Text("Layout", style = MaterialTheme.typography.labelMedium)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(CollageLayout.entries, key = { it.name }) { layout ->
                FilterChip(
                    selected = collage.layout == layout,
                    onClick = { onSelectLayout(layout) },
                    label = { Text(layout.label) },
                    modifier = Modifier.testTag("photo_collage_layout_${layout.name.lowercase()}"),
                )
            }
        }

        OverlaySliderRow(
            label = "Spacing",
            valueText = "${(collage.spacingFraction * 100f).roundToInt()}%",
            value = collage.spacingFraction,
            valueRange = 0f..PhotoCreativeDefaults.MAX_COLLAGE_SPACING,
            onValueChange = onSpacingChange,
            onValueChangeFinished = {},
            testTag = "photo_collage_spacing_slider",
        )
        OverlaySliderRow(
            label = "Corner Roundness",
            valueText = "${(collage.cornerRadiusFraction * 100f).roundToInt()}%",
            value = collage.cornerRadiusFraction,
            valueRange = 0f..PhotoCreativeDefaults.MAX_COLLAGE_CORNER_RADIUS,
            onValueChange = onCornerRadiusChange,
            onValueChangeFinished = {},
            testTag = "photo_collage_radius_slider",
        )

        Text("Background Color", style = MaterialTheme.typography.labelMedium)
        ColorSwatchRow(
            colors = PhotoCreativeDefaults.collageBackgroundPalette,
            selectedColorArgb = collage.backgroundColorArgb,
            onSelect = onBackgroundColorChange,
            tagPrefix = "photo_collage_bg",
        )

        if (selectedSlotId != null && collage.slots.any { it.id == selectedSlotId }) {
            OutlinedButton(
                onClick = { onResetSlotPosition(selectedSlotId) },
                modifier = Modifier.testTag("photo_collage_reset_slot_button"),
            ) {
                Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.size(4.dp))
                Text("Center Selected Photo")
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (hasActiveWatermark) "Apply Active Watermark" else "Apply Watermark (configure in Watermark tab)",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
            )
            Switch(
                checked = collage.applyWatermark,
                onCheckedChange = { onToggleWatermark() },
                modifier = Modifier.testTag("photo_collage_watermark_switch"),
            )
        }
    }
}
