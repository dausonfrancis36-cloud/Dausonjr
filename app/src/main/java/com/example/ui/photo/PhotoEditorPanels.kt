package com.example.ui.photo

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.RotateLeft
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.photo.PhotoCollageRenderer
import com.example.domain.model.CropAspectPreset
import com.example.domain.model.HslChannelAdjustment
import com.example.domain.model.HslColorChannel
import com.example.domain.model.MediaAsset
import com.example.domain.model.NormalizedCropRect
import com.example.domain.model.PhotoBlurStroke
import com.example.domain.model.PhotoBrushStroke
import com.example.domain.model.PhotoEditState
import com.example.domain.model.PhotoExportFormat
import com.example.domain.model.PhotoFilterPreset
import com.example.domain.photo.PhotoColorMath
import com.example.domain.photo.PhotoPixelEffects
import com.example.ui.components.StudioBadge
import com.example.ui.theme.LocalStudioColors
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class CropDragHandle {
    TOP_LEFT,
    TOP_RIGHT,
    BOTTOM_LEFT,
    BOTTOM_RIGHT,
    MOVE_BOX,
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PhotoPreviewStage(
    state: PhotoEditorUiState,
    onPickPhotoPicker: () -> Unit,
    onPickSafDocument: () -> Unit,
    onRelinkPicker: () -> Unit,
    onRelinkSaf: () -> Unit,
    onSelectLibraryPhoto: (MediaAsset) -> Unit,
    onToggleCompareOriginal: () -> Unit,
    onUpdateCropLive: (NormalizedCropRect) -> Unit,
    onSelectText: (String?) -> Unit = {},
    onSelectGraphic: (String?) -> Unit = {},
    onMoveTextLive: (String, Float, Float) -> Unit = { _, _, _ -> },
    onMoveGraphicLive: (String, Float, Float) -> Unit = { _, _, _ -> },
    watermarkRawBitmap: Bitmap? = null,
    collageRenderer: PhotoCollageRenderer? = null,
    collageSlotBitmaps: Map<String, Bitmap> = emptyMap(),
    onCommitBrushStroke: (PhotoBrushStroke) -> Unit = {},
    onMoveWatermarkLive: (Float, Float) -> Unit = { _, _ -> },
    onPickCollagePhotos: () -> Unit = {},
    onSelectCollageSlot: (String?) -> Unit = {},
    onPanCollageSlotLive: (String, Float, Float) -> Unit = { _, _, _ -> },
    onAddRedEye: (Float, Float) -> Unit = { _, _ -> },
    onMoveBlurFocusLive: (Float, Float) -> Unit = { _, _ -> },
    onCommitBlurStroke: (PhotoBlurStroke) -> Unit = {},
    onCommitDraft: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (state.activeTab == PhotoToolTab.COLLAGE) {
        CollagePreviewStage(
            collage = state.collageState,
            collageRenderer = collageRenderer,
            slotBitmaps = collageSlotBitmaps,
            collagePreviewRevision = state.collagePreviewRevision,
            watermark = state.editState.watermark,
            watermarkRawBitmap = watermarkRawBitmap,
            watermarkPreviewRevision = state.watermarkPreviewRevision,
            selectedSlotId = state.selectedCollageSlotId,
            isLoadingCollage = state.isLoadingCollage,
            onPickPhotos = onPickCollagePhotos,
            onSelectSlot = onSelectCollageSlot,
            onPanSlotLive = onPanCollageSlotLive,
            modifier = modifier,
        )
        return
    }

    val studioColors = LocalStudioColors.current
    val bitmap = state.previewBitmap

    Box(
        modifier = modifier
            .fillMaxSize()
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .padding(10.dp),
        contentAlignment = Alignment.Center,
    ) {
        when {
            state.isLoadingImage -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(color = studioColors.photoAccent)
                    Text(
                        text = "Decoding & optimizing photo preview...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            bitmap == null && state.isSourceMissing -> {
                MissingPhotoRelinkCard(
                    fileName = state.editState.sourceDisplayName.ifBlank { "Saved photo" },
                    onRelinkPicker = onRelinkPicker,
                    onRelinkSaf = onRelinkSaf,
                    onImportNewPicker = onPickPhotoPicker,
                )
            }

            bitmap == null -> {
                EmptyPhotoImportCard(
                    libraryPhotos = state.libraryPhotos,
                    onPickPhotoPicker = onPickPhotoPicker,
                    onPickSafDocument = onPickSafDocument,
                    onSelectLibraryPhoto = onSelectLibraryPhoto,
                )
            }

            else -> {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // Top Canvas Readout + Compare Original Toggle
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val sizeText = buildString {
                            if (state.editState.sourceWidth > 0) {
                                append("${state.editState.sourceWidth}×${state.editState.sourceHeight}")
                                if (state.outputWidth > 0 &&
                                    (state.outputWidth != state.editState.sourceWidth || state.outputHeight != state.editState.sourceHeight)
                                ) {
                                    append(" → ${state.outputWidth}×${state.outputHeight}")
                                }
                            } else {
                                append("${bitmap.width}×${bitmap.height}")
                            }
                        }
                        StudioBadge(
                            text = if (state.isPreviewingOriginal) "ORIGINAL · $sizeText" else sizeText,
                            accentColor = if (state.isPreviewingOriginal) studioColors.warningAccent else studioColors.photoAccent,
                            containerColor = if (state.isPreviewingOriginal) studioColors.warningContainer else studioColors.photoContainer,
                        )

                        Surface(
                            onClick = onToggleCompareOriginal,
                            shape = MaterialTheme.shapes.small,
                            color = if (state.isPreviewingOriginal) {
                                studioColors.warningContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainer
                            },
                            border = BorderStroke(
                                1.dp,
                                if (state.isPreviewingOriginal) studioColors.warningAccent else MaterialTheme.colorScheme.outlineVariant,
                            ),
                            modifier = Modifier.testTag("photo_compare_original_button"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Compare,
                                    contentDescription = stringResource(R.string.photo_compare_original),
                                    tint = if (state.isPreviewingOriginal) studioColors.warningAccent else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = if (state.isPreviewingOriginal) "Showing Original" else "Compare Original",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (state.isPreviewingOriginal) studioColors.warningAccent else MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    // Aspect-locked Image + Interactive Crop Frame
                    BoxWithConstraints(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        val imgRatio = (bitmap.width.toFloat() / bitmap.height.coerceAtLeast(1).toFloat())
                            .coerceIn(0.15f, 6f)
                        val boxRatio = if (maxHeight > 0.dp && maxWidth > 0.dp) {
                            (maxWidth / maxHeight).coerceIn(0.15f, 6f)
                        } else {
                            imgRatio
                        }
                        val frameModifier = if (imgRatio > boxRatio) {
                            Modifier
                                .fillMaxWidth()
                                .aspectRatio(imgRatio)
                        } else {
                            Modifier
                                .fillMaxHeight()
                                .aspectRatio(imgRatio, matchHeightConstraintsFirst = true)
                        }

                        val editState = state.editState
                        val previewColorFilter = remember(
                            state.isPreviewingOriginal,
                            editState.brightness,
                            editState.contrast,
                            editState.saturation,
                            editState.vibrance,
                            editState.warmth,
                            editState.tint,
                            editState.filter,
                            editState.filterStrength,
                        ) {
                            val hasColorAdjustment = abs(editState.brightness) > 0.001f ||
                                abs(editState.contrast - 1f) > 0.001f ||
                                abs(editState.saturation - 1f) > 0.001f ||
                                abs(editState.vibrance) > 0.001f ||
                                abs(editState.warmth) > 0.001f ||
                                abs(editState.tint) > 0.001f ||
                                (editState.filter != PhotoFilterPreset.NONE && editState.filterStrength > 0.001f)
                            if (state.isPreviewingOriginal || !hasColorAdjustment) {
                                null
                            } else {
                                ColorFilter.colorMatrix(ColorMatrix(PhotoColorMath.buildColorMatrix(editState)))
                            }
                        }

                        Box(
                            modifier = frameModifier.clip(MaterialTheme.shapes.small),
                            contentAlignment = Alignment.Center,
                        ) {
                            Image(
                                bitmap = bitmap,
                                contentDescription = state.editState.sourceDisplayName.ifBlank { "Photo preview" },
                                contentScale = ContentScale.FillBounds,
                                colorFilter = previewColorFilter,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("photo_preview_image"),
                            )

                            if (!state.isPreviewingOriginal && editState.hasActiveVignette) {
                                Canvas(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .testTag("photo_vignette_overlay"),
                                ) {
                                    val params = PhotoPixelEffects.computeVignetteParams(
                                        width = size.width,
                                        height = size.height,
                                        intensity = editState.vignetteIntensity,
                                        size = editState.vignetteSize,
                                        softness = editState.vignetteSoftness,
                                    ) ?: return@Canvas
                                    val baseColor = if (params.isDark) Color.Black else Color.White
                                    drawRect(
                                        brush = Brush.radialGradient(
                                            0f to Color.Transparent,
                                            params.innerStop to Color.Transparent,
                                            params.outerStop to baseColor.copy(alpha = params.alpha),
                                            center = Offset(params.centerX, params.centerY),
                                            radius = params.radius,
                                        ),
                                        size = size,
                                    )
                                }
                            }

                            if (!state.isPreviewingOriginal &&
                                (editState.hasOverlays ||
                                    state.activeTab == PhotoToolTab.TEXT ||
                                    state.activeTab == PhotoToolTab.STICKERS ||
                                    state.activeTab == PhotoToolTab.DRAW ||
                                    state.activeTab == PhotoToolTab.WATERMARK)
                            ) {
                                PhotoOverlaysLayer(
                                    editState = editState,
                                    activeTab = state.activeTab,
                                    selectedTextId = state.selectedTextId,
                                    selectedGraphicId = state.selectedGraphicId,
                                    onSelectText = onSelectText,
                                    onSelectGraphic = onSelectGraphic,
                                    onMoveTextLive = onMoveTextLive,
                                    onMoveGraphicLive = onMoveGraphicLive,
                                    onCommitDraft = onCommitDraft,
                                    watermarkRawBitmap = watermarkRawBitmap,
                                    watermarkPreviewRevision = state.watermarkPreviewRevision,
                                    brushColorArgb = state.brushColorArgb,
                                    brushSizeFraction = state.brushSizeFraction,
                                    brushOpacity = state.brushOpacity,
                                    brushIsEraser = state.brushIsEraser,
                                    onCommitBrushStroke = onCommitBrushStroke,
                                    onMoveWatermarkLive = onMoveWatermarkLive,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }

                            if (!state.isPreviewingOriginal &&
                                (state.activeTab == PhotoToolTab.RED_EYE || state.activeTab == PhotoToolTab.BLUR)
                            ) {
                                PhotoRetouchGestureOverlay(
                                    activeTab = state.activeTab,
                                    redEyeCorrections = editState.redEyeCorrections,
                                    blur = editState.blur,
                                    blurBrushSizeFraction = state.blurBrushSizeFraction,
                                    blurIsEraser = state.blurIsEraser,
                                    onAddRedEye = onAddRedEye,
                                    onMoveBlurFocusLive = onMoveBlurFocusLive,
                                    onCommitBlurStroke = onCommitBlurStroke,
                                    onCommitDraft = onCommitDraft,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }

                            if (state.activeTab == PhotoToolTab.CROP && !state.isPreviewingOriginal) {
                                InteractiveCropOverlay(
                                    cropRect = state.editState.cropRect,
                                    orientedWidth = bitmap.width,
                                    orientedHeight = bitmap.height,
                                    accentColor = studioColors.photoAccent,
                                    onUpdateCrop = onUpdateCropLive,
                                    onDragEnd = onCommitDraft,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InteractiveCropOverlay(
    cropRect: NormalizedCropRect,
    orientedWidth: Int,
    orientedHeight: Int,
    accentColor: Color,
    onUpdateCrop: (NormalizedCropRect) -> Unit,
    onDragEnd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val latestCrop by rememberUpdatedState(cropRect)
    val latestOrientedW by rememberUpdatedState(orientedWidth)
    val latestOrientedH by rememberUpdatedState(orientedHeight)
    var activeHandle by remember { mutableStateOf<CropDragHandle?>(null) }

    Canvas(
        modifier = modifier
            .testTag("photo_crop_overlay")
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { startOffset ->
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        val nx = startOffset.x / w
                        val ny = startOffset.y / h
                        val c = latestCrop
                        val threshold = 0.09f
                        activeHandle = when {
                            abs(nx - c.left) < threshold && abs(ny - c.top) < threshold -> CropDragHandle.TOP_LEFT
                            abs(nx - c.right) < threshold && abs(ny - c.top) < threshold -> CropDragHandle.TOP_RIGHT
                            abs(nx - c.left) < threshold && abs(ny - c.bottom) < threshold -> CropDragHandle.BOTTOM_LEFT
                            abs(nx - c.right) < threshold && abs(ny - c.bottom) < threshold -> CropDragHandle.BOTTOM_RIGHT
                            nx in c.left..c.right && ny in c.top..c.bottom -> CropDragHandle.MOVE_BOX
                            else -> null
                        }
                    },
                    onDragEnd = {
                        activeHandle = null
                        onDragEnd()
                    },
                    onDragCancel = {
                        activeHandle = null
                        onDragEnd()
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        val handle = activeHandle ?: return@detectDragGestures
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        val dx = dragAmount.x / w
                        val dy = dragAmount.y / h
                        val c = latestCrop
                        val next = when (handle) {
                            CropDragHandle.TOP_LEFT -> PhotoColorMath.resizeCropRectForCornerDrag(
                                c, dx, dy, dragLeft = true, dragTop = true, latestOrientedW, latestOrientedH
                            )
                            CropDragHandle.TOP_RIGHT -> PhotoColorMath.resizeCropRectForCornerDrag(
                                c, dx, dy, dragLeft = false, dragTop = true, latestOrientedW, latestOrientedH
                            )
                            CropDragHandle.BOTTOM_LEFT -> PhotoColorMath.resizeCropRectForCornerDrag(
                                c, dx, dy, dragLeft = true, dragTop = false, latestOrientedW, latestOrientedH
                            )
                            CropDragHandle.BOTTOM_RIGHT -> PhotoColorMath.resizeCropRectForCornerDrag(
                                c, dx, dy, dragLeft = false, dragTop = false, latestOrientedW, latestOrientedH
                            )
                            CropDragHandle.MOVE_BOX -> {
                                val boxW = c.right - c.left
                                val boxH = c.bottom - c.top
                                val newLeft = (c.left + dx).coerceIn(0f, 1f - boxW)
                                val newTop = (c.top + dy).coerceIn(0f, 1f - boxH)
                                NormalizedCropRect(
                                    left = newLeft,
                                    top = newTop,
                                    right = newLeft + boxW,
                                    bottom = newTop + boxH,
                                    aspectPreset = c.aspectPreset,
                                )
                            }
                        }
                        onUpdateCrop(next)
                    },
                )
            },
    ) {
        val left = cropRect.left * size.width
        val top = cropRect.top * size.height
        val right = cropRect.right * size.width
        val bottom = cropRect.bottom * size.height
        val cropW = (right - left).coerceAtLeast(1f)
        val cropH = (bottom - top).coerceAtLeast(1f)

        val scrim = Color(0x99000000)
        // Outer dim bands
        if (top > 0f) drawRect(scrim, Offset.Zero, Size(size.width, top))
        if (bottom < size.height) drawRect(scrim, Offset(0f, bottom), Size(size.width, size.height - bottom))
        if (left > 0f) drawRect(scrim, Offset(0f, top), Size(left, cropH))
        if (right < size.width) drawRect(scrim, Offset(right, top), Size(size.width - right, cropH))

        // Crop border
        drawRect(
            color = accentColor,
            topLeft = Offset(left, top),
            size = Size(cropW, cropH),
            style = Stroke(width = 2.5.dp.toPx()),
        )

        // Rule of thirds dashed guides
        val guideStroke = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f)
        for (step in 1..2) {
            val x = left + cropW * (step / 3f)
            drawLine(
                color = Color.White.copy(alpha = 0.55f),
                start = Offset(x, top),
                end = Offset(x, bottom),
                strokeWidth = 1.dp.toPx(),
                pathEffect = guideStroke,
            )
            val y = top + cropH * (step / 3f)
            drawLine(
                color = Color.White.copy(alpha = 0.55f),
                start = Offset(left, y),
                end = Offset(right, y),
                strokeWidth = 1.dp.toPx(),
                pathEffect = guideStroke,
            )
        }

        // Corner handles
        val handleRadius = 8.dp.toPx()
        listOf(
            Offset(left, top),
            Offset(right, top),
            Offset(left, bottom),
            Offset(right, bottom),
        ).forEach { corner ->
            drawCircle(color = accentColor, radius = handleRadius, center = corner)
            drawCircle(color = Color.White, radius = handleRadius * 0.45f, center = corner)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EmptyPhotoImportCard(
    libraryPhotos: List<MediaAsset>,
    onPickPhotoPicker: () -> Unit,
    onPickSafDocument: () -> Unit,
    onSelectLibraryPhoto: (MediaAsset) -> Unit,
) {
    val studioColors = LocalStudioColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.PhotoLibrary,
            contentDescription = null,
            tint = studioColors.photoAccent,
            modifier = Modifier.size(44.dp),
        )
        Text(
            text = "Import a Photo to Start Editing",
            style = MaterialTheme.typography.titleLarge,
        )
        Text(
            text = "Supports JPEG, PNG, and WebP. Non-destructive edits are stored separately so your original photo is never overwritten.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = onPickPhotoPicker,
                modifier = Modifier.testTag("photo_import_picker_button"),
            ) {
                Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(6.dp))
                Text("Photo Picker")
            }
            OutlinedButton(
                onClick = onPickSafDocument,
                modifier = Modifier.testTag("photo_import_saf_button"),
            ) {
                Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(6.dp))
                Text("Browse Files (SAF)")
            }
        }

        if (libraryPhotos.isNotEmpty()) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Or Open From Shared Library",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(horizontal = 4.dp),
            ) {
                items(libraryPhotos, key = { it.id }) { asset ->
                    Surface(
                        onClick = { onSelectLibraryPhoto(asset) },
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Column(
                            modifier = Modifier.padding(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            AsyncImage(
                                model = asset.effectiveUriString,
                                contentDescription = asset.displayName,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(MaterialTheme.shapes.extraSmall),
                            )
                            Text(
                                text = asset.displayName,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MissingPhotoRelinkCard(
    fileName: String,
    onRelinkPicker: () -> Unit,
    onRelinkSaf: () -> Unit,
    onImportNewPicker: () -> Unit,
) {
    val studioColors = LocalStudioColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.Link,
            contentDescription = null,
            tint = studioColors.warningAccent,
            modifier = Modifier.size(44.dp),
        )
        Text(
            text = "Source Photo Unavailable",
            style = MaterialTheme.typography.titleLarge,
        )
        Text(
            text = "'$fileName' could not be accessed (file moved, deleted, or URI permission expired). Your project's non-destructive edits remain safely preserved—relink the photo to continue.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = onRelinkPicker,
                modifier = Modifier.testTag("photo_relink_picker_button"),
            ) {
                Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(6.dp))
                Text("Relink Photo")
            }
            OutlinedButton(
                onClick = onRelinkSaf,
                modifier = Modifier.testTag("photo_relink_saf_button"),
            ) {
                Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(6.dp))
                Text("Relink from Files")
            }
            TextButton(onClick = onImportNewPicker) {
                Text("Import New Photo")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CropAndTransformPanel(
    editState: PhotoEditState,
    onSelectAspect: (CropAspectPreset) -> Unit,
    onRotateLeft: () -> Unit,
    onRotateRight: () -> Unit,
    onFlipHorizontal: () -> Unit,
    onFlipVertical: () -> Unit = {},
    onStraightenLive: (Float) -> Unit,
    onCommitDraft: () -> Unit,
    onResetCrop: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = "Crop Aspect Ratio (Drag corners on preview)",
            style = MaterialTheme.typography.labelLarge,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CropAspectPreset.entries.forEach { preset ->
                FilterChip(
                    selected = editState.cropRect.aspectPreset == preset,
                    onClick = { onSelectAspect(preset) },
                    label = { Text(preset.label) },
                    modifier = Modifier.testTag("photo_crop_aspect_${preset.name.lowercase()}"),
                )
            }
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilledTonalButton(
                onClick = onRotateLeft,
                modifier = Modifier.testTag("photo_rotate_left_button"),
            ) {
                Icon(Icons.AutoMirrored.Rounded.RotateLeft, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(4.dp))
                Text("-90°")
            }
            FilledTonalButton(
                onClick = onRotateRight,
                modifier = Modifier.testTag("photo_rotate_right_button"),
            ) {
                Icon(Icons.AutoMirrored.Rounded.RotateRight, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(4.dp))
                Text("+90°")
            }
            FilledTonalButton(
                onClick = onFlipHorizontal,
                modifier = Modifier.testTag("photo_flip_button"),
            ) {
                Icon(
                    Icons.Rounded.Flip,
                    contentDescription = stringResource(R.string.photo_flip_horizontal),
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.size(4.dp))
                Text("Flip H")
            }
            FilledTonalButton(
                onClick = onFlipVertical,
                modifier = Modifier.testTag("photo_flip_vertical_button"),
            ) {
                Icon(
                    Icons.Rounded.Flip,
                    contentDescription = stringResource(R.string.photo_flip_vertical),
                    modifier = Modifier
                        .size(18.dp)
                        .rotate(90f),
                )
                Spacer(Modifier.size(4.dp))
                Text("Flip V")
            }
            OutlinedButton(
                onClick = onResetCrop,
                modifier = Modifier.testTag("photo_reset_crop_button"),
            ) {
                Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(4.dp))
                Text("Reset")
            }
        }

        AdjustmentSliderRow(
            label = "Straighten",
            valueText = "${editState.straightenDegrees.roundToInt()}°",
            value = editState.straightenDegrees,
            valueRange = -45f..45f,
            onValueChange = onStraightenLive,
            onValueChangeFinished = onCommitDraft,
            testTag = "photo_slider_straighten",
        )
    }
}

@Composable
internal fun ColorAdjustmentsPanel(
    editState: PhotoEditState,
    onBrightnessLive: (Float) -> Unit,
    onResetBrightness: () -> Unit = {},
    onContrastLive: (Float) -> Unit,
    onResetContrast: () -> Unit = {},
    onSaturationLive: (Float) -> Unit,
    onResetSaturation: () -> Unit = {},
    onVibranceLive: (Float) -> Unit = {},
    onResetVibrance: () -> Unit = {},
    onWarmthLive: (Float) -> Unit,
    onResetWarmth: () -> Unit = {},
    onTintLive: (Float) -> Unit,
    onResetTint: () -> Unit = {},
    onResetColorGrading: () -> Unit = {},
    onHighlightsLive: (Float) -> Unit = {},
    onResetHighlights: () -> Unit = {},
    onShadowsLive: (Float) -> Unit = {},
    onResetShadows: () -> Unit = {},
    onResetHighlightsShadows: () -> Unit = {},
    onSharpnessLive: (Float) -> Unit = {},
    onResetSharpness: () -> Unit = {},
    onClarityLive: (Float) -> Unit = {},
    onResetClarity: () -> Unit = {},
    onResetSharpnessClarity: () -> Unit = {},
    onVignetteIntensityLive: (Float) -> Unit = {},
    onResetVignetteIntensity: () -> Unit = {},
    onVignetteSizeLive: (Float) -> Unit = {},
    onResetVignetteSize: () -> Unit = {},
    onVignetteSoftnessLive: (Float) -> Unit = {},
    onResetVignetteSoftness: () -> Unit = {},
    onResetVignette: () -> Unit = {},
    onFilmGrainLive: (Float) -> Unit = {},
    onResetFilmGrain: () -> Unit = {},
    onFilmTextureLive: (Float) -> Unit = {},
    onResetFilmTexture: () -> Unit = {},
    onResetGrainAndFilm: () -> Unit = {},
    selectedHslChannel: HslColorChannel = HslColorChannel.RED,
    onSelectHslChannel: (HslColorChannel) -> Unit = {},
    onHslHueLive: (HslColorChannel, Float) -> Unit = { _, _ -> },
    onHslSaturationLive: (HslColorChannel, Float) -> Unit = { _, _ -> },
    onHslLuminanceLive: (HslColorChannel, Float) -> Unit = { _, _ -> },
    onResetHslHue: (HslColorChannel) -> Unit = {},
    onResetHslSaturation: (HslColorChannel) -> Unit = {},
    onResetHslLuminance: (HslColorChannel) -> Unit = {},
    onResetHslChannel: (HslColorChannel) -> Unit = {},
    onResetAllHsl: () -> Unit = {},
    onCommitDraft: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AdjustmentSliderRow(
            label = "Brightness",
            valueText = "${(editState.brightness * 100f).roundToInt()}",
            value = editState.brightness,
            valueRange = -1f..1f,
            onValueChange = onBrightnessLive,
            onValueChangeFinished = onCommitDraft,
            testTag = "photo_slider_brightness",
            onReset = onResetBrightness,
            isModified = abs(editState.brightness) > 0.005f,
            resetContentDescription = stringResource(R.string.photo_reset_brightness),
            resetTestTag = "photo_reset_brightness_button",
        )
        AdjustmentSliderRow(
            label = "Contrast",
            valueText = "${((editState.contrast - 1f) * 100f).roundToInt()}",
            value = editState.contrast,
            valueRange = 0.2f..2.0f,
            onValueChange = onContrastLive,
            onValueChangeFinished = onCommitDraft,
            testTag = "photo_slider_contrast",
            onReset = onResetContrast,
            isModified = abs(editState.contrast - 1f) > 0.005f,
            resetContentDescription = stringResource(R.string.photo_reset_contrast),
            resetTestTag = "photo_reset_contrast_button",
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Color Grading",
                style = MaterialTheme.typography.labelLarge,
                color = LocalStudioColors.current.photoAccent,
            )
            TextButton(
                onClick = onResetColorGrading,
                enabled = editState.hasColorGradingAdjustments,
                modifier = Modifier.testTag("photo_reset_color_grading_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.RestartAlt,
                    contentDescription = stringResource(R.string.photo_reset_color_grading),
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.size(4.dp))
                Text("Reset All")
            }
        }

        AdjustmentSliderRow(
            label = "Temperature",
            valueText = "${(editState.warmth * 100f).roundToInt()}",
            value = editState.warmth,
            valueRange = -1f..1f,
            onValueChange = onWarmthLive,
            onValueChangeFinished = onCommitDraft,
            testTag = "photo_slider_warmth",
            onReset = onResetWarmth,
            isModified = abs(editState.warmth) > 0.005f,
            resetContentDescription = stringResource(R.string.photo_reset_temperature),
            resetTestTag = "photo_reset_temperature_button",
        )
        AdjustmentSliderRow(
            label = "Tint",
            valueText = "${(editState.tint * 100f).roundToInt()}",
            value = editState.tint,
            valueRange = -1f..1f,
            onValueChange = onTintLive,
            onValueChangeFinished = onCommitDraft,
            testTag = "photo_slider_tint",
            onReset = onResetTint,
            isModified = abs(editState.tint) > 0.005f,
            resetContentDescription = stringResource(R.string.photo_reset_tint),
            resetTestTag = "photo_reset_tint_button",
        )
        AdjustmentSliderRow(
            label = "Saturation",
            valueText = "${((editState.saturation - 1f) * 100f).roundToInt()}",
            value = editState.saturation,
            valueRange = 0f..2.0f,
            onValueChange = onSaturationLive,
            onValueChangeFinished = onCommitDraft,
            testTag = "photo_slider_saturation",
            onReset = onResetSaturation,
            isModified = abs(editState.saturation - 1f) > 0.005f,
            resetContentDescription = stringResource(R.string.photo_reset_saturation),
            resetTestTag = "photo_reset_saturation_button",
        )
        AdjustmentSliderRow(
            label = "Vibrance",
            valueText = "${(editState.vibrance * 100f).roundToInt()}",
            value = editState.vibrance,
            valueRange = -1f..1f,
            onValueChange = onVibranceLive,
            onValueChangeFinished = onCommitDraft,
            testTag = "photo_slider_vibrance",
            onReset = onResetVibrance,
            isModified = abs(editState.vibrance) > 0.005f,
            resetContentDescription = stringResource(R.string.photo_reset_vibrance),
            resetTestTag = "photo_reset_vibrance_button",
        )

        // --- Highlights & Shadows ---
        AdjustmentSectionHeader(
            title = "Highlights & Shadows",
            resetEnabled = editState.hasToneRecoveryAdjustments,
            resetContentDescription = stringResource(R.string.photo_reset_highlights_shadows),
            resetTestTag = "photo_reset_highlights_shadows_button",
            onReset = onResetHighlightsShadows,
        )
        AdjustmentSliderRow(
            label = "Highlights",
            valueText = "${(editState.highlights * 100f).roundToInt()}",
            value = editState.highlights,
            valueRange = -1f..1f,
            onValueChange = onHighlightsLive,
            onValueChangeFinished = onCommitDraft,
            testTag = "photo_slider_highlights",
            onReset = onResetHighlights,
            isModified = abs(editState.highlights) > 0.005f,
            resetContentDescription = stringResource(R.string.photo_reset_highlights),
            resetTestTag = "photo_reset_highlights_button",
        )
        AdjustmentSliderRow(
            label = "Shadows",
            valueText = "${(editState.shadows * 100f).roundToInt()}",
            value = editState.shadows,
            valueRange = -1f..1f,
            onValueChange = onShadowsLive,
            onValueChangeFinished = onCommitDraft,
            testTag = "photo_slider_shadows",
            onReset = onResetShadows,
            isModified = abs(editState.shadows) > 0.005f,
            resetContentDescription = stringResource(R.string.photo_reset_shadows),
            resetTestTag = "photo_reset_shadows_button",
        )

        // --- Sharpness & Clarity ---
        AdjustmentSectionHeader(
            title = "Sharpness & Clarity",
            resetEnabled = editState.hasDetailAdjustments,
            resetContentDescription = stringResource(R.string.photo_reset_sharpness_clarity),
            resetTestTag = "photo_reset_sharpness_clarity_button",
            onReset = onResetSharpnessClarity,
        )
        AdjustmentSliderRow(
            label = "Sharpness",
            valueText = "${(editState.sharpness * 100f).roundToInt()}",
            value = editState.sharpness,
            valueRange = 0f..1f,
            onValueChange = onSharpnessLive,
            onValueChangeFinished = onCommitDraft,
            testTag = "photo_slider_sharpness",
            onReset = onResetSharpness,
            isModified = abs(editState.sharpness) > 0.005f,
            resetContentDescription = stringResource(R.string.photo_reset_sharpness),
            resetTestTag = "photo_reset_sharpness_button",
        )
        AdjustmentSliderRow(
            label = "Clarity",
            valueText = "${(editState.clarity * 100f).roundToInt()}",
            value = editState.clarity,
            valueRange = -1f..1f,
            onValueChange = onClarityLive,
            onValueChangeFinished = onCommitDraft,
            testTag = "photo_slider_clarity",
            onReset = onResetClarity,
            isModified = abs(editState.clarity) > 0.005f,
            resetContentDescription = stringResource(R.string.photo_reset_clarity),
            resetTestTag = "photo_reset_clarity_button",
        )

        // --- Vignette ---
        AdjustmentSectionHeader(
            title = "Vignette",
            resetEnabled = editState.hasVignetteAdjustments,
            resetContentDescription = stringResource(R.string.photo_reset_vignette),
            resetTestTag = "photo_reset_vignette_button",
            onReset = onResetVignette,
        )
        AdjustmentSliderRow(
            label = "Intensity",
            valueText = "${(editState.vignetteIntensity * 100f).roundToInt()}",
            value = editState.vignetteIntensity,
            valueRange = -1f..1f,
            onValueChange = onVignetteIntensityLive,
            onValueChangeFinished = onCommitDraft,
            testTag = "photo_slider_vignette_intensity",
            onReset = onResetVignetteIntensity,
            isModified = abs(editState.vignetteIntensity) > 0.005f,
            resetContentDescription = stringResource(R.string.photo_reset_vignette_intensity),
            resetTestTag = "photo_reset_vignette_intensity_button",
        )
        AdjustmentSliderRow(
            label = "Size",
            valueText = "${(editState.vignetteSize * 100f).roundToInt()}%",
            value = editState.vignetteSize,
            valueRange = 0f..1f,
            onValueChange = onVignetteSizeLive,
            onValueChangeFinished = onCommitDraft,
            testTag = "photo_slider_vignette_size",
            onReset = onResetVignetteSize,
            isModified = abs(editState.vignetteSize - 0.5f) > 0.005f,
            resetContentDescription = stringResource(R.string.photo_reset_vignette_size),
            resetTestTag = "photo_reset_vignette_size_button",
        )
        AdjustmentSliderRow(
            label = "Softness",
            valueText = "${(editState.vignetteSoftness * 100f).roundToInt()}%",
            value = editState.vignetteSoftness,
            valueRange = 0.05f..1f,
            onValueChange = onVignetteSoftnessLive,
            onValueChangeFinished = onCommitDraft,
            testTag = "photo_slider_vignette_softness",
            onReset = onResetVignetteSoftness,
            isModified = abs(editState.vignetteSoftness - 0.6f) > 0.005f,
            resetContentDescription = stringResource(R.string.photo_reset_vignette_softness),
            resetTestTag = "photo_reset_vignette_softness_button",
        )

        // --- Grain & Film Effect ---
        AdjustmentSectionHeader(
            title = "Grain & Film",
            resetEnabled = editState.hasFilmEffects,
            resetContentDescription = stringResource(R.string.photo_reset_grain_film),
            resetTestTag = "photo_reset_grain_film_button",
            onReset = onResetGrainAndFilm,
        )
        AdjustmentSliderRow(
            label = "Film Grain",
            valueText = "${(editState.filmGrain * 100f).roundToInt()}%",
            value = editState.filmGrain,
            valueRange = 0f..1f,
            onValueChange = onFilmGrainLive,
            onValueChangeFinished = onCommitDraft,
            testTag = "photo_slider_film_grain",
            onReset = onResetFilmGrain,
            isModified = editState.filmGrain > 0.005f,
            resetContentDescription = stringResource(R.string.photo_reset_film_grain),
            resetTestTag = "photo_reset_film_grain_button",
        )
        AdjustmentSliderRow(
            label = "Film Texture",
            valueText = "${(editState.filmTexture * 100f).roundToInt()}%",
            value = editState.filmTexture,
            valueRange = 0f..1f,
            onValueChange = onFilmTextureLive,
            onValueChangeFinished = onCommitDraft,
            testTag = "photo_slider_film_texture",
            onReset = onResetFilmTexture,
            isModified = editState.filmTexture > 0.005f,
            resetContentDescription = stringResource(R.string.photo_reset_film_texture),
            resetTestTag = "photo_reset_film_texture_button",
        )

        // --- HSL Color Mixer ---
        val channelAdj = editState.hslAdjustments[selectedHslChannel] ?: HslChannelAdjustment()
        AdjustmentSectionHeader(
            title = "HSL Color Mixer",
            resetEnabled = editState.hasHslAdjustments,
            resetContentDescription = stringResource(R.string.photo_reset_hsl_all),
            resetTestTag = "photo_reset_hsl_all_button",
            resetLabel = "Reset All",
            onReset = onResetAllHsl,
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(HslColorChannel.entries, key = { it.name }) { channel ->
                val selected = channel == selectedHslChannel
                val hasChange = editState.hslAdjustments[channel]?.isNeutral == false
                val swatch = when (channel) {
                    HslColorChannel.RED -> Color(0xFFEF4444)
                    HslColorChannel.ORANGE -> Color(0xFFF97316)
                    HslColorChannel.YELLOW -> Color(0xFFEAB308)
                    HslColorChannel.GREEN -> Color(0xFF22C55E)
                    HslColorChannel.AQUA -> Color(0xFF06B6D4)
                    HslColorChannel.BLUE -> Color(0xFF3B82F6)
                    HslColorChannel.PURPLE -> Color(0xFF8B5CF6)
                    HslColorChannel.MAGENTA -> Color(0xFFEC4899)
                }
                FilterChip(
                    selected = selected,
                    onClick = { onSelectHslChannel(channel) },
                    leadingIcon = {
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(MaterialTheme.shapes.extraLarge)
                                .background(swatch),
                        )
                    },
                    label = {
                        Text(if (hasChange) "${channel.label}•" else channel.label)
                    },
                    modifier = Modifier.testTag("photo_hsl_channel_${channel.name.lowercase()}"),
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${selectedHslChannel.label} Channel",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(
                onClick = { onResetHslChannel(selectedHslChannel) },
                enabled = !channelAdj.isNeutral,
                modifier = Modifier.testTag("photo_reset_hsl_channel_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.RestartAlt,
                    contentDescription = stringResource(R.string.photo_reset_hsl_channel),
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.size(4.dp))
                Text("Reset ${selectedHslChannel.label}")
            }
        }
        AdjustmentSliderRow(
            label = "Hue",
            valueText = "${(channelAdj.hue * 100f).roundToInt()}",
            value = channelAdj.hue,
            valueRange = -1f..1f,
            onValueChange = { onHslHueLive(selectedHslChannel, it) },
            onValueChangeFinished = onCommitDraft,
            testTag = "photo_slider_hsl_hue",
            onReset = { onResetHslHue(selectedHslChannel) },
            isModified = abs(channelAdj.hue) > 0.005f,
            resetContentDescription = stringResource(R.string.photo_reset_hsl_hue),
            resetTestTag = "photo_reset_hsl_hue_button",
        )
        AdjustmentSliderRow(
            label = "Saturation",
            valueText = "${(channelAdj.saturation * 100f).roundToInt()}",
            value = channelAdj.saturation,
            valueRange = -1f..1f,
            onValueChange = { onHslSaturationLive(selectedHslChannel, it) },
            onValueChangeFinished = onCommitDraft,
            testTag = "photo_slider_hsl_saturation",
            onReset = { onResetHslSaturation(selectedHslChannel) },
            isModified = abs(channelAdj.saturation) > 0.005f,
            resetContentDescription = stringResource(R.string.photo_reset_hsl_saturation),
            resetTestTag = "photo_reset_hsl_saturation_button",
        )
        AdjustmentSliderRow(
            label = "Luminance",
            valueText = "${(channelAdj.luminance * 100f).roundToInt()}",
            value = channelAdj.luminance,
            valueRange = -1f..1f,
            onValueChange = { onHslLuminanceLive(selectedHslChannel, it) },
            onValueChangeFinished = onCommitDraft,
            testTag = "photo_slider_hsl_luminance",
            onReset = { onResetHslLuminance(selectedHslChannel) },
            isModified = abs(channelAdj.luminance) > 0.005f,
            resetContentDescription = stringResource(R.string.photo_reset_hsl_luminance),
            resetTestTag = "photo_reset_hsl_luminance_button",
        )
    }
}

@Composable
private fun AdjustmentSectionHeader(
    title: String,
    resetEnabled: Boolean,
    resetContentDescription: String,
    resetTestTag: String,
    resetLabel: String = "Reset",
    onReset: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = LocalStudioColors.current.photoAccent,
        )
        TextButton(
            onClick = onReset,
            enabled = resetEnabled,
            modifier = Modifier.testTag(resetTestTag),
        ) {
            Icon(
                imageVector = Icons.Rounded.RestartAlt,
                contentDescription = resetContentDescription,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.size(4.dp))
            Text(resetLabel)
        }
    }
}

@Composable
internal fun FiltersPanel(
    editState: PhotoEditState,
    onSelectFilter: (PhotoFilterPreset) -> Unit,
    onResetFilter: () -> Unit = { onSelectFilter(PhotoFilterPreset.NONE) },
    onStrengthLive: (Float) -> Unit,
    onCommitDraft: () -> Unit,
) {
    val studioColors = LocalStudioColors.current
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Offline Filters & Presets",
                style = MaterialTheme.typography.labelLarge,
            )
            if (editState.filter != PhotoFilterPreset.NONE) {
                TextButton(
                    onClick = onResetFilter,
                    modifier = Modifier.testTag("photo_filter_reset_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RestartAlt,
                        contentDescription = stringResource(R.string.photo_filter_original),
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.size(4.dp))
                    Text("Original")
                }
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(PhotoFilterPreset.entries, key = { it.name }) { preset ->
                val selected = editState.filter == preset
                val swatchColor = when (preset) {
                    PhotoFilterPreset.NONE -> MaterialTheme.colorScheme.onSurfaceVariant
                    PhotoFilterPreset.NATURAL -> Color(0xFF34D399)
                    PhotoFilterPreset.WARM -> Color(0xFFF59E0B)
                    PhotoFilterPreset.COOL -> Color(0xFF38BDF8)
                    PhotoFilterPreset.VINTAGE -> Color(0xFFB45309)
                    PhotoFilterPreset.BLACK_AND_WHITE -> Color(0xFF64748B)
                    PhotoFilterPreset.CINEMATIC -> Color(0xFF0E7490)
                    PhotoFilterPreset.PORTRAIT -> Color(0xFFFDA4AF)
                    PhotoFilterPreset.VIVID -> studioColors.photoAccent
                    PhotoFilterPreset.WARM_FILM -> studioColors.audioAccent
                    PhotoFilterPreset.COOL_MIST -> studioColors.videoAccent
                    PhotoFilterPreset.MONO -> Color(0xFFCBD5E1)
                    PhotoFilterPreset.SEPIA -> Color(0xFFD97706)
                    PhotoFilterPreset.CRISP_CONTRAST -> studioColors.unifiedAccent
                }
                Surface(
                    onClick = { onSelectFilter(preset) },
                    shape = MaterialTheme.shapes.medium,
                    color = if (selected) studioColors.photoContainer else MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(
                        if (selected) 1.5.dp else 1.dp,
                        if (selected) studioColors.photoAccent else MaterialTheme.colorScheme.outlineVariant,
                    ),
                    modifier = Modifier.testTag("photo_filter_${preset.name.lowercase()}"),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(MaterialTheme.shapes.small)
                                .background(swatchColor),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                        Text(
                            text = preset.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) studioColors.photoAccent else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }

        if (editState.filter != PhotoFilterPreset.NONE) {
            AdjustmentSliderRow(
                label = "Filter Strength",
                valueText = "${(editState.filterStrength * 100f).roundToInt()}%",
                value = editState.filterStrength,
                valueRange = 0f..1f,
                onValueChange = onStrengthLive,
                onValueChangeFinished = onCommitDraft,
                testTag = "photo_slider_filter_strength",
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ResizePanel(
    editState: PhotoEditState,
    outputWidth: Int,
    outputHeight: Int,
    onApplyScalePercent: (Int) -> Unit,
    onApplyMaxEdge: (Int) -> Unit,
    onApplyCustom: (Int?, Int?, Boolean) -> Unit,
    onResetResize: () -> Unit,
) {
    var widthInput by remember(editState.resizeWidth, outputWidth) {
        mutableStateOf((editState.resizeWidth ?: outputWidth).takeIf { it > 0 }?.toString().orEmpty())
    }
    var heightInput by remember(editState.resizeHeight, outputHeight) {
        mutableStateOf((editState.resizeHeight ?: outputHeight).takeIf { it > 0 }?.toString().orEmpty())
    }
    var lockAspect by remember(editState.resizeLockAspect) { mutableStateOf(editState.resizeLockAspect) }

    val (croppedW, croppedH) = remember(
        editState.sourceWidth,
        editState.sourceHeight,
        editState.rotationQuarterTurns,
        editState.cropRect,
    ) {
        PhotoColorMath.computeCroppedDimensions(editState.sourceWidth, editState.sourceHeight, editState)
    }
    val aspectRatio = remember(croppedW, croppedH, outputWidth, outputHeight) {
        val baseW = croppedW.takeIf { it > 0 } ?: outputWidth.takeIf { it > 0 } ?: 1
        val baseH = croppedH.takeIf { it > 0 } ?: outputHeight.takeIf { it > 0 } ?: 1
        baseW.toFloat() / baseH.toFloat()
    }

    val parsedW = widthInput.toIntOrNull()
    val parsedH = heightInput.toIntOrNull()
    val validationError = remember(parsedW, parsedH) {
        PhotoColorMath.validateResizeDimensions(parsedW, parsedH)
    }
    val estimatedRamMb = remember(parsedW, parsedH) {
        if (parsedW != null && parsedH != null && validationError == null) {
            PhotoColorMath.estimateArgbMemoryMb(parsedW, parsedH)
        } else {
            PhotoColorMath.estimateArgbMemoryMb(outputWidth, outputHeight)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "Resolution Presets (Output: ${outputWidth}×${outputHeight} px · ~${"%.1f".format(estimatedRamMb)} MB RAM)",
            style = MaterialTheme.typography.labelLarge,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilledTonalButton(onClick = { onApplyScalePercent(100) }) { Text("Original") }
            FilledTonalButton(onClick = { onApplyScalePercent(75) }) { Text("75%") }
            FilledTonalButton(onClick = { onApplyScalePercent(50) }) { Text("50%") }
            FilledTonalButton(onClick = { onApplyMaxEdge(1280) }) { Text("720p (1280px)") }
            FilledTonalButton(onClick = { onApplyMaxEdge(1920) }) { Text("1080p (1920px)") }
            FilledTonalButton(onClick = { onApplyMaxEdge(3840) }) { Text("4K (3840px)") }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = widthInput,
                onValueChange = { raw ->
                    val digits = raw.filter { ch -> ch.isDigit() }.take(5)
                    widthInput = digits
                    if (lockAspect) {
                        val w = digits.toIntOrNull()
                        if (w != null && w > 0) {
                            heightInput = (w / aspectRatio).roundToInt().coerceAtLeast(1).toString()
                        }
                    }
                },
                label = { Text("Width (px)") },
                isError = validationError?.startsWith("Width") == true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("photo_resize_width_input"),
            )
            OutlinedTextField(
                value = heightInput,
                onValueChange = { raw ->
                    val digits = raw.filter { ch -> ch.isDigit() }.take(5)
                    heightInput = digits
                    if (lockAspect) {
                        val h = digits.toIntOrNull()
                        if (h != null && h > 0) {
                            widthInput = (h * aspectRatio).roundToInt().coerceAtLeast(1).toString()
                        }
                    }
                },
                label = { Text("Height (px)") },
                isError = validationError?.startsWith("Height") == true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("photo_resize_height_input"),
            )
        }

        if (validationError != null) {
            Text(
                text = "$validationError (Allowed: ${PhotoColorMath.MIN_EXPORT_DIMENSION}–${PhotoColorMath.MAX_EXPORT_DIMENSION}px)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("photo_resize_error_text"),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Rounded.AspectRatio, contentDescription = null, modifier = Modifier.size(18.dp))
                Text("Lock Aspect Ratio", style = MaterialTheme.typography.bodySmall)
            }
            Switch(
                checked = lockAspect,
                onCheckedChange = { enabled ->
                    lockAspect = enabled
                    if (enabled) {
                        val w = widthInput.toIntOrNull()
                        if (w != null && w > 0) {
                            heightInput = (w / aspectRatio).roundToInt().coerceAtLeast(1).toString()
                        }
                    }
                },
                modifier = Modifier.testTag("photo_resize_lock_switch"),
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = {
                    val w = widthInput.toIntOrNull()
                    val h = heightInput.toIntOrNull()
                    onApplyCustom(w, h, lockAspect)
                },
                enabled = validationError == null && parsedW != null && parsedH != null,
                modifier = Modifier.testTag("photo_resize_apply_button"),
            ) {
                Text("Apply Resize")
            }
            OutlinedButton(onClick = onResetResize) {
                Text("Reset Size")
            }
        }
    }
}

@Composable
private fun AdjustmentSliderRow(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    testTag: String,
    onReset: (() -> Unit)? = null,
    isModified: Boolean = false,
    resetContentDescription: String? = null,
    resetTestTag: String? = null,
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = label, style = MaterialTheme.typography.labelLarge)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = valueText,
                    style = MaterialTheme.typography.labelMedium,
                    color = LocalStudioColors.current.photoAccent,
                )
                if (onReset != null) {
                    IconButton(
                        onClick = onReset,
                        enabled = isModified,
                        modifier = if (resetTestTag != null) Modifier.testTag(resetTestTag) else Modifier,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RestartAlt,
                            contentDescription = resetContentDescription,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PhotoExportDialog(
    defaultFileName: String,
    outputWidth: Int,
    outputHeight: Int,
    isExporting: Boolean,
    exportProgress: Float,
    exportStageLabel: String,
    onDismiss: () -> Unit,
    onExportToGallery: (PhotoExportFormat, Int, String, Int?) -> Unit,
    onLaunchSaveAsPicker: (PhotoExportFormat, Int, String, Int?) -> Unit,
) {
    var selectedFormat by remember { mutableStateOf(PhotoExportFormat.JPEG) }
    var qualityPercent by remember { mutableIntStateOf(92) }
    var qualitySlider by remember { mutableFloatStateOf(92f) }
    var selectedMaxEdge by remember { mutableStateOf<Int?>(null) }
    var fileName by remember(defaultFileName) {
        mutableStateOf(defaultFileName.substringBeforeLast('.').ifBlank { "dauson_photo" } + "_edited")
    }
    val supportsDirectGallery = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    val (resolvedOutW, resolvedOutH) = PhotoColorMath.fitWithinMaxDimensions(
        width = outputWidth,
        height = outputHeight,
        maxEdgePx = selectedMaxEdge,
    )

    val resolutionPresets: List<Pair<String, Int?>> = listOf(
        "Canvas" to null,
        "2048px Max" to 2048,
        "1080px Max" to 1080,
    )

    AlertDialog(
        onDismissRequest = { if (!isExporting) onDismiss() },
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("Export Edited Photo") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                StudioBadge(
                    text = "OUTPUT: ${resolvedOutW}×${resolvedOutH} px",
                    accentColor = LocalStudioColors.current.photoAccent,
                    containerColor = LocalStudioColors.current.photoContainer,
                )

                OutlinedTextField(
                    value = fileName,
                    onValueChange = { fileName = it },
                    label = { Text("File Name") },
                    singleLine = true,
                    enabled = !isExporting,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("photo_export_filename_input"),
                )

                Text(text = "Format", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PhotoExportFormat.entries.forEach { format ->
                        FilterChip(
                            selected = selectedFormat == format,
                            onClick = { if (!isExporting) selectedFormat = format },
                            label = { Text(format.label) },
                            modifier = Modifier.testTag("photo_export_format_${format.name.lowercase()}"),
                        )
                    }
                }

                Text(text = "Resolution", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    resolutionPresets.forEach { (label, capPx) ->
                        FilterChip(
                            selected = selectedMaxEdge == capPx,
                            onClick = { if (!isExporting) selectedMaxEdge = capPx },
                            label = { Text(label) },
                            modifier = Modifier.testTag("photo_export_res_${capPx ?: "canvas"}"),
                        )
                    }
                }

                if (selectedFormat.supportsQuality) {
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("Quality", style = MaterialTheme.typography.labelLarge)
                            Text("${qualityPercent}%", style = MaterialTheme.typography.labelMedium)
                        }
                        Slider(
                            value = qualitySlider,
                            onValueChange = {
                                if (!isExporting) {
                                    qualitySlider = it
                                    qualityPercent = it.roundToInt()
                                }
                            },
                            valueRange = 50f..100f,
                            enabled = !isExporting,
                        )
                    }
                }

                if (isExporting) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LinearProgressIndicator(
                            progress = { exportProgress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            text = exportStageLabel.ifBlank { "Exporting..." },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { onLaunchSaveAsPicker(selectedFormat, qualityPercent, fileName, selectedMaxEdge) },
                    enabled = !isExporting && fileName.isNotBlank(),
                    modifier = Modifier.testTag("photo_export_save_as_button"),
                ) {
                    Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(4.dp))
                    Text("Save As...")
                }
                if (supportsDirectGallery) {
                    Button(
                        onClick = { onExportToGallery(selectedFormat, qualityPercent, fileName, selectedMaxEdge) },
                        enabled = !isExporting && fileName.isNotBlank(),
                        modifier = Modifier.testTag("photo_export_gallery_button"),
                    ) {
                        Icon(Icons.Rounded.SaveAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(4.dp))
                        Text("Save to Pictures")
                    }
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isExporting,
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}
