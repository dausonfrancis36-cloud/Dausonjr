package com.example.ui.video

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.BrandingWatermark
import androidx.compose.material.icons.automirrored.rounded.MergeType
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FileCopy
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.FilterBAndW
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.video.VideoAspectRatioPreset
import com.example.domain.video.VideoClipEdits
import com.example.domain.video.VideoEditMath
import com.example.domain.video.VideoExportFrameRate
import com.example.domain.video.VideoExportResolution
import com.example.domain.video.VideoFilterPreset
import com.example.domain.video.VideoTextOverlay
import com.example.domain.video.VideoTimelineSegment
import com.example.domain.video.VideoToolCategory
import com.example.domain.video.VideoTrimMath
import com.example.domain.video.VideoWatermarkConfig
import com.example.domain.video.VideoWatermarkCorner
import com.example.ui.theme.LocalStudioColors

@Composable
fun VideoEditingToolsPanel(
    state: VideoTrimUiState,
    selectedSegment: VideoTimelineSegment,
    onSelectCategory: (VideoToolCategory) -> Unit,
    onImportClip: () -> Unit,
    onFocusTrim: () -> Unit,
    onSplitAtPlayhead: () -> Unit,
    onRequestDeleteSelected: () -> Unit,
    onOpenMerge: () -> Unit,
    onDuplicateSelected: () -> Unit,
    onRequestReplaceSelected: () -> Unit,
    onCloneSelected: () -> Unit,
    onOpenExportDialog: () -> Unit,
    viewModel: VideoTrimViewModel,
    trimContent: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val studioColors = LocalStudioColors.current
    val activeCategory = state.activeToolCategory

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
            .fillMaxWidth()
            .testTag("video_bottom_tools_panel"),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            VideoToolCategoryBar(
                activeCategory = activeCategory,
                selectedSegment = selectedSegment,
                onSelectCategory = onSelectCategory,
            )
            VideoToolCategoryContent(
                state = state,
                selectedSegment = selectedSegment,
                onImportClip = onImportClip,
                onFocusTrim = onFocusTrim,
                onSplitAtPlayhead = onSplitAtPlayhead,
                onRequestDeleteSelected = onRequestDeleteSelected,
                onOpenMerge = onOpenMerge,
                onDuplicateSelected = onDuplicateSelected,
                onRequestReplaceSelected = onRequestReplaceSelected,
                onCloneSelected = onCloneSelected,
                onOpenExportDialog = onOpenExportDialog,
                viewModel = viewModel,
                trimContent = trimContent,
            )
        }
    }
}

