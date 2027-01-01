package com.example.ui.video

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.model.MediaAsset
import com.example.domain.video.VideoClipOperationsMath
import com.example.domain.video.VideoMergeValidationResult
import com.example.domain.video.VideoTimelineMath
import com.example.domain.video.VideoTimelineSegment
import com.example.domain.video.VideoTrimMath
import com.example.ui.components.StudioBadge
import com.example.ui.components.formatDuration
import com.example.ui.theme.LocalStudioColors

@Composable
fun VideoMergeClipsDialog(
    segments: List<VideoTimelineSegment>,
    isExporting: Boolean,
    supportsReencodedMerge: Boolean = true,
    onDismiss: () -> Unit,
    onPreviewMerged: (orderedIds: List<String>) -> Unit,
    onExportMergedToGallery: (orderedIds: List<String>, baseName: String) -> Unit,
    onExportMergedSaveAs: (orderedIds: List<String>, baseName: String) -> Unit,
) {
    val studioColors = LocalStudioColors.current
    var orderedIds by remember(segments) { mutableStateOf(segments.map { it.id }) }
    var checkedIds by remember(segments) { mutableStateOf(segments.map { it.id }.toSet()) }
    var fileName by remember { mutableStateOf("dauson_merged_${segments.size}clips") }
    val supportsGallerySave = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    val orderedSegments = remember(segments, orderedIds) {
        orderedIds.mapNotNull { id -> segments.firstOrNull { it.id == id } }
    }
    val selectedOrderedSegments = remember(orderedSegments, checkedIds) {
        orderedSegments.filter { it.id in checkedIds }
    }
    val validation = remember(selectedOrderedSegments) {
        VideoClipOperationsMath.validateMergeSelection(selectedOrderedSegments)
    }

    val selectedOrderedIds = selectedOrderedSegments.map { it.id }
    val readyValidation = validation as? VideoMergeValidationResult.Ready
    val canPreview = readyValidation != null && !isExporting
    val hasVisualOrAudioEdits = remember(selectedOrderedSegments) {
        selectedOrderedSegments.any { it.edits.hasPreviewOnlyEdits }
    }
    val canExportMp4 = readyValidation != null &&
        (supportsReencodedMerge || readyValidation.losslessMp4Compatible) &&
        !isExporting &&
        fileName.isNotBlank()

    AlertDialog(
        onDismissRequest = { if (!isExporting) onDismiss() },
        title = { Text(stringResource(R.string.video_merge_dialog_title)) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${selectedOrderedSegments.size} of ${orderedSegments.size} selected",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (readyValidation != null) {
                        StudioBadge(
                            text = "TOTAL ${VideoTrimMath.formatTrimTimestamp(readyValidation.totalDurationMs)}",
                            accentColor = studioColors.videoAccent,
                            containerColor = studioColors.videoContainer,
                        )
                    }
                }

                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 180.dp),
                ) {
                    itemsIndexed(orderedSegments, key = { _, seg -> seg.id }) { idx, seg ->
                        val checked = seg.id in checkedIds
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = if (checked) {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLowest
                            },
                            border = BorderStroke(
                                1.dp,
                                if (checked) studioColors.videoAccent.copy(alpha = 0.45f)
                                else MaterialTheme.colorScheme.outlineVariant,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 4.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = { isChecked ->
                                        checkedIds = if (isChecked) checkedIds + seg.id else checkedIds - seg.id
                                    },
                                    modifier = Modifier.testTag("video_merge_clip_check_$idx"),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = buildString {
                                            append(VideoTimelineMath.segmentLabel(idx))
                                            seg.instanceLabel?.let { append(" ($it)") }
                                            append(" · ${seg.displayName}")
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${VideoTrimMath.formatTrimTimestamp(seg.durationMs)} · ${seg.resolutionLabel}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        orderedIds = VideoClipOperationsMath.reorderIds(orderedIds, idx, idx - 1)
                                    },
                                    enabled = idx > 0 && !isExporting,
                                    modifier = Modifier.testTag("video_merge_move_up_$idx"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ArrowUpward,
                                        contentDescription = "Move clip earlier",
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        orderedIds = VideoClipOperationsMath.reorderIds(orderedIds, idx, idx + 1)
                                    },
                                    enabled = idx < orderedSegments.lastIndex && !isExporting,
                                    modifier = Modifier.testTag("video_merge_move_down_$idx"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ArrowDownward,
                                        contentDescription = "Move clip later",
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                when (validation) {
                    is VideoMergeValidationResult.Invalid -> {
                        Text(
                            text = validation.reason,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    is VideoMergeValidationResult.Ready -> {
                        val noteText = when {
                            supportsReencodedMerge && hasVisualOrAudioEdits ->
                                "Selected clips include live edits (crop, color, speed, audio, or overlays) and will be rendered and re-encoded into a single MP4."
                            supportsReencodedMerge && !validation.losslessMp4Compatible ->
                                "Clips have different formats or resolutions and will be normalized and re-encoded into a single MP4."
                            else -> validation.compatibilityNote
                        }
                        noteText?.let { note ->
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                                shape = MaterialTheme.shapes.small,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = note,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(8.dp),
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = fileName,
                    onValueChange = { fileName = it },
                    label = { Text("Merged file name (.mp4)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("video_merge_filename_input"),
                )

                FilledTonalButton(
                    onClick = { onPreviewMerged(selectedOrderedIds) },
                    enabled = canPreview,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("video_merge_preview_button"),
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text(stringResource(R.string.video_merge_preview_sequence))
                }

                if (supportsGallerySave) {
                    Button(
                        onClick = { onExportMergedToGallery(selectedOrderedIds, fileName) },
                        enabled = canExportMp4,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("video_merge_export_gallery_button"),
                    ) {
                        Text(stringResource(R.string.video_merge_export_gallery))
                    }
                }

                OutlinedButton(
                    onClick = { onExportMergedSaveAs(selectedOrderedIds, fileName) },
                    enabled = canExportMp4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("video_merge_save_as_button"),
                ) {
                    Text(stringResource(R.string.video_merge_export_save_as))
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isExporting,
                modifier = Modifier.testTag("video_merge_cancel_button"),
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

@Composable
fun VideoReplaceClipDialog(
    targetSegment: VideoTimelineSegment,
    clipIndex: Int,
    libraryVideos: List<MediaAsset>,
    onDismiss: () -> Unit,
    onPickFromGallery: () -> Unit,
    onPickFromFiles: () -> Unit,
    onSelectLibraryAsset: (MediaAsset) -> Unit,
) {
    val studioColors = LocalStudioColors.current
    val clipTitle = if (clipIndex >= 0) VideoTimelineMath.segmentLabel(clipIndex) else "Selected Clip"

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.video_replace_dialog_title)) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text = "Replace $clipTitle ('${targetSegment.displayName}', ${VideoTrimMath.formatTrimTimestamp(targetSegment.durationMs)}) with another video. Its timeline position and editing context will be preserved where possible. Your original file will not be modified.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Button(
                    onClick = onPickFromGallery,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("video_replace_pick_gallery_button"),
                ) {
                    Icon(Icons.Rounded.VideoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("Select Replacement Video")
                }

                OutlinedButton(
                    onClick = onPickFromFiles,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("video_replace_pick_files_button"),
                ) {
                    Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("Browse Files")
                }

                if (libraryVideos.isNotEmpty()) {
                    Text(
                        text = "Or pick from Shared Media Library",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 160.dp),
                    ) {
                        itemsIndexed(libraryVideos, key = { _, asset -> asset.id }) { idx, asset ->
                            Surface(
                                onClick = { onSelectLibraryAsset(asset) },
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("video_replace_library_item_$idx"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Movie,
                                        contentDescription = null,
                                        tint = studioColors.videoAccent,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = asset.displayName,
                                            style = MaterialTheme.typography.labelLarge,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = listOfNotNull(
                                                asset.resolutionLabel.takeIf { it.isNotBlank() },
                                                asset.durationMs.takeIf { it > 0L }?.let { formatDuration(it) },
                                            ).joinToString(" · ").ifBlank { "Video" },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("video_replace_cancel_button"),
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}
