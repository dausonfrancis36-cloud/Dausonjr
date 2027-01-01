package com.example.ui.video

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MergeType
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FileCopy
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.video.VideoThumbnailStripLoader
import com.example.domain.video.TimelineSegmentPlacement
import com.example.domain.video.VideoPerformanceProfile
import com.example.domain.video.VideoTimelineMath
import com.example.domain.video.VideoTimelineSegment
import com.example.domain.video.VideoTrimMath
import com.example.ui.components.StudioBadge
import com.example.ui.theme.LocalStudioColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VideoTimelineSection(
    segments: List<VideoTimelineSegment>,
    selectedSegmentId: String?,
    timelinePositionMs: Long,
    totalDurationMs: Long,
    isExporting: Boolean,
    trimPanelHighlighted: Boolean,
    performanceProfile: VideoPerformanceProfile,
    thumbnailStripLoader: VideoThumbnailStripLoader?,
    onSelectSegment: (String) -> Unit,
    onSeekTimeline: (Long) -> Unit,
    onImportClip: () -> Unit,
    onFocusTrim: () -> Unit,
    onSplitAtPlayhead: () -> Unit,
    onRequestDeleteSelected: () -> Unit,
    onOpenMerge: () -> Unit = {},
    onDuplicateSelected: () -> Unit = {},
    onRequestReplaceSelected: () -> Unit = {},
    onCloneSelected: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val studioColors = LocalStudioColors.current
    val placements = remember(segments) { VideoTimelineMath.computePlacements(segments) }
    val safeTotalMs = totalDurationMs.coerceAtLeast(1L)
    val playheadFraction = (timelinePositionMs.toFloat() / safeTotalMs.toFloat()).coerceIn(0f, 1f)

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
            .fillMaxWidth()
            .testTag("video_timeline_section"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Timeline Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Timeline",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "${segments.size} clip${if (segments.size == 1) "" else "s"} · Playhead ${VideoTrimMath.formatTrimTimestamp(timelinePositionMs)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                StudioBadge(
                    text = "TOTAL ${VideoTrimMath.formatTrimTimestamp(totalDurationMs)}",
                    accentColor = studioColors.videoAccent,
                    containerColor = studioColors.videoContainer,
                )
            }

            // Time Ruler
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                val ticks = 4
                for (i in 0..ticks) {
                    val tickMs = (safeTotalMs * i) / ticks
                    Text(
                        text = VideoTrimMath.formatTrimTimestamp(tickMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Proportional Clip Track + Vertical Playhead Overlay
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(72.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                    .padding(4.dp)
                    .testTag("video_timeline_track"),
            ) {
                val trackWidth = maxWidth
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    placements.forEach { placement ->
                        val weight = (placement.durationMs.toFloat() / safeTotalMs.toFloat())
                            .coerceAtLeast(0.08f)
                        val isSelected = placement.segment.id == selectedSegmentId
                        TimelineSegmentBlock(
                            placement = placement,
                            isSelected = isSelected,
                            performanceProfile = performanceProfile,
                            thumbnailStripLoader = thumbnailStripLoader,
                            onClick = { onSelectSegment(placement.segment.id) },
                            modifier = Modifier
                                .weight(weight)
                                .fillMaxHeight()
                                .testTag("video_timeline_segment_${placement.index}"),
                        )
                    }
                }

                // Vertical Playhead Indicator
                val playheadX = (trackWidth - 2.dp) * playheadFraction
                Box(
                    modifier = Modifier
                        .offset(x = playheadX)
                        .fillMaxHeight()
                        .width(2.5.dp)
                        .background(studioColors.videoAccent),
                )
                Box(
                    modifier = Modifier
                        .offset(x = (playheadX - 4.dp).coerceAtLeast(0.dp), y = (-2).dp)
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(studioColors.videoAccent),
                )
            }

            // Timeline Playhead Scrubber
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Slider(
                    value = timelinePositionMs.toFloat().coerceIn(0f, safeTotalMs.toFloat()),
                    onValueChange = { onSeekTimeline(it.toLong()) },
                    valueRange = 0f..safeTotalMs.toFloat(),
                    enabled = segments.isNotEmpty() && !isExporting,
                    colors = SliderDefaults.colors(
                        thumbColor = studioColors.videoAccent,
                        activeTrackColor = studioColors.videoAccent,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("video_timeline_scrubber"),
                )
            }

            // Four Core Video Editing Actions (Available in Standard, Professional, and Advanced modes)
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
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.size(6.dp))
                    Text(stringResource(R.string.video_action_import))
                }

                FilledTonalButton(
                    onClick = onFocusTrim,
                    enabled = selectedSegmentId != null && !isExporting,
                    colors = if (trimPanelHighlighted) {
                        ButtonDefaults.filledTonalButtonColors(
                            containerColor = studioColors.videoContainer,
                            contentColor = studioColors.videoAccent,
                        )
                    } else {
                        ButtonDefaults.filledTonalButtonColors()
                    },
                    modifier = Modifier.testTag("video_action_trim"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.size(6.dp))
                    Text(stringResource(R.string.video_action_trim))
                }

                FilledTonalButton(
                    onClick = onSplitAtPlayhead,
                    enabled = segments.isNotEmpty() && !isExporting,
                    modifier = Modifier.testTag("video_action_split"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCut,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.size(6.dp))
                    Text(stringResource(R.string.video_action_split))
                }

                OutlinedButton(
                    onClick = onRequestDeleteSelected,
                    enabled = selectedSegmentId != null && !isExporting,
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                    border = BorderStroke(
                        1.dp,
                        if (selectedSegmentId != null && !isExporting) {
                            MaterialTheme.colorScheme.error.copy(alpha = 0.55f)
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        },
                    ),
                    modifier = Modifier.testTag("video_action_delete"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.size(6.dp))
                    Text(stringResource(R.string.video_action_delete))
                }

                // Additional Core Video Editing Actions (Available in Standard, Professional, and Advanced modes)
                FilledTonalButton(
                    onClick = onOpenMerge,
                    enabled = segments.size >= 2 && !isExporting,
                    modifier = Modifier.testTag("video_action_merge"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.MergeType,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.size(6.dp))
                    Text(stringResource(R.string.video_action_merge))
                }

                FilledTonalButton(
                    onClick = onDuplicateSelected,
                    enabled = selectedSegmentId != null && !isExporting,
                    modifier = Modifier.testTag("video_action_duplicate"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.size(6.dp))
                    Text(stringResource(R.string.video_action_duplicate))
                }

                FilledTonalButton(
                    onClick = onRequestReplaceSelected,
                    enabled = selectedSegmentId != null && !isExporting,
                    modifier = Modifier.testTag("video_action_replace"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SwapHoriz,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.size(6.dp))
                    Text(stringResource(R.string.video_action_replace))
                }

                FilledTonalButton(
                    onClick = onCloneSelected,
                    enabled = selectedSegmentId != null && !isExporting,
                    modifier = Modifier.testTag("video_action_clone"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FileCopy,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.size(6.dp))
                    Text(stringResource(R.string.video_action_clone))
                }
            }
        }
    }
}