@Composable
fun VideoToolCategoryBar(
    activeCategory: VideoToolCategory,
    selectedSegment: VideoTimelineSegment,
    onSelectCategory: (VideoToolCategory) -> Unit,
    modifier: Modifier = Modifier,
) {
    val studioColors = LocalStudioColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .testTag("video_tool_category_bar"),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        VideoToolCategory.entries.forEach { category ->
            val selected = category == activeCategory
            val hasBadge = when (category) {
                VideoToolCategory.TRANSFORM -> selectedSegment.edits.hasTransformEdits
                VideoToolCategory.COLOR -> selectedSegment.edits.hasColorEdits
                VideoToolCategory.SPEED -> selectedSegment.edits.hasSpeedEdits
                VideoToolCategory.AUDIO -> selectedSegment.edits.hasAudioEdits
                VideoToolCategory.TEXT -> selectedSegment.edits.hasOverlayEdits
                else -> false
            }
            Surface(
                onClick = { onSelectCategory(category) },
                shape = RoundedCornerShape(10.dp),
                color = if (selected) studioColors.videoContainer else Color.Transparent,
                border = if (selected) {
                    BorderStroke(1.dp, studioColors.videoAccent.copy(alpha = 0.55f))
                } else {
                    null
                },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("video_tool_tab_${category.name.lowercase()}"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = categoryIcon(category),
                        contentDescription = category.label,
                        tint = if (selected) studioColors.videoAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = category.label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) studioColors.videoAccent else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                    )
                    if (hasBadge) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(studioColors.videoAccent),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun VideoToolCategoryContent(
    state: VideoTrimUiState,
    selectedSegment: VideoTimelineSegment,
    onImportClip: () -> Unit,
    onFocusTrim: () -> Unit,
    onSplitAtPlayhead: () -> Unit,
    onRequestDeleteSelected: () -> Unit,
    onOpenMerge: () -> Unit,
    onDuplicateSelected: () -> Unit,
    onRequestReplaceSelected: () -> Unit,
    onCloneSelected: () -> Unit,
    onOpenExportDialog: () -> Unit,
    viewModel: VideoTrimViewModel,
    trimContent: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedContent(
        targetState = state.activeToolCategory,
        transitionSpec = { fadeIn() togetherWith fadeOut() },
        label = "video_tool_category_content",
        modifier = modifier,
    ) { category ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when (category) {
                VideoToolCategory.EDIT -> EditActionsSection(
                    segmentsCount = state.segments.size,
                    hasSelection = state.selectedSegmentId != null,
                    isExporting = state.isExporting,
                    onImportClip = onImportClip,
                    onFocusTrim = onFocusTrim,
                    onSplitAtPlayhead = onSplitAtPlayhead,
                    onRequestDeleteSelected = onRequestDeleteSelected,
                    onOpenMerge = onOpenMerge,
                    onDuplicateSelected = onDuplicateSelected,
                    onRequestReplaceSelected = onRequestReplaceSelected,
                    onCloneSelected = onCloneSelected,
                    trimContent = trimContent,
                )
                VideoToolCategory.TRANSFORM -> TransformToolsSection(
                    edits = selectedSegment.edits,
                    enabled = !state.isExporting,
                    onAspectRatio = viewModel::setAspectRatio,
                    onRotate90 = viewModel::rotateSelectedClip90,
                    onFlipH = viewModel::toggleFlipHorizontal,
                    onFlipV = viewModel::toggleFlipVertical,
                    onSliderStart = viewModel::recordUndoCheckpoint,
                    onUpdateEdits = { fn -> viewModel.updateSelectedEdits(recordUndo = false, transform = fn) },
                    onReset = viewModel::resetSelectedTransform,
                )
                VideoToolCategory.COLOR -> ColorToolsSection(
                    edits = selectedSegment.edits,
                    enabled = !state.isExporting,
                    onSelectFilter = viewModel::setFilterPreset,
                    onSliderStart = viewModel::recordUndoCheckpoint,
                    onUpdateEdits = { fn -> viewModel.updateSelectedEdits(recordUndo = false, transform = fn) },
                    onReset = viewModel::resetSelectedColor,
                )
                VideoToolCategory.SPEED -> SpeedToolsSection(
                    edits = selectedSegment.edits,
                    enabled = !state.isExporting,
                    onSetSpeedPreset = { s -> viewModel.setPlaybackSpeed(s, recordUndo = true) },
                    onSliderStart = viewModel::recordUndoCheckpoint,
                    onSetSpeedDrag = { s -> viewModel.setPlaybackSpeed(s, recordUndo = false) },
                    onReset = { viewModel.setPlaybackSpeed(1f, recordUndo = true) },
                )
                VideoToolCategory.AUDIO -> AudioToolsSection(
                    edits = selectedSegment.edits,
                    hasAudioTrack = selectedSegment.hasAudioTrack,
                    enabled = !state.isExporting,
                    onToggleMute = viewModel::toggleSelectedMute,
                    onSliderStart = viewModel::recordUndoCheckpoint,
                    onUpdateEdits = { fn -> viewModel.updateSelectedEdits(recordUndo = false, transform = fn) },
                    onReset = viewModel::resetSelectedAudio,
                )
                VideoToolCategory.TEXT -> TextAndWatermarkSection(
                    edits = selectedSegment.edits,
                    enabled = !state.isExporting,
                    onAddOverlay = viewModel::addTextOverlay,
                    onUpdateOverlay = { ov -> viewModel.updateTextOverlay(ov, recordUndo = false) },
                    onDeleteOverlay = viewModel::deleteTextOverlay,
                    onUpdateWatermark = { wm -> viewModel.updateWatermark(wm, recordUndo = false) },
                    onSliderStart = viewModel::recordUndoCheckpoint,
                )
                VideoToolCategory.EXPORT -> ExportToolsSection(
                    state = state,
                    selectedSegment = selectedSegment,
                    onSelectResolution = viewModel::setExportResolution,
                    onSelectFrameRate = viewModel::setExportFrameRate,
                    onToggleFastLossless = viewModel::setUseFastLosslessWhenUnedited,
                    onOpenExportDialog = onOpenExportDialog,
                    onOpenMerge = onOpenMerge,
                )
            }
        }
    }
}

private fun categoryIcon(category: VideoToolCategory): ImageVector = when (category) {
    VideoToolCategory.EDIT -> Icons.Rounded.ContentCut
    VideoToolCategory.TRANSFORM -> Icons.Rounded.Crop
    VideoToolCategory.COLOR -> Icons.Rounded.Palette
    VideoToolCategory.SPEED -> Icons.Rounded.Speed
    VideoToolCategory.AUDIO -> Icons.AutoMirrored.Rounded.VolumeUp
    VideoToolCategory.TEXT -> Icons.Rounded.TextFields
    VideoToolCategory.EXPORT -> Icons.Rounded.FileUpload
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditActionsSection(
    segmentsCount: Int,
    hasSelection: Boolean,
    isExporting: Boolean,
    onImportClip: () -> Unit,
    onFocusTrim: () -> Unit,
    onSplitAtPlayhead: () -> Unit,
    onRequestDeleteSelected: () -> Unit,
    onOpenMerge: () -> Unit,
    onDuplicateSelected: () -> Unit,
    onRequestReplaceSelected: () -> Unit,
    onCloneSelected: () -> Unit,
    trimContent: @Composable () -> Unit,
) {
    val studioColors = LocalStudioColors.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilledTonalButton(
                onClick = onImportClip,
                enabled = !isExporting,
                modifier = Modifier.testTag("video_action_import"),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(4.dp))
                Text(stringResource(R.string.video_action_import))
            }
            FilledTonalButton(
                onClick = onFocusTrim,
                enabled = hasSelection && !isExporting,
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = studioColors.videoContainer,
                    contentColor = studioColors.videoAccent,
                ),
                modifier = Modifier.testTag("video_action_trim"),
            ) {
                Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(4.dp))
                Text(stringResource(R.string.video_action_trim))
            }
            FilledTonalButton(
                onClick = onSplitAtPlayhead,
                enabled = segmentsCount > 0 && !isExporting,
                modifier = Modifier.testTag("video_action_split"),
            ) {
                Icon(Icons.Rounded.ContentCut, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(4.dp))
                Text(stringResource(R.string.video_action_split))
            }
            OutlinedButton(
                onClick = onRequestDeleteSelected,
                enabled = hasSelection && !isExporting,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                border = BorderStroke(
                    1.dp,
                    if (hasSelection && !isExporting) MaterialTheme.colorScheme.error.copy(alpha = 0.55f)
                    else MaterialTheme.colorScheme.outlineVariant,
                ),
                modifier = Modifier.testTag("video_action_delete"),
            ) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(4.dp))
                Text(stringResource(R.string.video_action_delete))
            }
            FilledTonalButton(
                onClick = onOpenMerge,
                enabled = segmentsCount >= 2 && !isExporting,
                modifier = Modifier.testTag("video_action_merge"),
            ) {
                Icon(Icons.AutoMirrored.Rounded.MergeType, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(4.dp))
                Text(stringResource(R.string.video_action_merge))
            }
            FilledTonalButton(
                onClick = onDuplicateSelected,
                enabled = hasSelection && !isExporting,
                modifier = Modifier.testTag("video_action_duplicate"),
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(4.dp))
                Text(stringResource(R.string.video_action_duplicate))
            }
            FilledTonalButton(
                onClick = onRequestReplaceSelected,
                enabled = hasSelection && !isExporting,
                modifier = Modifier.testTag("video_action_replace"),
            ) {
                Icon(Icons.Rounded.SwapHoriz, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(4.dp))
                Text(stringResource(R.string.video_action_replace))
            }
            FilledTonalButton(
                onClick = onCloneSelected,
                enabled = hasSelection && !isExporting,
                modifier = Modifier.testTag("video_action_clone"),
            ) {
                Icon(Icons.Rounded.FileCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(4.dp))
                Text(stringResource(R.string.video_action_clone))
            }
        }
        trimContent()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TransformToolsSection(
    edits: VideoClipEdits,
    enabled: Boolean,
    onAspectRatio: (VideoAspectRatioPreset) -> Unit,
    onRotate90: () -> Unit,
    onFlipH: () -> Unit,
    onFlipV: () -> Unit,
    onSliderStart: () -> Unit,
    onUpdateEdits: ((VideoClipEdits) -> VideoClipEdits) -> Unit,
    onReset: () -> Unit,
) {
    val studioColors = LocalStudioColors.current
    SectionHeader(
        title = "Transform & Framing",
        canReset = edits.hasTransformEdits && enabled,
        onReset = onReset,
        resetTag = "video_transform_reset_button",
    )

    Text("Aspect Ratio", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        VideoAspectRatioPreset.entries.forEach { preset ->
            FilterChip(
                selected = edits.aspectRatio == preset,
                onClick = { onAspectRatio(preset) },
                enabled = enabled,
                label = { Text(preset.label) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = studioColors.videoContainer,
                    selectedLabelColor = studioColors.videoAccent,
                ),
                modifier = Modifier.testTag("video_aspect_${preset.name.lowercase()}"),
            )
        }
    }

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilledTonalButton(
            onClick = onRotate90,
            enabled = enabled,
            modifier = Modifier.testTag("video_transform_rotate_90"),
        ) {
            Icon(Icons.AutoMirrored.Rounded.RotateRight, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(4.dp))
            Text("Rotate 90° (${edits.rotationDegrees}°)")
        }
        OutlinedButton(
            onClick = onFlipH,
            enabled = enabled,
            colors = if (edits.flipHorizontal) {
                ButtonDefaults.outlinedButtonColors(contentColor = studioColors.videoAccent)
            } else {
                ButtonDefaults.outlinedButtonColors()
            },
            modifier = Modifier.testTag("video_transform_flip_h"),
        ) {
            Icon(Icons.Rounded.Flip, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(4.dp))
            Text("Flip H")
        }
        OutlinedButton(
            onClick = onFlipV,
            enabled = enabled,
            colors = if (edits.flipVertical) {
                ButtonDefaults.outlinedButtonColors(contentColor = studioColors.videoAccent)
            } else {
                ButtonDefaults.outlinedButtonColors()
            },
            modifier = Modifier.testTag("video_transform_flip_v"),
        ) {
            Icon(Icons.Rounded.Flip, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(4.dp))
            Text("Flip V")
        }
    }

    LabeledSlider(
        label = "Crop / Zoom",
        valueText = String.format(java.util.Locale.US, "%.2f×", edits.cropZoom),
        value = edits.cropZoom,
        valueRange = 1f..2.5f,
        enabled = enabled,
        onValueChange = { z -> onUpdateEdits { it.copy(cropZoom = z) } },
        onValueChangeFinished = onSliderStart,
        testTag = "video_transform_zoom_slider",
    )

    if (edits.cropZoom > 1.02f) {
        LabeledSlider(
            label = "Pan Horizontal",
            valueText = "${(edits.panX * 100).toInt()}%",
            value = edits.panX,
            valueRange = -1f..1f,
            enabled = enabled,
            onValueChange = { px -> onUpdateEdits { it.copy(panX = px) } },
            onValueChangeFinished = onSliderStart,
            testTag = "video_transform_pan_x_slider",
        )
        LabeledSlider(
            label = "Pan Vertical",
            valueText = "${(edits.panY * 100).toInt()}%",
            value = edits.panY,
            valueRange = -1f..1f,
            enabled = enabled,
            onValueChange = { py -> onUpdateEdits { it.copy(panY = py) } },
            onValueChangeFinished = onSliderStart,
            testTag = "video_transform_pan_y_slider",
        )
    }

    HonestNoteBanner(
        text = "Aspect ratio framing, crop, zoom, pan, flip, and 90° rotation update live above and are rendered directly into the exported MP4 video.",
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColorToolsSection(
    edits: VideoClipEdits,
    enabled: Boolean,
    onSelectFilter: (VideoFilterPreset) -> Unit,
    onSliderStart: () -> Unit,
    onUpdateEdits: ((VideoClipEdits) -> VideoClipEdits) -> Unit,
    onReset: () -> Unit,
) {
    val studioColors = LocalStudioColors.current
    SectionHeader(
        title = "Filters & Color Grading",
        canReset = edits.hasColorEdits && enabled,
        onReset = onReset,
        resetTag = "video_color_reset_button",
    )

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        VideoFilterPreset.entries.forEach { preset ->
            FilterChip(
                selected = edits.filterPreset == preset,
                onClick = { onSelectFilter(preset) },
                enabled = enabled,
                leadingIcon = if (preset == VideoFilterPreset.NOIR) {
                    { Icon(Icons.Rounded.FilterBAndW, contentDescription = null, modifier = Modifier.size(16.dp)) }
                } else null,
                label = { Text(preset.label) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = studioColors.videoContainer,
                    selectedLabelColor = studioColors.videoAccent,
                ),
                modifier = Modifier.testTag("video_filter_${preset.name.lowercase()}"),
            )
        }
    }

    LabeledSlider(
        label = "Brightness",
        valueText = "${edits.brightness.toInt()}",
        value = edits.brightness,
        valueRange = -100f..100f,
        enabled = enabled,
        onValueChange = { v -> onUpdateEdits { it.copy(brightness = v) } },
        onValueChangeFinished = onSliderStart,
        testTag = "video_color_brightness_slider",
    )
    LabeledSlider(
        label = "Contrast",
        valueText = "${edits.contrast.toInt()}",
        value = edits.contrast,
        valueRange = -100f..100f,
        enabled = enabled,
        onValueChange = { v -> onUpdateEdits { it.copy(contrast = v) } },
        onValueChangeFinished = onSliderStart,
        testTag = "video_color_contrast_slider",
    )
    LabeledSlider(
        label = "Saturation",
        valueText = "${edits.saturation.toInt()}",
        value = edits.saturation,
        valueRange = -100f..100f,
        enabled = enabled,
        onValueChange = { v -> onUpdateEdits { it.copy(saturation = v) } },
        onValueChangeFinished = onSliderStart,
        testTag = "video_color_saturation_slider",
    )
    LabeledSlider(
        label = "Temperature",
        valueText = "${edits.temperature.toInt()}",
        value = edits.temperature,
        valueRange = -100f..100f,
        enabled = enabled,
        onValueChange = { v -> onUpdateEdits { it.copy(temperature = v) } },
        onValueChangeFinished = onSliderStart,
        testTag = "video_color_temperature_slider",
    )

    HonestNoteBanner(
        text = "Filters, brightness, contrast, saturation, and temperature use the same 4×5 RGBA color matrix in both Live Preview and Media3 MP4 export.",
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SpeedToolsSection(
    edits: VideoClipEdits,
    enabled: Boolean,
    onSetSpeedPreset: (Float) -> Unit,
    onSliderStart: () -> Unit,
    onSetSpeedDrag: (Float) -> Unit,
    onReset: () -> Unit,
) {
    val studioColors = LocalStudioColors.current
    val presets = listOf(0.25f, 0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
    SectionHeader(
        title = "Playback Speed",
        canReset = edits.hasSpeedEdits && enabled,
        onReset = onReset,
        resetTag = "video_speed_reset_button",
    )

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        presets.forEach { speed ->
            val selected = kotlin.math.abs(edits.speed - speed) < 0.03f
            FilterChip(
                selected = selected,
                onClick = { onSetSpeedPreset(speed) },
                enabled = enabled,
                label = { Text(VideoEditMath.formatSpeed(speed)) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = studioColors.videoContainer,
                    selectedLabelColor = studioColors.videoAccent,
                ),
                modifier = Modifier.testTag("video_speed_preset_${(speed * 100).toInt()}"),
            )
        }
    }

    LabeledSlider(
        label = "Speed (Slow ↔ Fast Motion)",
        valueText = VideoEditMath.formatSpeed(edits.speed),
        value = edits.speed,
        valueRange = 0.25f..2.5f,
        enabled = enabled,
        onValueChange = onSetSpeedDrag,
        onValueChangeFinished = onSliderStart,
        testTag = "video_speed_slider",
    )

    HonestNoteBanner(
        text = "Slow motion and fast motion (0.25×–2.5×) apply live in preview and are rendered into exported MP4 videos with synchronized audio and adjusted duration. Reverse playback and freeze frame are not yet implemented.",
    )
}

@Composable
private fun AudioToolsSection(
    edits: VideoClipEdits,
    hasAudioTrack: Boolean,
    enabled: Boolean,
    onToggleMute: () -> Unit,
    onSliderStart: () -> Unit,
    onUpdateEdits: ((VideoClipEdits) -> VideoClipEdits) -> Unit,
    onReset: () -> Unit,
) {
    val studioColors = LocalStudioColors.current
    SectionHeader(
        title = "Clip Audio Preview",
        canReset = edits.hasAudioEdits && enabled,
        onReset = onReset,
        resetTag = "video_audio_reset_button",
    )

    if (!hasAudioTrack) {
        HonestNoteBanner(text = "This video clip has no audio track. Audio controls apply once a clip with audio is selected.")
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
            Icon(
                imageVector = if (edits.isMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                contentDescription = null,
                tint = if (edits.isMuted) MaterialTheme.colorScheme.error else studioColors.videoAccent,
            )
            Text(
                text = if (edits.isMuted) "Muted" else "Audio Active",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        OutlinedButton(
            onClick = onToggleMute,
            enabled = enabled,
            modifier = Modifier.testTag("video_audio_mute_button"),
        ) {
            Text(if (edits.isMuted) "Unmute" else "Mute Clip")
        }
    }

    LabeledSlider(
        label = "Clip Volume",
        valueText = "${(edits.volume * 100).toInt()}%",
        value = edits.volume,
        valueRange = 0f..1f,
        enabled = enabled && !edits.isMuted,
        onValueChange = { v -> onUpdateEdits { it.copy(volume = v) } },
        onValueChangeFinished = onSliderStart,
        testTag = "video_audio_volume_slider",
    )
    LabeledSlider(
        label = "Fade In",
        valueText = String.format(java.util.Locale.US, "%.1fs", edits.fadeInMs / 1000f),
        value = edits.fadeInMs.toFloat(),
        valueRange = 0f..3000f,
        enabled = enabled && !edits.isMuted,
        onValueChange = { ms -> onUpdateEdits { it.copy(fadeInMs = ms.toLong()) } },
        onValueChangeFinished = onSliderStart,
        testTag = "video_audio_fade_in_slider",
    )
    LabeledSlider(
        label = "Fade Out",
        valueText = String.format(java.util.Locale.US, "%.1fs", edits.fadeOutMs / 1000f),
        value = edits.fadeOutMs.toFloat(),
        valueRange = 0f..3000f,
        enabled = enabled && !edits.isMuted,
        onValueChange = { ms -> onUpdateEdits { it.copy(fadeOutMs = ms.toLong()) } },
        onValueChangeFinished = onSliderStart,
        testTag = "video_audio_fade_out_slider",
    )

    HonestNoteBanner(
        text = "Mute, volume gain, and fade-in/fade-out envelopes are rendered directly into exported MP4 audio. Background music mixing, voice-over, noise reduction, and EQ are not yet implemented.",
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TextAndWatermarkSection(
    edits: VideoClipEdits,
    enabled: Boolean,
    onAddOverlay: (VideoTextOverlay) -> Unit,
    onUpdateOverlay: (VideoTextOverlay) -> Unit,
    onDeleteOverlay: (String) -> Unit,
    onUpdateWatermark: (VideoWatermarkConfig) -> Unit,
    onSliderStart: () -> Unit,
) {
    val studioColors = LocalStudioColors.current
    var draftText by remember { mutableStateOf("") }
    val paletteColors = remember {
        listOf(
            0xFFFFFFFFL,
            0xFF38BDF8L,
            0xFFFACC15L,
            0xFFFB7185L,
            0xFF4ADE80L,
            0xFF111827L,
        )
    }
    var selectedDraftColor by remember { mutableStateOf(0xFFFFFFFFL) }

    Text("Text Overlay", style = MaterialTheme.typography.titleSmall)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedTextField(
            value = draftText,
            onValueChange = { draftText = it },
            label = { Text("Add text to video preview") },
            singleLine = true,
            enabled = enabled,
            modifier = Modifier
                .weight(1f)
                .testTag("video_text_input"),
        )
        Button(
            onClick = {
                onAddOverlay(
                    VideoTextOverlay(
                        text = draftText,
                        colorArgb = selectedDraftColor,
                    ),
                )
                draftText = ""
            },
            enabled = enabled && draftText.isNotBlank(),
            modifier = Modifier.testTag("video_text_add_button"),
        ) {
            Text("Add")
        }
    }

    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        paletteColors.forEach { argb ->
            val selected = selectedDraftColor == argb
            Surface(
                onClick = { selectedDraftColor = argb },
                shape = CircleShape,
                color = Color.Transparent,
                modifier = Modifier.size(48.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Box(
                        modifier = Modifier
                            .size(if (selected) 28.dp else 22.dp)
                            .clip(CircleShape)
                            .background(Color(argb.toInt()))
                            .then(
                                if (selected) Modifier.padding(2.dp) else Modifier,
                            ),
                    )
                }
            }
        }
    }

    // Active text overlays list
    edits.textOverlays.forEachIndexed { idx, overlay ->
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = MaterialTheme.shapes.small,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = overlay.text,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = { onDeleteOverlay(overlay.id) },
                        enabled = enabled,
                        modifier = Modifier.testTag("video_text_delete_$idx"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Delete text overlay",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                LabeledSlider(
                    label = "Size",
                    valueText = "${overlay.sizeSp.toInt()}sp",
                    value = overlay.sizeSp,
                    valueRange = 12f..36f,
                    enabled = enabled,
                    onValueChange = { sz -> onUpdateOverlay(overlay.copy(sizeSp = sz)) },
                    onValueChangeFinished = onSliderStart,
                    testTag = "video_text_size_$idx",
                )
                LabeledSlider(
                    label = "Vertical Position",
                    valueText = "${(overlay.offsetYFraction * 100).toInt()}%",
                    value = overlay.offsetYFraction,
                    valueRange = 0.08f..0.92f,
                    enabled = enabled,
                    onValueChange = { y -> onUpdateOverlay(overlay.copy(offsetYFraction = y)) },
                    onValueChangeFinished = onSliderStart,
                    testTag = "video_text_y_$idx",
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Dark label background", style = MaterialTheme.typography.bodySmall)
                    Switch(
                        checked = overlay.hasBackground,
                        onCheckedChange = { bg -> onUpdateOverlay(overlay.copy(hasBackground = bg)) },
                        enabled = enabled,
                    )
                }
            }
        }
    }

    // Watermark section
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.BrandingWatermark,
                        contentDescription = null,
                        tint = studioColors.videoAccent,
                        modifier = Modifier.size(18.dp),
                    )
                    Text("Watermark", style = MaterialTheme.typography.titleSmall)
                }
                Switch(
                    checked = edits.watermark.enabled,
                    onCheckedChange = { on ->
                        onSliderStart()
                        onUpdateWatermark(edits.watermark.copy(enabled = on))
                    },
                    enabled = enabled,
                    modifier = Modifier.testTag("video_watermark_toggle"),
                )
            }
            if (edits.watermark.enabled) {
                OutlinedTextField(
                    value = edits.watermark.text,
                    onValueChange = { t -> onUpdateWatermark(edits.watermark.copy(text = t)) },
                    label = { Text("Watermark text") },
                    singleLine = true,
                    enabled = enabled,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("video_watermark_input"),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    VideoWatermarkCorner.entries.forEach { corner ->
                        FilterChip(
                            selected = edits.watermark.corner == corner,
                            onClick = { onUpdateWatermark(edits.watermark.copy(corner = corner)) },
                            label = { Text(corner.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = studioColors.videoContainer,
                                selectedLabelColor = studioColors.videoAccent,
                            ),
                        )
                    }
                }
                LabeledSlider(
                    label = "Opacity",
                    valueText = "${(edits.watermark.opacity * 100).toInt()}%",
                    value = edits.watermark.opacity,
                    valueRange = 0.15f..1f,
                    enabled = enabled,
                    onValueChange = { op -> onUpdateWatermark(edits.watermark.copy(opacity = op)) },
                    onValueChangeFinished = onSliderStart,
                    testTag = "video_watermark_opacity_slider",
                )
            }
        }
    }

    HonestNoteBanner(
        text = "Text overlays and watermarks render live over the preview and are permanently composited into the exported MP4 video. Stickers, emojis, and drawing layers are not yet implemented.",
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExportToolsSection(
    state: VideoTrimUiState,
    selectedSegment: VideoTimelineSegment,
    onSelectResolution: (VideoExportResolution) -> Unit,
    onSelectFrameRate: (VideoExportFrameRate) -> Unit,
    onToggleFastLossless: (Boolean) -> Unit,
    onOpenExportDialog: () -> Unit,
    onOpenMerge: () -> Unit,
) {
    val studioColors = LocalStudioColors.current
    val plan = state.selectedExportPlan

    Text("Export Quality & Render Summary", style = MaterialTheme.typography.titleSmall)

    Text("Resolution", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        VideoExportResolution.entries.forEach { preset ->
            FilterChip(
                selected = state.exportOptions.resolution == preset,
                onClick = { onSelectResolution(preset) },
                enabled = !state.isExporting,
                label = { Text(preset.label) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = studioColors.videoContainer,
                    selectedLabelColor = studioColors.videoAccent,
                ),
                modifier = Modifier.testTag("video_export_res_${preset.name.lowercase()}"),
            )
        }
    }

    Text("Frame Rate", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        VideoExportFrameRate.entries.forEach { preset ->
            FilterChip(
                selected = state.exportOptions.frameRate == preset,
                onClick = { onSelectFrameRate(preset) },
                enabled = !state.isExporting,
                label = { Text(preset.label) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = studioColors.videoContainer,
                    selectedLabelColor = studioColors.videoAccent,
                ),
                modifier = Modifier.testTag("video_export_fps_${preset.name.lowercase()}"),
            )
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Fast lossless copy when unedited", style = MaterialTheme.typography.bodySmall)
        Switch(
            checked = state.exportOptions.useFastLosslessWhenUnedited,
            onCheckedChange = onToggleFastLossless,
            enabled = !state.isExporting,
            modifier = Modifier.testTag("video_export_fast_lossless_switch"),
        )
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(1.dp, studioColors.videoAccent.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("video_export_plan_card"),
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = plan.engineLabel,
                style = MaterialTheme.typography.labelMedium,
                color = studioColors.videoAccent,
            )
            Text(
                text = "Output: ${plan.targetDimensions.label} · ${VideoTrimMath.formatTrimTimestamp(plan.estimatedOutputDurationMs)} · Aspect ${plan.outputAspectRatio.label}",
                style = MaterialTheme.typography.labelSmall,
            )
            val opsSummary = if (plan.includedOperations.isNotEmpty()) {
                "Included in export: ${plan.includedOperations.joinToString(", ")}."
            } else {
                "No visual or audio effects applied; exports clean trimmed MP4."
            }
            Text(
                text = opsSummary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            plan.warnings.forEach { warn ->
                Text(
                    text = warn,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (plan.unsupportedOperations.isNotEmpty()) {
        Surface(
            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f),
            shape = MaterialTheme.shapes.small,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("video_export_unsupported_notice"),
        ) {
            Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "Unsupported Format or Operation",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                Text(
                    text = plan.unsupportedOperations.joinToString(" "),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Button(
            onClick = onOpenExportDialog,
            enabled = state.hasVideo && !state.isExporting && plan.isExportable,
            modifier = Modifier
                .weight(1f)
                .testTag("video_export_panel_clip_button"),
        ) {
            Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(4.dp))
            Text("Export Clip")
        }
        OutlinedButton(
            onClick = onOpenMerge,
            enabled = state.segments.size >= 2 && !state.isExporting,
            modifier = Modifier
                .weight(1f)
                .testTag("video_export_panel_merge_button"),
        ) {
            Icon(Icons.AutoMirrored.Rounded.MergeType, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(4.dp))
            Text("Merge Export")
        }
    }

    Text(
        text = "Mode: ${state.currentMode.title} · Device Profile: ${state.performanceProfile.label} · Original source video is never overwritten.",
        style = MaterialTheme.typography.labelSmall,
        color = studioColors.videoAccent,
    )
}

@Composable
private fun SectionHeader(
    title: String,
    canReset: Boolean,
    onReset: () -> Unit,
    resetTag: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = title, style = MaterialTheme.typography.titleSmall)
        TextButton(
            onClick = onReset,
            enabled = canReset,
            modifier = Modifier.testTag(resetTag),
        ) {
            Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.size(4.dp))
            Text("Reset")
        }
    }
}

@Composable
private fun LabeledSlider(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    enabled: Boolean,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    testTag: String,
) {
    val studioColors = LocalStudioColors.current
    Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(text = label, style = MaterialTheme.typography.labelMedium)
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelMedium,
                color = studioColors.videoAccent,
            )
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = valueRange,
            enabled = enabled,
            colors = SliderDefaults.colors(
                thumbColor = studioColors.videoAccent,
                activeTrackColor = studioColors.videoAccent,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag(testTag),
        )
    }
}

@Composable
private fun HonestNoteBanner(text: String) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                imageVector = Icons.Rounded.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(top = 1.dp)
                    .size(16.dp),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
