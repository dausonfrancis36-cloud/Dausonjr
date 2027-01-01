package com.example.ui.video

import android.net.Uri
import android.os.Build
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.data.video.VideoMetadata
import com.example.domain.model.MediaAsset
import com.example.domain.video.VideoPlaybackMode
import com.example.domain.video.VideoTimelineMath
import com.example.domain.video.VideoTimelineSegment
import com.example.domain.video.VideoTrimMath
import com.example.ui.components.CapabilityWarningCard
import com.example.ui.components.ModeSelectorSheet
import com.example.ui.components.StudioBadge
import com.example.ui.components.formatDuration
import com.example.ui.components.formatFileSize
import com.example.ui.components.modeAccentColor
import com.example.ui.components.modeIcon
import com.example.ui.theme.LocalStudioColors
import kotlinx.coroutines.delay

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VideoTrimScreen(
    state: VideoTrimUiState,
    viewModel: VideoTrimViewModel,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler {
        if (state.isExporting) {
            viewModel.cancelExport()
        } else {
            onNavigateBack()
        }
    }

    var showExportDialog by remember { mutableStateOf(false) }
    var showModeSheet by remember { mutableStateOf(false) }
    var trimPanelExpanded by remember { mutableStateOf(true) }
    var pendingSafName by remember { mutableStateOf("dauson_trimmed") }
    var pendingMergeSafName by remember { mutableStateOf("dauson_merged") }
    var pendingMergeOrderedIds by remember { mutableStateOf<List<String>>(emptyList()) }

    LaunchedEffect(state.lastExportSuccess) {
        if (state.lastExportSuccess != null) {
            showExportDialog = false
        }
    }

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri ->
            if (uri != null) viewModel.importVideoToTimeline(uri) else viewModel.onSelectionCancelled()
        },
    )

    val safVideoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri ->
            if (uri != null) viewModel.importVideoToTimeline(uri) else viewModel.onSelectionCancelled()
        },
    )

    val replaceVideoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri ->
            if (uri != null) viewModel.replaceSegmentWithUri(uri) else viewModel.cancelReplaceSegment()
        },
    )

    val replaceSafPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri ->
            if (uri != null) viewModel.replaceSegmentWithUri(uri) else viewModel.cancelReplaceSegment()
        },
    )

    val exportSaveAsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("video/mp4"),
        onResult = { uri ->
            if (uri != null) {
                val safeName = "${VideoTrimMath.sanitizeExportBaseName(pendingSafName)}.mp4"
                viewModel.exportToDocumentUri(targetUri = uri, displayName = safeName)
            } else {
                viewModel.onSelectionCancelled()
            }
        },
    )

    val mergeSaveAsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("video/mp4"),
        onResult = { uri ->
            if (uri != null && pendingMergeOrderedIds.size >= 2) {
                val safeName = "${VideoTrimMath.sanitizeExportBaseName(pendingMergeSafName)}.mp4"
                viewModel.mergeToDocumentUri(
                    orderedSegmentIds = pendingMergeOrderedIds,
                    targetUri = uri,
                    displayName = safeName,
                )
            } else {
                viewModel.onSelectionCancelled()
            }
        },
    )

    val launchVideoPicker = {
        videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
    }
    val launchSafPicker = {
        safVideoPicker.launch(arrayOf("video/*"))
    }
    val launchReplaceGalleryPicker = {
        replaceVideoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
    }
    val launchReplaceSafPicker = {
        replaceSafPicker.launch(arrayOf("video/*"))
    }

    val studioColors = LocalStudioColors.current
    val modeColor = modeAccentColor(state.currentMode)

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Top Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.weight(1f),
            ) {
                IconButton(
                    onClick = onNavigateBack,
                    modifier = Modifier.testTag("video_trim_back_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = state.activeProject?.name ?: stringResource(R.string.video_trim_title),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Surface(
                            onClick = { showModeSheet = true },
                            shape = MaterialTheme.shapes.extraSmall,
                            color = modeColor.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, modeColor.copy(alpha = 0.45f)),
                            modifier = Modifier.testTag("video_mode_selector_badge"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = modeIcon(state.currentMode),
                                    contentDescription = stringResource(R.string.video_cd_mode_badge),
                                    tint = modeColor,
                                    modifier = Modifier.size(12.dp),
                                )
                                Text(
                                    text = "${state.currentMode.title.uppercase()} · ${state.performanceProfile.label.uppercase()}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = modeColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (state.hasVideo) {
                    IconButton(
                        onClick = launchVideoPicker,
                        enabled = !state.isExporting,
                        modifier = Modifier.testTag("video_trim_replace_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.VideoLibrary,
                            contentDescription = stringResource(R.string.video_trim_change_video),
                        )
                    }
                }
                Button(
                    onClick = { showExportDialog = true },
                    enabled = state.hasVideo && !state.isExporting && !state.isLoadingVideo,
                    modifier = Modifier.testTag("video_trim_export_button"),
                ) {
                    Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(4.dp))
                    Text(stringResource(R.string.video_trim_export))
                }
            }
        }

        // Error banner
        state.errorMessage?.let { err ->
            Surface(
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("video_trim_error_banner"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                    )
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = viewModel::clearFeedback) {
                        Text("Dismiss")
                    }
                }
            }
        }

        // Success / Status banner
        state.statusMessage?.let { msg ->
            Surface(
                color = studioColors.videoContainer.copy(alpha = 0.65f),
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(1.dp, studioColors.videoAccent.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("video_trim_status_banner"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = studioColors.videoAccent,
                    )
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = viewModel::clearFeedback) {
                        Text("OK")
                    }
                }
            }
        }

        // Export progress card
        if (state.isExporting) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, studioColors.videoAccent.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("video_trim_export_progress"),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = state.exportStageLabel.ifBlank { "Exporting trimmed video..." },
                            style = MaterialTheme.typography.titleSmall,
                        )
                        IconButton(
                            onClick = viewModel::cancelExport,
                            modifier = Modifier.testTag("video_trim_cancel_export_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.action_cancel),
                            )
                        }
                    }
                    LinearProgressIndicator(
                        progress = { state.exportProgress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                        color = studioColors.videoAccent,
                    )
                    Text(
                        text = "${(state.exportProgress * 100).toInt()}% complete",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // Main Workspace Body
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            val isWide = maxWidth >= 780.dp
            val activeSegment = state.activeSegment
            val selectedSegment = state.selectedSegment

            when {
                state.isLoadingVideo -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(MaterialTheme.shapes.large)
                            .background(MaterialTheme.colorScheme.surfaceContainerLowest),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CircularProgressIndicator(color = studioColors.videoAccent)
                            Text(
                                text = "Inspecting selected video...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                activeSegment == null || selectedSegment == null -> {
                    EmptyVideoSelectionCard(
                        libraryVideos = state.libraryVideos,
                        onPickVideo = launchVideoPicker,
                        onPickFromFiles = launchSafPicker,
                        onSelectLibraryVideo = { asset ->
                            viewModel.selectLibraryVideo(asset, appendToTimeline = false)
                        },
                    )
                }

                isWide -> {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1.25f)
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            VideoPreviewPlayerCard(
                                activeSegment = activeSegment,
                                timelinePositionMs = state.timelinePositionMs,
                                totalTimelineDurationMs = state.totalTimelineDurationMs,
                                playbackMode = state.playbackMode,
                                isPlaying = state.isPlaying,
                                pollIntervalMs = state.performanceProfile.playbackPollIntervalMs,
                                seekRequest = state.pendingSeekRequest,
                                onSeekConsumed = viewModel::consumeSeekRequest,
                                onPlayerProgress = viewModel::onPlayerProgress,
                                onPlayingChanged = viewModel::setPlaying,
                                onPlaybackError = viewModel::onPlaybackError,
                                onJumpToStart = viewModel::jumpToSelectedClipStart,
                                onJumpToEnd = viewModel::jumpToSelectedClipEnd,
                                modifier = Modifier.fillMaxWidth(),
                            )

                            VideoTimelineSection(
                                segments = state.segments,
                                selectedSegmentId = state.selectedSegmentId,
                                timelinePositionMs = state.timelinePositionMs,
                                totalDurationMs = state.totalTimelineDurationMs,
                                isExporting = state.isExporting,
                                trimPanelHighlighted = trimPanelExpanded,
                                performanceProfile = state.performanceProfile,
                                thumbnailStripLoader = viewModel.thumbnailStripLoader,
                                onSelectSegment = viewModel::selectSegment,
                                onSeekTimeline = { pos ->
                                    viewModel.setPlaying(false)
                                    viewModel.seekTimeline(pos)
                                },
                                onImportClip = launchVideoPicker,
                                onFocusTrim = { trimPanelExpanded = true },
                                onSplitAtPlayhead = viewModel::splitAtPlayhead,
                                onRequestDeleteSelected = viewModel::requestDeleteSelectedSegment,
                                onOpenMerge = viewModel::openMergeDialog,
                                onDuplicateSelected = viewModel::duplicateSelectedSegment,
                                onRequestReplaceSelected = viewModel::requestReplaceSelectedSegment,
                                onCloneSelected = { viewModel.cloneSelectedSegment() },
                            )
                        }

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            VideoTrimControlsCard(
                                state = state,
                                selectedSegment = selectedSegment,
                                clipIndex = state.selectedSegmentIndex,
                                onTrimRangeChange = { start, end ->
                                    viewModel.updateTrimRange(start, end)
                                },
                                onNudgeStart = viewModel::nudgeTrimStart,
                                onNudgeEnd = viewModel::nudgeTrimEnd,
                                onSetStartToCurrent = viewModel::setTrimStartToCurrent,
                                onSetEndToCurrent = viewModel::setTrimEndToCurrent,
                                onPreviewClip = viewModel::previewSelectedSegment,
                                onResetTrim = viewModel::resetTrimRange,
                                onPickFromFiles = launchSafPicker,
                                onMoveLeft = viewModel::moveSelectedSegmentLeft,
                                onMoveRight = viewModel::moveSelectedSegmentRight,
                                modifier = Modifier.fillMaxWidth(),
                            )

                            state.modeWarnings.forEach { warning ->
                                CapabilityWarningCard(warning = warning)
                            }
                        }
                    }
                }

                else -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        VideoPreviewPlayerCard(
                            activeSegment = activeSegment,
                            timelinePositionMs = state.timelinePositionMs,
                            totalTimelineDurationMs = state.totalTimelineDurationMs,
                            playbackMode = state.playbackMode,
                            isPlaying = state.isPlaying,
                            pollIntervalMs = state.performanceProfile.playbackPollIntervalMs,
                            seekRequest = state.pendingSeekRequest,
                            onSeekConsumed = viewModel::consumeSeekRequest,
                            onPlayerProgress = viewModel::onPlayerProgress,
                            onPlayingChanged = viewModel::setPlaying,
                            onPlaybackError = viewModel::onPlaybackError,
                            onJumpToStart = viewModel::jumpToSelectedClipStart,
                            onJumpToEnd = viewModel::jumpToSelectedClipEnd,
                            modifier = Modifier.fillMaxWidth(),
                        )

                        VideoTimelineSection(
                            segments = state.segments,
                            selectedSegmentId = state.selectedSegmentId,
                            timelinePositionMs = state.timelinePositionMs,
                            totalDurationMs = state.totalTimelineDurationMs,
                            isExporting = state.isExporting,
                            trimPanelHighlighted = trimPanelExpanded,
                            performanceProfile = state.performanceProfile,
                            thumbnailStripLoader = viewModel.thumbnailStripLoader,
                            onSelectSegment = viewModel::selectSegment,
                            onSeekTimeline = { pos ->
                                viewModel.setPlaying(false)
                                viewModel.seekTimeline(pos)
                            },
                            onImportClip = launchVideoPicker,
                            onFocusTrim = { trimPanelExpanded = true },
                            onSplitAtPlayhead = viewModel::splitAtPlayhead,
                            onRequestDeleteSelected = viewModel::requestDeleteSelectedSegment,
                            onOpenMerge = viewModel::openMergeDialog,
                            onDuplicateSelected = viewModel::duplicateSelectedSegment,
                            onRequestReplaceSelected = viewModel::requestReplaceSelectedSegment,
                            onCloneSelected = { viewModel.cloneSelectedSegment() },
                        )

                        if (trimPanelExpanded) {
                            VideoTrimControlsCard(
                                state = state,
                                selectedSegment = selectedSegment,
                                clipIndex = state.selectedSegmentIndex,
                                onTrimRangeChange = { start, end ->
                                    viewModel.updateTrimRange(start, end)
                                },
                                onNudgeStart = viewModel::nudgeTrimStart,
                                onNudgeEnd = viewModel::nudgeTrimEnd,
                                onSetStartToCurrent = viewModel::setTrimStartToCurrent,
                                onSetEndToCurrent = viewModel::setTrimEndToCurrent,
                                onPreviewClip = viewModel::previewSelectedSegment,
                                onResetTrim = viewModel::resetTrimRange,
                                onPickFromFiles = launchSafPicker,
                                onMoveLeft = viewModel::moveSelectedSegmentLeft,
                                onMoveRight = viewModel::moveSelectedSegmentRight,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        state.modeWarnings.forEach { warning ->
                            CapabilityWarningCard(warning = warning)
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                    }
                }
            }
        }
    }

    // Delete Segment Confirmation Dialog
    state.pendingDeleteSegment?.let { segmentToDelete ->
        val idx = state.segments.indexOfFirst { it.id == segmentToDelete.id }
        VideoDeleteSegmentDialog(
            segment = segmentToDelete,
            clipIndex = idx,
            onDismiss = viewModel::cancelDeleteSegment,
            onConfirmDelete = viewModel::confirmDeleteSegment,
        )
    }

    // Replace Clip Dialog
    state.pendingReplaceSegmentId?.let { replaceId ->
        val idx = state.segments.indexOfFirst { it.id == replaceId }
        val targetSeg = state.segments.getOrNull(idx)
        if (targetSeg != null) {
            VideoReplaceClipDialog(
                targetSegment = targetSeg,
                clipIndex = idx,
                libraryVideos = state.libraryVideos,
                onDismiss = viewModel::cancelReplaceSegment,
                onPickFromGallery = launchReplaceGalleryPicker,
                onPickFromFiles = launchReplaceSafPicker,
                onSelectLibraryAsset = viewModel::replaceSegmentWithLibraryAsset,
            )
        }
    }

    // Merge Clips Dialog
    if (state.showMergeDialog && state.segments.size >= 2) {
        VideoMergeClipsDialog(
            segments = state.segments,
            isExporting = state.isExporting,
            onDismiss = viewModel::dismissMergeDialog,
            onPreviewMerged = viewModel::previewMergedSequence,
            onExportMergedToGallery = { orderedIds, baseName ->
                viewModel.mergeToGallery(orderedIds, baseName)
            },
            onExportMergedSaveAs = { orderedIds, baseName ->
                val cleanBase = VideoTrimMath.sanitizeExportBaseName(baseName)
                pendingMergeOrderedIds = orderedIds
                pendingMergeSafName = cleanBase
                viewModel.dismissMergeDialog()
                mergeSaveAsLauncher.launch("$cleanBase.mp4")
            },
        )
    }

    // Mode Selector Sheet (Standard / Professional / Advanced)
    if (showModeSheet) {
        ModeSelectorSheet(
            currentMode = state.currentMode,
            capabilities = state.capabilities,
            onSelectMode = viewModel::selectEditingMode,
            onDismiss = { showModeSheet = false },
            onOpenModeScreen = { showModeSheet = false },
        )
    }

    // Existing Single-Clip Export Dialog (Preserved)
    if (showExportDialog && state.metadata != null) {
        VideoTrimExportDialog(
            metadata = state.metadata!!,
            trimStartMs = state.trimStartMs,
            trimEndMs = state.trimEndMs,
            isExporting = state.isExporting,
            onDismiss = { showExportDialog = false },
            onExportToGallery = { baseName ->
                showExportDialog = false
                viewModel.exportToGallery(baseName)
            },
            onSaveAs = { baseName ->
                val cleanBase = VideoTrimMath.sanitizeExportBaseName(baseName)
                pendingSafName = cleanBase
                showExportDialog = false
                exportSaveAsLauncher.launch("$cleanBase.mp4")
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EmptyVideoSelectionCard(
    libraryVideos: List<MediaAsset>,
    onPickVideo: () -> Unit,
    onPickFromFiles: () -> Unit,
    onSelectLibraryVideo: (MediaAsset) -> Unit,
) {
    val studioColors = LocalStudioColors.current
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxSize()
            .testTag("video_trim_empty_state"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.ContentCut,
                contentDescription = null,
                tint = studioColors.videoAccent,
                modifier = Modifier.size(48.dp),
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "Import a Video to Start Editing",
                style = MaterialTheme.typography.headlineSmall,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Select a local video from device storage to preview, trim, split into independent segments, or delete clips safely without altering your original file.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(18.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = onPickVideo,
                    modifier = Modifier.testTag("video_trim_pick_gallery_button"),
                ) {
                    Icon(Icons.Rounded.VideoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text(stringResource(R.string.video_trim_pick_video))
                }
                OutlinedButton(
                    onClick = onPickFromFiles,
                    modifier = Modifier.testTag("video_trim_pick_files_button"),
                ) {
                    Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("Browse Files")
                }
            }

            if (libraryVideos.isNotEmpty()) {
                Spacer(modifier = Modifier.height(24.dp))
                Text(
                    text = "Or import from Shared Media Library",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(10.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp),
                ) {
                    items(libraryVideos, key = { it.id }) { asset ->
                        Surface(
                            onClick = { onSelectLibraryVideo(asset) },
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Movie,
                                    contentDescription = null,
                                    tint = studioColors.videoAccent,
                                )
                                Column {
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
    }
}

@Composable
private fun VideoPreviewPlayerCard(
    activeSegment: VideoTimelineSegment,
    timelinePositionMs: Long,
    totalTimelineDurationMs: Long,
    playbackMode: VideoPlaybackMode,
    isPlaying: Boolean,
    pollIntervalMs: Long,
    seekRequest: VideoSeekRequest?,
    onSeekConsumed: (Long) -> Unit,
    onPlayerProgress: (segmentId: String, sourcePositionMs: Long) -> Unit,
    onPlayingChanged: (Boolean) -> Unit,
    onPlaybackError: (String) -> Unit,
    onJumpToStart: () -> Unit,
    onJumpToEnd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val studioColors = LocalStudioColors.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var videoViewRef by remember { mutableStateOf<VideoView?>(null) }
    var isPrepared by remember(activeSegment.sourceUri) { mutableStateOf(false) }
    var videoAspect by remember(activeSegment.sourceUri) {
        val ratio = if (activeSegment.width > 0 && activeSegment.height > 0) {
            (activeSegment.width.toFloat() / activeSegment.height.toFloat()).coerceIn(0.56f, 2.2f)
        } else {
            16f / 9f
        }
        mutableFloatStateOf(ratio)
    }

    // Pause playback cleanly if the app moves to background
    DisposableEffect(lifecycleOwner, videoViewRef) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                videoViewRef?.let { vv ->
                    runCatching {
                        if (vv.isPlaying) vv.pause()
                    }
                }
                onPlayingChanged(false)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Release VideoView cleanly when leaving the screen
    DisposableEffect(Unit) {
        onDispose {
            runCatching { videoViewRef?.stopPlayback() }
            videoViewRef = null
        }
    }

    // Apply explicit seek requests from timeline scrubber, trim sliders, split, delete, or jump controls
    LaunchedEffect(seekRequest?.id, isPrepared, activeSegment.sourceUri) {
        val req = seekRequest ?: return@LaunchedEffect
        val vv = videoViewRef ?: return@LaunchedEffect
        if (isPrepared && vv.tag == req.sourceUri) {
            runCatching { vv.seekTo(req.sourcePositionMs.toInt()) }
            onSeekConsumed(req.id)
        }
    }

    // Drive play/pause and synchronize multi-segment playback seamlessly
    LaunchedEffect(
        isPlaying,
        isPrepared,
        activeSegment.id,
        activeSegment.sourceUri,
        activeSegment.trimStartMs,
        activeSegment.trimEndMs,
        playbackMode,
        pollIntervalMs,
    ) {
        val vv = videoViewRef ?: return@LaunchedEffect
        if (!isPrepared || vv.tag != activeSegment.sourceUri) return@LaunchedEffect

        if (isPlaying) {
            val pos = runCatching { vv.currentPosition.toLong() }.getOrDefault(activeSegment.trimStartMs)
            if (pos < activeSegment.trimStartMs || pos >= activeSegment.trimEndMs - 60L) {
                runCatching { vv.seekTo(activeSegment.trimStartMs.toInt()) }
            }
            runCatching { vv.start() }

            while (true) {
                delay(pollIntervalMs.coerceIn(50L, 250L))
                val now = runCatching { vv.currentPosition.toLong() }.getOrDefault(activeSegment.trimStartMs)
                onPlayerProgress(activeSegment.id, now)
            }
        } else {
            runCatching {
                if (vv.isPlaying) {
                    vv.pause()
                }
            }
        }
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Video Surface
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 180.dp, max = 300.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .background(Color.Black),
                contentAlignment = Alignment.Center,
            ) {
                AndroidView(
                    factory = { ctx ->
                        VideoView(ctx).apply {
                            videoViewRef = this
                            setOnPreparedListener { mp ->
                                isPrepared = true
                                val w = mp.videoWidth
                                val h = mp.videoHeight
                                if (w > 0 && h > 0) {
                                    videoAspect = (w.toFloat() / h.toFloat()).coerceIn(0.56f, 2.2f)
                                }
                                val targetSeek = seekRequest?.takeIf { it.sourceUri == tag }?.sourcePositionMs
                                    ?: activeSegment.trimStartMs
                                runCatching { seekTo(targetSeek.toInt()) }
                            }
                            setOnCompletionListener {
                                onPlayerProgress(activeSegment.id, activeSegment.trimEndMs)
                            }
                            setOnErrorListener { _, what, extra ->
                                isPrepared = false
                                onPlayingChanged(false)
                                onPlaybackError("Android MediaPlayer error ($what/$extra). Format may not be playable on this device.")
                                true
                            }
                        }
                    },
                    update = { vv ->
                        videoViewRef = vv
                        if (vv.tag != activeSegment.sourceUri) {
                            vv.tag = activeSegment.sourceUri
                            isPrepared = false
                            runCatching { vv.setVideoURI(Uri.parse(activeSegment.sourceUri)) }
                                .onFailure { onPlaybackError(it.localizedMessage ?: "Unable to open video URI.") }
                        }
                    },
                    modifier = Modifier
                        .aspectRatio(videoAspect)
                        .testTag("video_trim_preview_player"),
                )

                if (!isPrepared) {
                    CircularProgressIndicator(
                        color = studioColors.videoAccent,
                        modifier = Modifier.size(32.dp),
                    )
                }

                if (playbackMode == VideoPlaybackMode.SELECTED_CLIP && isPlaying) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.7f),
                        shape = MaterialTheme.shapes.extraSmall,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp),
                    ) {
                        Text(
                            text = "TRIM PREVIEW",
                            style = MaterialTheme.typography.labelSmall,
                            color = studioColors.videoAccent,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
            }

            // Playback Transport Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = VideoTrimMath.formatTrimTimestamp(timelinePositionMs),
                    style = MaterialTheme.typography.labelLarge,
                    color = studioColors.videoAccent,
                    modifier = Modifier.testTag("video_playback_position_text"),
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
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
                        )
                    }
                    Surface(
                        onClick = { if (isPrepared) onPlayingChanged(!isPlaying) },
                        shape = MaterialTheme.shapes.extraLarge,
                        color = if (isPrepared) studioColors.videoAccent else MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("video_trim_play_pause_button"),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (isPlaying) "Pause preview" else "Play timeline preview",
                                tint = if (isPrepared) Color(0xFF0A0D14) else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(28.dp),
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
                        )
                    }
                }

                Text(
                    text = VideoTrimMath.formatTrimTimestamp(totalTimelineDurationMs),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("video_total_duration_text"),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VideoTrimControlsCard(
    state: VideoTrimUiState,
    selectedSegment: VideoTimelineSegment,
    clipIndex: Int,
    onTrimRangeChange: (Long, Long) -> Unit,
    onNudgeStart: (Long) -> Unit,
    onNudgeEnd: (Long) -> Unit,
    onSetStartToCurrent: () -> Unit,
    onSetEndToCurrent: () -> Unit,
    onPreviewClip: () -> Unit,
    onResetTrim: () -> Unit,
    onPickFromFiles: () -> Unit,
    onMoveLeft: () -> Unit = {},
    onMoveRight: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val studioColors = LocalStudioColors.current
    val totalSourceMs = selectedSegment.sourceDurationMs.coerceAtLeast(1L).toFloat()
    val clipTitle = buildString {
        append(if (clipIndex >= 0) VideoTimelineMath.segmentLabel(clipIndex) else "Selected Clip")
        selectedSegment.instanceLabel?.let { append(" · $it") }
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.testTag("video_trim_controls_card"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Trim $clipTitle",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = selectedSegment.displayName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                StudioBadge(
                    text = "CLIP ${VideoTrimMath.formatTrimTimestamp(selectedSegment.durationMs)}",
                    accentColor = studioColors.videoAccent,
                    containerColor = studioColors.videoContainer,
                )
            }

            // Range Slider for Start & End Trim on selected segment
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                RangeSlider(
                    value = selectedSegment.trimStartMs.toFloat().coerceIn(0f, totalSourceMs)..selectedSegment.trimEndMs.toFloat().coerceIn(0f, totalSourceMs),
                    onValueChange = { range ->
                        onTrimRangeChange(range.start.toLong(), range.endInclusive.toLong())
                    },
                    valueRange = 0f..totalSourceMs,
                    enabled = !state.isExporting,
                    colors = SliderDefaults.colors(
                        thumbColor = studioColors.videoAccent,
                        activeTrackColor = studioColors.videoAccent,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("video_trim_range_slider"),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Start: ${VideoTrimMath.formatTrimTimestamp(selectedSegment.trimStartMs)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.testTag("video_trim_start_label"),
                    )
                    Text(
                        text = "End: ${VideoTrimMath.formatTrimTimestamp(selectedSegment.trimEndMs)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.testTag("video_trim_end_label"),
                    )
                }
            }

            // Fine Start / End Adjustment Controls
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { onNudgeStart(-1000L) },
                    enabled = !state.isExporting && selectedSegment.trimStartMs > 0L,
                    modifier = Modifier.testTag("video_trim_start_minus"),
                ) {
                    Text("Start -1s")
                }
                OutlinedButton(
                    onClick = { onNudgeStart(1000L) },
                    enabled = !state.isExporting,
                    modifier = Modifier.testTag("video_trim_start_plus"),
                ) {
                    Text("Start +1s")
                }
                OutlinedButton(
                    onClick = { onNudgeEnd(-1000L) },
                    enabled = !state.isExporting,
                    modifier = Modifier.testTag("video_trim_end_minus"),
                ) {
                    Text("End -1s")
                }
                OutlinedButton(
                    onClick = { onNudgeEnd(1000L) },
                    enabled = !state.isExporting && selectedSegment.trimEndMs < selectedSegment.sourceDurationMs,
                    modifier = Modifier.testTag("video_trim_end_plus"),
                ) {
                    Text("End +1s")
                }
            }

            // Playhead Snap, Trim Preview & Reset Row
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(
                    onClick = onSetStartToCurrent,
                    enabled = !state.isExporting,
                    modifier = Modifier.testTag("video_trim_set_start_playhead"),
                ) {
                    Text("Set Start Here")
                }
                FilledTonalButton(
                    onClick = onSetEndToCurrent,
                    enabled = !state.isExporting,
                    modifier = Modifier.testTag("video_trim_set_end_playhead"),
                ) {
                    Text("Set End Here")
                }
                Button(
                    onClick = onPreviewClip,
                    enabled = !state.isExporting,
                    modifier = Modifier.testTag("video_trim_preview_clip_button"),
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(4.dp))
                    Text(stringResource(R.string.video_action_preview_clip))
                }
                TextButton(
                    onClick = onResetTrim,
                    enabled = !state.isExporting && selectedSegment.isTrimmed,
                    modifier = Modifier.testTag("video_trim_reset_button"),
                ) {
                    Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(4.dp))
                    Text("Reset")
                }
                TextButton(
                    onClick = onPickFromFiles,
                    enabled = !state.isExporting,
                    modifier = Modifier.testTag("video_import_files_button"),
                ) {
                    Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(4.dp))
                    Text("Browse Files")
                }
            }

            if (state.segments.size > 1) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = onMoveLeft,
                        enabled = !state.isExporting && clipIndex > 0,
                        modifier = Modifier.testTag("video_clip_move_left"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.size(4.dp))
                        Text(stringResource(R.string.video_action_move_left))
                    }
                    OutlinedButton(
                        onClick = onMoveRight,
                        enabled = !state.isExporting && clipIndex in 0 until state.segments.lastIndex,
                        modifier = Modifier.testTag("video_clip_move_right"),
                    ) {
                        Text(stringResource(R.string.video_action_move_right))
                        Spacer(Modifier.size(4.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }

            // Source Clip Metadata & Non-Destructive Notice
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val infoLine = listOfNotNull(
                        selectedSegment.resolutionLabel,
                        selectedSegment.videoMimeType.removePrefix("video/").uppercase().takeIf { it.isNotBlank() },
                        if (selectedSegment.hasAudioTrack) "Audio included" else "Video only",
                        selectedSegment.fileSizeBytes.takeIf { it > 0L }?.let { formatFileSize(it) },
                        "Source ${VideoTrimMath.formatTrimTimestamp(selectedSegment.sourceDurationMs)}",
                    ).joinToString(" · ")
                    Text(
                        text = infoLine,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Non-destructive editing preserves your original source video. Splitting creates independent timeline segments without duplicating video files.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun VideoTrimExportDialog(
    metadata: VideoMetadata,
    trimStartMs: Long,
    trimEndMs: Long,
    isExporting: Boolean,
    onDismiss: () -> Unit,
    onExportToGallery: (String) -> Unit,
    onSaveAs: (String) -> Unit,
) {
    val defaultName = remember(metadata.displayName) {
        "${VideoTrimMath.sanitizeExportBaseName(metadata.displayName)}_trimmed"
    }
    var fileName by remember(defaultName) { mutableStateOf(defaultName) }
    val supportsGallerySave = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    AlertDialog(
        onDismissRequest = { if (!isExporting) onDismiss() },
        title = { Text("Export Trimmed Clip") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Range: ${VideoTrimMath.formatTrimTimestamp(trimStartMs)} → ${VideoTrimMath.formatTrimTimestamp(trimEndMs)} (${VideoTrimMath.formatTrimTimestamp(trimEndMs - trimStartMs)})",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = fileName,
                    onValueChange = { fileName = it },
                    label = { Text("Output file name (.mp4)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("video_trim_export_filename_input"),
                )
                if (supportsGallerySave) {
                    Button(
                        onClick = { onExportToGallery(fileName) },
                        enabled = !isExporting && fileName.isNotBlank(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("video_trim_save_gallery_button"),
                    ) {
                        Text("Save to Movies / Dauson Studio")
                    }
                }
                OutlinedButton(
                    onClick = { onSaveAs(fileName) },
                    enabled = !isExporting && fileName.isNotBlank(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("video_trim_save_as_button"),
                ) {
                    Text("Save As (Choose Folder)")
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isExporting) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}