@Composable
private fun TimelineSegmentBlock(
    placement: TimelineSegmentPlacement,
    isSelected: Boolean,
    performanceProfile: VideoPerformanceProfile,
    thumbnailStripLoader: VideoThumbnailStripLoader?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val studioColors = LocalStudioColors.current
    val segment = placement.segment
    val clipLabel = VideoTimelineMath.segmentLabel(placement.index)
    val durationLabel = VideoTrimMath.formatTrimTimestamp(segment.durationMs)
    var thumbnails by remember(segment.sourceUri, segment.trimStartMs, segment.trimEndMs, performanceProfile.tier) {
        mutableStateOf<List<Bitmap>>(emptyList())
    }

    LaunchedEffect(
        segment.sourceUri,
        segment.trimStartMs,
        segment.trimEndMs,
        performanceProfile.maxThumbnailsPerClip,
        thumbnailStripLoader,
    ) {
        if (thumbnailStripLoader != null) {
            thumbnails = thumbnailStripLoader.loadThumbnailsForSegment(segment, performanceProfile)
        }
    }

    val borderColor = if (isSelected) studioColors.videoAccent else MaterialTheme.colorScheme.outlineVariant
    val borderWidth = if (isSelected) 2.dp else 1.dp

    Surface(
        shape = MaterialTheme.shapes.small,
        color = if (isSelected) studioColors.videoContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(borderWidth, borderColor),
        modifier = modifier
            .clip(MaterialTheme.shapes.small)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = "$clipLabel, ${segment.displayName}, duration $durationLabel" +
                    if (isSelected) ", selected" else ""
            },
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // Optional bounded thumbnail strip scaled for the device tier
            if (thumbnails.isNotEmpty()) {
                Row(modifier = Modifier.fillMaxSize()) {
                    thumbnails.forEach { bmp ->
                        if (!bmp.isRecycled) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                            )
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Black.copy(alpha = 0.62f),
                                    Color.Black.copy(alpha = 0.25f),
                                    Color.Black.copy(alpha = 0.72f),
                                ),
                            ),
                        ),
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = segment.instanceLabel?.let { "$clipLabel·$it" } ?: clipLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (thumbnails.isNotEmpty()) Color.White else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (segment.isTrimmed) {
                        Text(
                            text = "TRIM",
                            style = MaterialTheme.typography.labelSmall,
                            color = studioColors.videoAccent,
                            maxLines = 1,
                        )
                    }
                }

                Text(
                    text = durationLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (thumbnails.isNotEmpty()) Color.White.copy(alpha = 0.92f) else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun VideoDeleteSegmentDialog(
    segment: VideoTimelineSegment,
    clipIndex: Int,
    onDismiss: () -> Unit,
    onConfirmDelete: () -> Unit,
) {
    val label = if (clipIndex >= 0) {
        "${VideoTimelineMath.segmentLabel(clipIndex)} (${segment.displayName})"
    } else {
        segment.displayName
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.video_delete_confirm_title)) },
        text = {
            Text(
                text = stringResource(
                    R.string.video_delete_confirm_body,
                    label,
                    VideoTrimMath.formatTrimTimestamp(segment.durationMs),
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirmDelete,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
                modifier = Modifier.testTag("video_delete_confirm_button"),
            ) {
                Text(stringResource(R.string.video_action_delete))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("video_delete_cancel_button"),
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}
