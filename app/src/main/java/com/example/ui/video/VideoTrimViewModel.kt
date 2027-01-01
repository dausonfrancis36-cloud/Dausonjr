package com.example.ui.video

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.capabilities.AndroidDeviceCapabilityDetector
import com.example.data.local.preferences.StudioPreferencesRepository
import com.example.data.local.preferences.StudioSettings
import com.example.data.repository.MediaLibraryRepository
import com.example.data.repository.ProjectRepository
import com.example.data.video.VideoLoadResult
import com.example.data.video.VideoMergeEngine
import com.example.data.video.VideoMergeExportResult
import com.example.data.video.VideoMetadata
import com.example.data.video.VideoRenderExportEngine
import com.example.data.video.VideoRenderExportResult
import com.example.data.video.VideoThumbnailStripLoader
import com.example.data.video.VideoTrimEngine
import com.example.data.video.VideoTrimExportResult
import com.example.domain.capabilities.FeatureGate
import com.example.domain.model.CapabilityWarning
import com.example.domain.model.DeviceCapabilities
import com.example.domain.model.EditingMode
import com.example.domain.model.MediaAsset
import com.example.domain.model.MediaType
import com.example.domain.model.StudioProject
import com.example.domain.video.ReplacementVideoInfo
import com.example.domain.video.TimelinePositionMapping
import com.example.domain.video.TimelineSegmentPlacement
import com.example.domain.video.VideoAspectRatioPreset
import com.example.domain.video.VideoClipEdits
import com.example.domain.video.VideoClipOperationsMath
import com.example.domain.video.VideoEditMath
import com.example.domain.video.VideoExportFrameRate
import com.example.domain.video.VideoExportMath
import com.example.domain.video.VideoExportOptions
import com.example.domain.video.VideoExportPlan
import com.example.domain.video.VideoExportResolution
import com.example.domain.video.VideoFilterPreset
import com.example.domain.video.VideoPerformanceProfile
import com.example.domain.video.VideoPlaybackMode
import com.example.domain.video.VideoSplitResult
import com.example.domain.video.VideoTextOverlay
import com.example.domain.video.VideoTimelineMath
import com.example.domain.video.VideoTimelineSegment
import com.example.domain.video.VideoTimelineState
import com.example.domain.video.VideoToolCategory
import com.example.domain.video.VideoTrimMath
import com.example.domain.video.VideoWatermarkConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class VideoTrimUiState(
    val activeProject: StudioProject? = null,
    val settings: StudioSettings = StudioSettings(),
    val capabilities: DeviceCapabilities? = null,
    val performanceProfile: VideoPerformanceProfile = VideoPerformanceProfile.forCapabilities(null),
    val modeWarnings: List<CapabilityWarning> = emptyList(),
    val libraryVideos: List<MediaAsset> = emptyList(),
    val segments: List<VideoTimelineSegment> = emptyList(),
    val selectedSegmentId: String? = null,
    val timelinePositionMs: Long = 0L,
    val playbackMode: VideoPlaybackMode = VideoPlaybackMode.TIMELINE,
    val isPlaying: Boolean = false,
    val isLoadingVideo: Boolean = false,
    val isExporting: Boolean = false,
    val exportProgress: Float = 0f,
    val exportStageLabel: String = "",
    val pendingDeleteSegment: VideoTimelineSegment? = null,
    val pendingReplaceSegmentId: String? = null,
    val showMergeDialog: Boolean = false,
    val pendingSeekRequest: VideoSeekRequest? = null,
    val activeToolCategory: VideoToolCategory = VideoToolCategory.EDIT,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val errorMessage: String? = null,
    val statusMessage: String? = null,
    val exportOptions: VideoExportOptions = VideoExportOptions(),
    val lastExportSuccess: VideoTrimExportResult.Success? = null,
    val lastMergeExportSuccess: VideoMergeExportResult.Success? = null,
    val lastRenderExportSuccess: VideoRenderExportResult.Success? = null,
) {
    val selectedExportPlan: VideoExportPlan
        get() = VideoExportMath.buildExportPlan(
            segments = selectedSegment?.let(::listOf).orEmpty(),
            options = exportOptions,
            capabilities = capabilities,
        )

    val timelineExportPlan: VideoExportPlan
        get() = VideoExportMath.buildExportPlan(
            segments = segments,
            options = exportOptions,
            capabilities = capabilities,
        )
    val placements: List<TimelineSegmentPlacement>
        get() = VideoTimelineMath.computePlacements(segments)

    val totalTimelineDurationMs: Long
        get() = VideoTimelineMath.totalDurationMs(segments)

    val selectedSegment: VideoTimelineSegment?
        get() = segments.firstOrNull { it.id == selectedSegmentId } ?: segments.firstOrNull()

    val selectedSegmentIndex: Int
        get() = selectedSegment?.let { sel -> segments.indexOfFirst { it.id == sel.id } } ?: -1

    val selectedPlacement: TimelineSegmentPlacement?
        get() = selectedSegment?.let { VideoTimelineMath.placementForSegment(segments, it.id) }

    val activePlaybackMapping: TimelinePositionMapping?
        get() = VideoTimelineMath.locateAtTimelinePosition(segments, timelinePositionMs)

    val activeSegment: VideoTimelineSegment?
        get() = if (isPlaying && playbackMode == VideoPlaybackMode.TIMELINE) {
            activePlaybackMapping?.segment ?: selectedSegment
        } else {
            selectedSegment ?: activePlaybackMapping?.segment
        }

    val activeSourcePositionMs: Long
        get() {
            val active = activeSegment ?: return 0L
            val placement = VideoTimelineMath.placementForSegment(segments, active.id) ?: return active.trimStartMs
            val offset = (timelinePositionMs - placement.timelineStartMs).coerceIn(0L, placement.durationMs)
            return (active.trimStartMs + offset).coerceIn(active.trimStartMs, active.trimEndMs)
        }

    val canSplitSelectedAtPlayhead: Boolean
        get() {
            val mapping = activePlaybackMapping ?: return false
            val target = selectedSegment ?: return false
            if (mapping.segment.id != target.id) return false
            return VideoTimelineMath.canSplitAt(target, mapping.sourcePositionMs)
        }

    // Backwards-compatible properties representing the currently selected segment
    val metadata: VideoMetadata?
        get() = selectedSegment?.let { seg ->
            VideoMetadata(
                uriString = seg.sourceUri,
                displayName = seg.displayName,
                mimeType = seg.mimeType,
                durationMs = seg.sourceDurationMs,
                width = seg.width,
                height = seg.height,
                rotationDegrees = seg.rotationDegrees,
                fileSizeBytes = seg.fileSizeBytes,
                hasVideoTrack = true,
                hasAudioTrack = seg.hasAudioTrack,
                videoMimeType = seg.videoMimeType,
            )
        }

    val trimStartMs: Long
        get() = selectedSegment?.trimStartMs ?: 0L

    val trimEndMs: Long
        get() = selectedSegment?.trimEndMs ?: 0L

    val currentPositionMs: Long
        get() = selectedSegment?.let { seg ->
            val placement = VideoTimelineMath.placementForSegment(segments, seg.id) ?: return@let seg.trimStartMs
            val offset = (timelinePositionMs - placement.timelineStartMs).coerceIn(0L, placement.durationMs)
            (seg.trimStartMs + offset).coerceIn(seg.trimStartMs, seg.trimEndMs)
        } ?: 0L

    val selectedDurationMs: Long
        get() = selectedSegment?.durationMs ?: 0L

    val hasVideo: Boolean
        get() = segments.isNotEmpty() && selectedSegment != null && selectedSegment!!.sourceDurationMs > 0L

    val hasTrimChanged: Boolean
        get() = selectedSegment?.isTrimmed == true

    val currentMode: EditingMode
        get() = settings.editingMode
}

data class VideoSeekRequest(
    val id: Long,
    val segmentId: String,
    val sourceUri: String,
    val sourcePositionMs: Long,
)

class VideoTrimViewModel(
    private val context: Context,
    private val projectRepository: ProjectRepository,
    private val mediaLibraryRepository: MediaLibraryRepository,
    private val preferencesRepository: StudioPreferencesRepository,
    private val videoTrimEngine: VideoTrimEngine,
    private val initialProjectId: String?,
    private val capabilityDetector: AndroidDeviceCapabilityDetector? = null,
    val thumbnailStripLoader: VideoThumbnailStripLoader? = null,
    private val videoMergeEngine: VideoMergeEngine? = null,
    private val videoRenderExportEngine: VideoRenderExportEngine? = null,
) : ViewModel() {

    val supportsReencodedExport: Boolean
        get() = videoRenderExportEngine != null

    private val _uiState = MutableStateFlow(VideoTrimUiState())
    val uiState: StateFlow<VideoTrimUiState> = _uiState.asStateFlow()

    private var exportJob: Job? = null
    private var loadedProjectVideoOnce = false
    private var seekCounter = 0L
    private val undoStack = ArrayDeque<VideoTimelineState>()
    private val redoStack = ArrayDeque<VideoTimelineState>()
    private val maxHistoryEntries = 30

    init {
        viewModelScope.launch {
            preferencesRepository.settingsFlow.collectLatest { settings ->
                _uiState.update { current ->
                    current.copy(
                        settings = settings,
                        modeWarnings = FeatureGate.evaluateModeCompatibilityWarnings(
                            mode = settings.editingMode,
                            capabilities = current.capabilities,
                        ),
                    )
                }
            }
        }
        if (capabilityDetector != null) {
            viewModelScope.launch {
                val caps = runCatching { capabilityDetector.inspectCapabilities() }.getOrNull()
                if (caps != null) {
                    _uiState.update { current ->
                        current.copy(
                            capabilities = caps,
                            performanceProfile = VideoPerformanceProfile.forCapabilities(caps),
                            modeWarnings = FeatureGate.evaluateModeCompatibilityWarnings(
                                mode = current.settings.editingMode,
                                capabilities = caps,
                            ),
                        )
                    }
                }
            }
        }
        viewModelScope.launch {
            mediaLibraryRepository.observeAssetsByType(MediaType.VIDEO).collectLatest { videos ->
                _uiState.update { it.copy(libraryVideos = videos) }
            }
        }
        if (initialProjectId != null) {
            viewModelScope.launch {
                projectRepository.observeProject(initialProjectId).collectLatest { project ->
                    _uiState.update { it.copy(activeProject = project) }
                    if (project != null && !loadedProjectVideoOnce && _uiState.value.segments.isEmpty()) {
                        loadedProjectVideoOnce = true
                        val savedTimeline = project.manifest.videoTimelineState
                        if (savedTimeline != null && savedTimeline.segments.isNotEmpty()) {
                            val selectedId = savedTimeline.selectedSegmentId
                                ?.takeIf { id -> savedTimeline.segments.any { it.id == id } }
                                ?: savedTimeline.segments.first().id
                            val total = VideoTimelineMath.totalDurationMs(savedTimeline.segments)
                            val clampedPlayhead = savedTimeline.playheadPositionMs.coerceIn(0L, total)
                            val mapping = VideoTimelineMath.locateAtTimelinePosition(
                                savedTimeline.segments,
                                clampedPlayhead,
                            )
                            _uiState.update {
                                it.copy(
                                    segments = savedTimeline.segments,
                                    selectedSegmentId = selectedId,
                                    timelinePositionMs = clampedPlayhead,
                                    pendingSeekRequest = mapping?.let { m ->
                                        nextSeekRequest(m.segment.id, m.segment.sourceUri, m.sourcePositionMs)
                                    },
                                    statusMessage = "Restored ${savedTimeline.segments.size} timeline clip(s).",
                                )
                            }
                        } else {
                            val linkedVideo = projectRepository.observeLinkedAssets(initialProjectId)
                                .first()
                                .firstOrNull { it.mediaType == MediaType.VIDEO }
                            if (linkedVideo != null) {
                                selectLibraryVideo(linkedVideo, appendToTimeline = false)
                            }
                        }
                    }
                }
            }
        }
    }

    // --- 1. VIDEO IMPORT ---

    fun selectVideo(uri: Uri, appendToTimeline: Boolean = _uiState.value.segments.isNotEmpty()) {
        exportJob?.cancel()
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
        loadVideoUri(uri, appendToTimeline = appendToTimeline)
    }

    fun importVideoToTimeline(uri: Uri) {
        selectVideo(uri, appendToTimeline = _uiState.value.segments.isNotEmpty())
    }

    fun selectLibraryVideo(asset: MediaAsset, appendToTimeline: Boolean = _uiState.value.segments.isNotEmpty()) {
        exportJob?.cancel()
        val uri = runCatching { Uri.parse(asset.effectiveUriString) }.getOrNull()
        if (uri == null) {
            _uiState.update {
                it.copy(errorMessage = "Could not open linked video '${asset.displayName}'.")
            }
            return
        }
        loadVideoUri(uri, appendToTimeline = appendToTimeline)
    }

    private fun loadVideoUri(uri: Uri, appendToTimeline: Boolean) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoadingVideo = true,
                    isPlaying = false,
                    errorMessage = null,
                    statusMessage = null,
                    lastExportSuccess = null,
                )
            }
            when (val result = videoTrimEngine.inspectVideo(uri)) {
                is VideoLoadResult.Success -> {
                    applyImportedMetadata(result.metadata, appendToTimeline = appendToTimeline)
                }
                is VideoLoadResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isLoadingVideo = false,
                            errorMessage = result.reason,
                        )
                    }
                }
            }
        }
    }

    internal fun applyImportedMetadata(meta: VideoMetadata, appendToTimeline: Boolean) {
        val clamped = VideoTrimMath.clampTrimRange(
            startMs = 0L,
            endMs = meta.durationMs,
            totalDurationMs = meta.durationMs,
        )
        val newSegment = VideoTimelineSegment(
            id = UUID.randomUUID().toString(),
            sourceUri = meta.uriString,
            displayName = meta.displayName,
            mimeType = meta.mimeType,
            videoMimeType = meta.videoMimeType,
            sourceDurationMs = meta.durationMs,
            trimStartMs = clamped.startMs,
            trimEndMs = clamped.endMs,
            width = meta.width,
            height = meta.height,
            rotationDegrees = meta.rotationDegrees,
            fileSizeBytes = meta.fileSizeBytes,
            hasAudioTrack = meta.hasAudioTrack,
        )

        val currentSegments = _uiState.value.segments
        val updatedSegments = if (appendToTimeline && currentSegments.isNotEmpty()) {
            currentSegments + newSegment
        } else {
            listOf(newSegment)
        }

        val placement = VideoTimelineMath.placementForSegment(updatedSegments, newSegment.id)
        val startPlayhead = placement?.timelineStartMs ?: 0L
        if (currentSegments.isNotEmpty()) {
            pushUndoSnapshot()
        }

        _uiState.update {
            it.copy(
                segments = updatedSegments,
                selectedSegmentId = newSegment.id,
                timelinePositionMs = startPlayhead,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
                playbackMode = VideoPlaybackMode.TIMELINE,
                isPlaying = false,
                isLoadingVideo = false,
                pendingSeekRequest = nextSeekRequest(newSegment.id, newSegment.sourceUri, newSegment.trimStartMs),
                errorMessage = null,
                statusMessage = if (updatedSegments.size > 1) {
                    "Added '${meta.displayName}' to timeline (${updatedSegments.size} clips, total ${VideoTrimMath.formatTrimTimestamp(VideoTimelineMath.totalDurationMs(updatedSegments))})."
                } else {
                    "Imported '${meta.displayName}' (${meta.resolutionLabel}, ${VideoTrimMath.formatTrimTimestamp(meta.durationMs)})."
                },
            )
        }
        persistTimelineIfProjectOpen()
    }

    fun onSelectionCancelled() {
        _uiState.update { it.copy(statusMessage = "Selection cancelled.") }
    }

    fun onPlaybackError(reason: String) {
        _uiState.update {
            it.copy(
                isPlaying = false,
                errorMessage = "Playback preview error: $reason",
            )
        }
    }

    // --- MODE SWITCHING (All 4 features stay unlocked in Standard, Professional, Advanced) ---

    fun selectEditingMode(mode: EditingMode) {
        viewModelScope.launch {
            val result = preferencesRepository.setEditingMode(mode)
            if (result.isSuccess) {
                _uiState.update { current ->
                    current.copy(
                        statusMessage = "Switched to ${mode.title} mode. All timeline clips and edits preserved.",
                        modeWarnings = FeatureGate.evaluateModeCompatibilityWarnings(mode, current.capabilities),
                    )
                }
            } else {
                _uiState.update {
                    it.copy(errorMessage = "Failed to save ${mode.title} mode preference.")
                }
            }
        }
    }

    // --- TIMELINE SELECTION & PLAYHEAD ---

    fun selectSegment(segmentId: String) {
        val state = _uiState.value
        val placement = VideoTimelineMath.placementForSegment(state.segments, segmentId) ?: return
        _uiState.update {
            it.copy(
                selectedSegmentId = segmentId,
                timelinePositionMs = placement.timelineStartMs,
                isPlaying = false,
                playbackMode = VideoPlaybackMode.TIMELINE,
                pendingSeekRequest = nextSeekRequest(
                    segmentId = placement.segment.id,
                    sourceUri = placement.segment.sourceUri,
                    sourcePositionMs = placement.segment.trimStartMs,
                ),
                errorMessage = null,
            )
        }
        persistTimelineIfProjectOpen()
    }

    fun seekTimeline(timelinePositionMs: Long, selectSegmentAtPlayhead: Boolean = true) {
        val state = _uiState.value
        val mapping = VideoTimelineMath.locateAtTimelinePosition(state.segments, timelinePositionMs) ?: return
        _uiState.update {
            it.copy(
                timelinePositionMs = mapping.timelinePositionMs,
                selectedSegmentId = if (selectSegmentAtPlayhead) mapping.segment.id else it.selectedSegmentId,
                pendingSeekRequest = nextSeekRequest(
                    segmentId = mapping.segment.id,
                    sourceUri = mapping.segment.sourceUri,
                    sourcePositionMs = mapping.sourcePositionMs,
                ),
            )
        }
    }

    fun jumpToSelectedClipStart() {
        val state = _uiState.value
        val placement = state.selectedPlacement ?: return
        _uiState.update {
            it.copy(
                isPlaying = false,
                timelinePositionMs = placement.timelineStartMs,
                pendingSeekRequest = nextSeekRequest(
                    segmentId = placement.segment.id,
                    sourceUri = placement.segment.sourceUri,
                    sourcePositionMs = placement.segment.trimStartMs,
                ),
            )
        }
    }

    fun jumpToSelectedClipEnd() {
        val state = _uiState.value
        val placement = state.selectedPlacement ?: return
        _uiState.update {
            it.copy(
                isPlaying = false,
                timelinePositionMs = placement.timelineEndMs,
                pendingSeekRequest = nextSeekRequest(
                    segmentId = placement.segment.id,
                    sourceUri = placement.segment.sourceUri,
                    sourcePositionMs = placement.segment.trimEndMs,
                ),
            )
        }
    }

    fun consumeSeekRequest(requestId: Long) {
        _uiState.update { current ->
            if (current.pendingSeekRequest?.id == requestId) {
                current.copy(pendingSeekRequest = null)
            } else {
                current
            }
        }
    }

    // --- 2. VIDEO TRIMMING (Non-destructive per selected segment) ---

    fun updateTrimRange(startMs: Long, endMs: Long, recordUndo: Boolean = true) {
        val state = _uiState.value
        val target = state.selectedSegment ?: return
        val updatedSegment = VideoTimelineMath.clampSegmentTrim(target, startMs, endMs)
        val prevStart = target.trimStartMs
        val prevEnd = target.trimEndMs
        if (updatedSegment.trimStartMs == prevStart && updatedSegment.trimEndMs == prevEnd) return
        if (recordUndo) {
            pushUndoSnapshot()
        }

        val updatedSegments = state.segments.map { if (it.id == target.id) updatedSegment else it }
        val placement = VideoTimelineMath.placementForSegment(updatedSegments, target.id) ?: return

        val focusSourceMs = when {
            updatedSegment.trimStartMs != prevStart -> updatedSegment.trimStartMs
            updatedSegment.trimEndMs != prevEnd -> updatedSegment.trimEndMs
            else -> state.activeSourcePositionMs.coerceIn(updatedSegment.trimStartMs, updatedSegment.trimEndMs)
        }
        val nextTimelinePos = placement.timelineStartMs + (focusSourceMs - updatedSegment.trimStartMs)

        _uiState.update {
            it.copy(
                segments = updatedSegments,
                timelinePositionMs = nextTimelinePos.coerceIn(0L, VideoTimelineMath.totalDurationMs(updatedSegments)),
                isPlaying = false,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
                pendingSeekRequest = nextSeekRequest(updatedSegment.id, updatedSegment.sourceUri, focusSourceMs),
                errorMessage = null,
            )
        }
        persistTimelineIfProjectOpen()
    }

    fun nudgeTrimStart(deltaMs: Long) {
        val target = _uiState.value.selectedSegment ?: return
        val maxStart = (target.trimEndMs - VideoTrimMath.MIN_TRIM_DURATION_MS).coerceAtLeast(0L)
        val nextStart = (target.trimStartMs + deltaMs).coerceIn(0L, maxStart)
        updateTrimRange(startMs = nextStart, endMs = target.trimEndMs)
    }

    fun nudgeTrimEnd(deltaMs: Long) {
        val target = _uiState.value.selectedSegment ?: return
        val minEnd = (target.trimStartMs + VideoTrimMath.MIN_TRIM_DURATION_MS).coerceAtMost(target.sourceDurationMs)
        val nextEnd = (target.trimEndMs + deltaMs).coerceIn(minEnd, target.sourceDurationMs)
        updateTrimRange(startMs = target.trimStartMs, endMs = nextEnd)
    }

    fun setTrimStartToCurrent() {
        val state = _uiState.value
        val target = state.selectedSegment ?: return
        val mapping = state.activePlaybackMapping
        val sourcePos = if (mapping?.segment?.id == target.id) mapping.sourcePositionMs else state.currentPositionMs
        updateTrimRange(startMs = sourcePos, endMs = target.trimEndMs)
    }

    fun setTrimEndToCurrent() {
        val state = _uiState.value
        val target = state.selectedSegment ?: return
        val mapping = state.activePlaybackMapping
        val sourcePos = if (mapping?.segment?.id == target.id) mapping.sourcePositionMs else state.currentPositionMs
        updateTrimRange(startMs = target.trimStartMs, endMs = sourcePos)
    }

    fun resetTrimRange() {
        val state = _uiState.value
        val target = state.selectedSegment ?: return
        if (!target.isTrimmed) return
        pushUndoSnapshot()
        val resetSeg = target.copy(
            trimStartMs = 0L,
            trimEndMs = target.sourceDurationMs,
        )
        val updatedSegments = state.segments.map { if (it.id == target.id) resetSeg else it }
        val placement = VideoTimelineMath.placementForSegment(updatedSegments, target.id) ?: return
        _uiState.update {
            it.copy(
                segments = updatedSegments,
                timelinePositionMs = placement.timelineStartMs,
                isPlaying = false,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
                pendingSeekRequest = nextSeekRequest(resetSeg.id, resetSeg.sourceUri, 0L),
                statusMessage = "Clip trim reset to full source video.",
                errorMessage = null,
            )
        }
        persistTimelineIfProjectOpen()
    }

    // --- 3. VIDEO SPLITTING (Independent timeline segments sharing read-only source URI) ---

    fun splitAtPlayhead() {
        val state = _uiState.value
        if (state.segments.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Import a video before splitting.") }
            return
        }
        val mapping = state.activePlaybackMapping ?: return
        val targetSegment = mapping.segment

        when (
            val result = VideoTimelineMath.splitSegment(
                segments = state.segments,
                segmentId = targetSegment.id,
                sourceSplitMs = mapping.sourcePositionMs,
            )
        ) {
            is VideoSplitResult.Success -> {
                pushUndoSnapshot()
                val rightPlacement = VideoTimelineMath.placementForSegment(result.segments, result.rightSegment.id)
                val newPlayhead = rightPlacement?.timelineStartMs ?: state.timelinePositionMs
                _uiState.update {
                    it.copy(
                        segments = result.segments,
                        selectedSegmentId = result.rightSegment.id,
                        timelinePositionMs = newPlayhead,
                        isPlaying = false,
                        canUndo = undoStack.isNotEmpty(),
                        canRedo = redoStack.isNotEmpty(),
                        playbackMode = VideoPlaybackMode.TIMELINE,
                        pendingSeekRequest = nextSeekRequest(
                            segmentId = result.rightSegment.id,
                            sourceUri = result.rightSegment.sourceUri,
                            sourcePositionMs = result.rightSegment.trimStartMs,
                        ),
                        errorMessage = null,
                        statusMessage = "Split into 2 independent clips (${VideoTrimMath.formatTrimTimestamp(result.leftSegment.durationMs)} + ${VideoTrimMath.formatTrimTimestamp(result.rightSegment.durationMs)}). Total ${VideoTrimMath.formatTrimTimestamp(VideoTimelineMath.totalDurationMs(result.segments))}.",
                    )
                }
                persistTimelineIfProjectOpen()
            }
            is VideoSplitResult.CannotSplit -> {
                _uiState.update {
                    it.copy(
                        isPlaying = false,
                        errorMessage = result.reason,
                    )
                }
            }
        }
    }

    // --- 4. VIDEO DELETING (With confirmation & strict single-segment isolation) ---

    fun requestDeleteSelectedSegment() {
        val target = _uiState.value.selectedSegment ?: return
        _uiState.update { it.copy(isPlaying = false, pendingDeleteSegment = target) }
    }

    fun requestDeleteSegment(segmentId: String) {
        val target = _uiState.value.segments.firstOrNull { it.id == segmentId } ?: return
        _uiState.update { it.copy(isPlaying = false, pendingDeleteSegment = target) }
    }

    fun cancelDeleteSegment() {
        _uiState.update { it.copy(pendingDeleteSegment = null) }
    }

    fun confirmDeleteSegment() {
        val state = _uiState.value
        val target = state.pendingDeleteSegment ?: return
        val result = VideoTimelineMath.deleteSegment(
            segments = state.segments,
            segmentId = target.id,
            currentPlayheadMs = state.timelinePositionMs,
        )
        val nextMapping = VideoTimelineMath.locateAtTimelinePosition(
            result.segments,
            result.nextPlayheadPositionMs,
        )
        val nextTotal = VideoTimelineMath.totalDurationMs(result.segments)

        pushUndoSnapshot()
        _uiState.update {
            it.copy(
                segments = result.segments,
                selectedSegmentId = result.nextSelectedSegmentId,
                timelinePositionMs = result.nextPlayheadPositionMs,
                pendingDeleteSegment = null,
                isPlaying = false,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
                playbackMode = VideoPlaybackMode.TIMELINE,
                pendingSeekRequest = nextMapping?.let { m ->
                    nextSeekRequest(m.segment.id, m.segment.sourceUri, m.sourcePositionMs)
                },
                errorMessage = null,
                statusMessage = if (result.segments.isEmpty()) {
                    "Deleted '${target.displayName}' from timeline. Original file preserved on device."
                } else {
                    "Deleted clip from timeline (${result.segments.size} remaining, total ${VideoTrimMath.formatTrimTimestamp(nextTotal)}). Original file preserved."
                },
            )
        }
        persistTimelineIfProjectOpen()
    }

    // --- 5. VIDEO DUPLICATING (Adjacent identical copy, no physical file copy) ---

    fun duplicateSelectedSegment() {
        val targetId = _uiState.value.selectedSegment?.id ?: return
        duplicateSegment(targetId)
    }

    fun duplicateSegment(segmentId: String) {
        val state = _uiState.value
        val result = VideoClipOperationsMath.duplicateSegment(state.segments, segmentId) ?: return
        val placement = VideoTimelineMath.placementForSegment(result.segments, result.duplicatedSegment.id)
        val nextPlayhead = placement?.timelineStartMs ?: state.timelinePositionMs
        val totalMs = VideoTimelineMath.totalDurationMs(result.segments)

        pushUndoSnapshot()
        _uiState.update {
            it.copy(
                segments = result.segments,
                selectedSegmentId = result.duplicatedSegment.id,
                timelinePositionMs = nextPlayhead,
                isPlaying = false,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
                playbackMode = VideoPlaybackMode.TIMELINE,
                pendingSeekRequest = nextSeekRequest(
                    segmentId = result.duplicatedSegment.id,
                    sourceUri = result.duplicatedSegment.sourceUri,
                    sourcePositionMs = result.duplicatedSegment.trimStartMs,
                ),
                errorMessage = null,
                statusMessage = "Duplicated '${result.duplicatedSegment.displayName}' at position ${result.insertedIndex + 1} (${result.segments.size} clips, total ${VideoTrimMath.formatTrimTimestamp(totalMs)}). No duplicate file created.",
            )
        }
        persistTimelineIfProjectOpen()
    }

    // --- 6. VIDEO CLONING (Independent project instance with shared lineage) ---

    fun cloneSelectedSegment(insertAtIndex: Int = _uiState.value.segments.size) {
        val targetId = _uiState.value.selectedSegment?.id ?: return
        cloneSegment(targetId, insertAtIndex = insertAtIndex)
    }

    fun cloneSegment(segmentId: String, insertAtIndex: Int = _uiState.value.segments.size) {
        val state = _uiState.value
        val result = VideoClipOperationsMath.cloneSegment(
            segments = state.segments,
            segmentId = segmentId,
            insertAtIndex = insertAtIndex,
        ) ?: return
        val placement = VideoTimelineMath.placementForSegment(result.segments, result.clonedSegment.id)
        val nextPlayhead = placement?.timelineStartMs ?: state.timelinePositionMs
        val totalMs = VideoTimelineMath.totalDurationMs(result.segments)

        pushUndoSnapshot()
        _uiState.update {
            it.copy(
                segments = result.segments,
                selectedSegmentId = result.clonedSegment.id,
                timelinePositionMs = nextPlayhead,
                isPlaying = false,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
                playbackMode = VideoPlaybackMode.TIMELINE,
                pendingSeekRequest = nextSeekRequest(
                    segmentId = result.clonedSegment.id,
                    sourceUri = result.clonedSegment.sourceUri,
                    sourcePositionMs = result.clonedSegment.trimStartMs,
                ),
                errorMessage = null,
                statusMessage = "Created ${result.clonedSegment.instanceLabel ?: "clone"} of '${result.clonedSegment.displayName}' as an independent instance (total ${VideoTrimMath.formatTrimTimestamp(totalMs)}). No duplicate file created.",
            )
        }
        persistTimelineIfProjectOpen()
    }

    fun moveSelectedSegmentLeft() {
        val targetId = _uiState.value.selectedSegment?.id ?: return
        moveSegment(targetId, delta = -1)
    }

    fun moveSelectedSegmentRight() {
        val targetId = _uiState.value.selectedSegment?.id ?: return
        moveSegment(targetId, delta = 1)
    }

    fun moveSegment(segmentId: String, delta: Int) {
        val state = _uiState.value
        val updated = VideoClipOperationsMath.moveSegment(state.segments, segmentId, delta)
        if (updated == state.segments) return
        val placement = VideoTimelineMath.placementForSegment(updated, segmentId) ?: return
        pushUndoSnapshot()
        _uiState.update {
            it.copy(
                segments = updated,
                selectedSegmentId = segmentId,
                timelinePositionMs = placement.timelineStartMs,
                isPlaying = false,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
                pendingSeekRequest = nextSeekRequest(
                    segmentId = placement.segment.id,
                    sourceUri = placement.segment.sourceUri,
                    sourcePositionMs = placement.segment.trimStartMs,
                ),
                statusMessage = "Moved clip to position ${placement.index + 1} of ${updated.size}.",
            )
        }
        persistTimelineIfProjectOpen()
    }

    // --- 7. VIDEO REPLACING (Preserves slot index & editing context) ---

    fun requestReplaceSelectedSegment() {
        val targetId = _uiState.value.selectedSegment?.id ?: return
        _uiState.update { it.copy(isPlaying = false, pendingReplaceSegmentId = targetId, errorMessage = null) }
    }

    fun requestReplaceSegment(segmentId: String) {
        if (_uiState.value.segments.none { it.id == segmentId }) return
        _uiState.update { it.copy(isPlaying = false, pendingReplaceSegmentId = segmentId, errorMessage = null) }
    }

    fun cancelReplaceSegment() {
        _uiState.update { it.copy(pendingReplaceSegmentId = null) }
    }

    fun replaceSegmentWithUri(uri: Uri) {
        val targetId = _uiState.value.pendingReplaceSegmentId ?: _uiState.value.selectedSegment?.id ?: return
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoadingVideo = true,
                    isPlaying = false,
                    pendingReplaceSegmentId = null,
                    errorMessage = null,
                    statusMessage = null,
                )
            }
            when (val result = videoTrimEngine.inspectVideo(uri)) {
                is VideoLoadResult.Success -> {
                    applyReplacementMetadata(targetId, result.metadata)
                }
                is VideoLoadResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isLoadingVideo = false,
                            errorMessage = "Could not replace clip: ${result.reason}",
                        )
                    }
                }
            }
        }
    }

    fun replaceSegmentWithLibraryAsset(asset: MediaAsset) {
        val uri = runCatching { Uri.parse(asset.effectiveUriString) }.getOrNull()
        if (uri == null) {
            _uiState.update {
                it.copy(
                    pendingReplaceSegmentId = null,
                    errorMessage = "Could not open library video '${asset.displayName}'.",
                )
            }
            return
        }
        replaceSegmentWithUri(uri)
    }

    internal fun applyReplacementMetadata(segmentId: String, meta: VideoMetadata) {
        val state = _uiState.value
        val result = VideoClipOperationsMath.replaceSegment(
            segments = state.segments,
            segmentId = segmentId,
            replacement = ReplacementVideoInfo(
                sourceUri = meta.uriString,
                displayName = meta.displayName,
                mimeType = meta.mimeType,
                videoMimeType = meta.videoMimeType,
                durationMs = meta.durationMs,
                width = meta.width,
                height = meta.height,
                rotationDegrees = meta.rotationDegrees,
                fileSizeBytes = meta.fileSizeBytes,
                hasAudioTrack = meta.hasAudioTrack,
            ),
        )
        if (result == null) {
            _uiState.update {
                it.copy(
                    isLoadingVideo = false,
                    errorMessage = "Selected clip could not be replaced.",
                )
            }
            return
        }

        val placement = VideoTimelineMath.placementForSegment(result.segments, result.replacedSegment.id)
        val nextPlayhead = placement?.timelineStartMs ?: 0L
        val statusMsg = buildString {
            append("Replaced Clip ${result.replacedIndex + 1} with '${meta.displayName}'.")
            result.note?.let { append(" $it") }
        }

        pushUndoSnapshot()
        _uiState.update {
            it.copy(
                segments = result.segments,
                selectedSegmentId = result.replacedSegment.id,
                timelinePositionMs = nextPlayhead,
                isLoadingVideo = false,
                isPlaying = false,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
                pendingReplaceSegmentId = null,
                playbackMode = VideoPlaybackMode.TIMELINE,
                pendingSeekRequest = nextSeekRequest(
                    segmentId = result.replacedSegment.id,
                    sourceUri = result.replacedSegment.sourceUri,
                    sourcePositionMs = result.replacedSegment.trimStartMs,
                ),
                errorMessage = null,
                statusMessage = statusMsg,
            )
        }
        persistTimelineIfProjectOpen()
    }

    // --- 8. VIDEO MERGING (Continuous sequence preview + real lossless MP4 export) ---

    fun openMergeDialog() {
        val state = _uiState.value
        if (state.segments.size < 2) {
            _uiState.update { it.copy(errorMessage = "Import, duplicate, or clone at least 2 clips to merge.") }
            return
        }
        _uiState.update {
            it.copy(
                isPlaying = false,
                showMergeDialog = true,
                errorMessage = null,
            )
        }
    }

    fun dismissMergeDialog() {
        _uiState.update { it.copy(showMergeDialog = false) }
    }

    fun previewMergedSequence(orderedSegmentIds: List<String>) {
        val state = _uiState.value
        val ordered = orderedSegmentIds.mapNotNull { id -> state.segments.firstOrNull { it.id == id } }
        if (ordered.size < 2) {
            _uiState.update { it.copy(errorMessage = "Select at least 2 clips to preview merged playback.") }
            return
        }
        val remaining = state.segments.filterNot { seg -> ordered.any { it.id == seg.id } }
        val updatedSegments = ordered + remaining
        val first = ordered.first()
        if (updatedSegments != state.segments) {
            pushUndoSnapshot()
        }
        _uiState.update {
            it.copy(
                segments = updatedSegments,
                selectedSegmentId = first.id,
                timelinePositionMs = 0L,
                showMergeDialog = false,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
                playbackMode = VideoPlaybackMode.TIMELINE,
                isPlaying = true,
                pendingSeekRequest = nextSeekRequest(first.id, first.sourceUri, first.trimStartMs),
                errorMessage = null,
                statusMessage = "Previewing merged sequence of ${ordered.size} clips (${VideoTrimMath.formatTrimTimestamp(VideoTimelineMath.totalDurationMs(ordered))}).",
            )
        }
        persistTimelineIfProjectOpen()
    }

    fun mergeToGallery(orderedSegmentIds: List<String>, outputBaseName: String) {
        val state = _uiState.value
        if (state.isExporting) return
        val ordered = orderedSegmentIds.mapNotNull { id -> state.segments.firstOrNull { it.id == id } }
        if (ordered.size < 2) {
            _uiState.update { it.copy(errorMessage = "Select at least 2 clips to merge.") }
            return
        }

        val renderEngine = videoRenderExportEngine
        if (renderEngine != null) {
            exportJob = viewModelScope.launch {
                _uiState.update {
                    it.copy(
                        isPlaying = false,
                        showMergeDialog = false,
                        isExporting = true,
                        exportProgress = 0.04f,
                        exportStageLabel = "Preparing merged video...",
                        errorMessage = null,
                        statusMessage = null,
                        lastMergeExportSuccess = null,
                        lastRenderExportSuccess = null,
                    )
                }
                try {
                    val result = renderEngine.exportToMediaStore(
                        segments = ordered,
                        outputBaseName = outputBaseName,
                        options = state.exportOptions,
                        capabilities = state.capabilities,
                        maxBufferBytes = state.performanceProfile.muxBufferCapBytes,
                    ) { progress, stage ->
                        _uiState.update { it.copy(exportProgress = progress, exportStageLabel = stage) }
                    }
                    handleRenderExportResult(
                        result = result,
                        destinationLabel = "Movies/Dauson Studio",
                        isMerge = true,
                    )
                } catch (_: CancellationException) {
                    _uiState.update {
                        it.copy(
                            isExporting = false,
                            exportProgress = 0f,
                            exportStageLabel = "",
                            statusMessage = "Video merge cancelled.",
                        )
                    }
                }
            }
            return
        }

        val engine = videoMergeEngine ?: run {
            _uiState.update { it.copy(errorMessage = "Merge export engine is unavailable.") }
            return
        }
        val bufferCap = state.performanceProfile.muxBufferCapBytes
        exportJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isPlaying = false,
                    showMergeDialog = false,
                    isExporting = true,
                    exportProgress = 0.04f,
                    exportStageLabel = "Preparing merged video...",
                    errorMessage = null,
                    statusMessage = null,
                    lastMergeExportSuccess = null,
                )
            }
            try {
                val result = engine.mergeAndExportToMediaStore(
                    segments = ordered,
                    outputBaseName = outputBaseName,
                    maxBufferBytes = bufferCap,
                ) { progress, stage ->
                    _uiState.update { it.copy(exportProgress = progress, exportStageLabel = stage) }
                }
                handleMergeExportResult(result, destinationLabel = "Movies/Dauson Studio")
            } catch (_: CancellationException) {
                _uiState.update {
                    it.copy(
                        isExporting = false,
                        exportProgress = 0f,
                        exportStageLabel = "",
                        statusMessage = "Video merge cancelled.",
                    )
                }
            }
        }
    }

    fun mergeToDocumentUri(orderedSegmentIds: List<String>, targetUri: Uri, displayName: String) {
        val state = _uiState.value
        if (state.isExporting) return
        val ordered = orderedSegmentIds.mapNotNull { id -> state.segments.firstOrNull { it.id == id } }
        if (ordered.size < 2) {
            _uiState.update { it.copy(errorMessage = "Select at least 2 clips to merge.") }
            return
        }

        val renderEngine = videoRenderExportEngine
        if (renderEngine != null) {
            exportJob = viewModelScope.launch {
                _uiState.update {
                    it.copy(
                        isPlaying = false,
                        showMergeDialog = false,
                        isExporting = true,
                        exportProgress = 0.04f,
                        exportStageLabel = "Preparing merged video...",
                        errorMessage = null,
                        statusMessage = null,
                        lastMergeExportSuccess = null,
                        lastRenderExportSuccess = null,
                    )
                }
                try {
                    val result = renderEngine.exportToDocumentUri(
                        segments = ordered,
                        targetUri = targetUri,
                        displayName = displayName,
                        options = state.exportOptions,
                        capabilities = state.capabilities,
                        maxBufferBytes = state.performanceProfile.muxBufferCapBytes,
                    ) { progress, stage ->
                        _uiState.update { it.copy(exportProgress = progress, exportStageLabel = stage) }
                    }
                    handleRenderExportResult(
                        result = result,
                        destinationLabel = "selected folder",
                        isMerge = true,
                    )
                } catch (_: CancellationException) {
                    _uiState.update {
                        it.copy(
                            isExporting = false,
                            exportProgress = 0f,
                            exportStageLabel = "",
                            statusMessage = "Video merge cancelled.",
                        )
                    }
                }
            }
            return
        }

        val engine = videoMergeEngine ?: run {
            _uiState.update { it.copy(errorMessage = "Merge export engine is unavailable.") }
            return
        }
        val bufferCap = state.performanceProfile.muxBufferCapBytes
        exportJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isPlaying = false,
                    showMergeDialog = false,
                    isExporting = true,
                    exportProgress = 0.04f,
                    exportStageLabel = "Preparing merged video...",
                    errorMessage = null,
                    statusMessage = null,
                    lastMergeExportSuccess = null,
                )
            }
            try {
                val result = engine.mergeAndExportToDocumentUri(
                    segments = ordered,
                    targetUri = targetUri,
                    displayName = displayName,
                    maxBufferBytes = bufferCap,
                ) { progress, stage ->
                    _uiState.update { it.copy(exportProgress = progress, exportStageLabel = stage) }
                }
                handleMergeExportResult(result, destinationLabel = "selected folder")
            } catch (_: CancellationException) {
                _uiState.update {
                    it.copy(
                        isExporting = false,
                        exportProgress = 0f,
                        exportStageLabel = "",
                        statusMessage = "Video merge cancelled.",
                    )
                }
            }
        }
    }

    private fun handleMergeExportResult(result: VideoMergeExportResult, destinationLabel: String) {
        when (result) {
            is VideoMergeExportResult.Success -> {
                val extra = result.note?.let { " $it" }.orEmpty()
                _uiState.update {
                    it.copy(
                        isExporting = false,
                        exportProgress = 1f,
                        exportStageLabel = "",
                        lastMergeExportSuccess = result,
                        statusMessage = "Merged ${result.mergedClipCount} clips into '${result.outputDisplayName}' (${VideoTrimMath.formatTrimTimestamp(result.outputDurationMs)}) in $destinationLabel.$extra",
                    )
                }
            }
            is VideoMergeExportResult.IncompatibleFormats -> {
                _uiState.update {
                    it.copy(
                        isExporting = false,
                        exportProgress = 0f,
                        exportStageLabel = "",
                        errorMessage = "Cannot lossless-merge clips: ${result.reason} Sequence preview still plays all clips continuously.",
                    )
                }
            }
            is VideoMergeExportResult.InsufficientStorage -> {
                _uiState.update {
                    it.copy(
                        isExporting = false,
                        exportProgress = 0f,
                        exportStageLabel = "",
                        errorMessage = "Insufficient storage (${result.availableMb} MB free, ~${result.requiredMb} MB needed). Free space before merging.",
                    )
                }
            }
            is VideoMergeExportResult.Failure -> {
                _uiState.update {
                    it.copy(
                        isExporting = false,
                        exportProgress = 0f,
                        exportStageLabel = "",
                        errorMessage = "Merge failed: ${result.reason}",
                    )
                }
            }
        }
    }

    // --- PLAYBACK SYNCHRONIZATION ---

    fun previewSelectedSegment() {
        val state = _uiState.value
        val placement = state.selectedPlacement ?: return
        _uiState.update {
            it.copy(
                playbackMode = VideoPlaybackMode.SELECTED_CLIP,
                timelinePositionMs = placement.timelineStartMs,
                isPlaying = true,
                pendingSeekRequest = nextSeekRequest(
                    segmentId = placement.segment.id,
                    sourceUri = placement.segment.sourceUri,
                    sourcePositionMs = placement.segment.trimStartMs,
                ),
                errorMessage = null,
            )
        }
    }

    fun setPlaying(playing: Boolean) {
        val state = _uiState.value
        if (!playing) {
            _uiState.update { it.copy(isPlaying = false) }
            return
        }
        if (state.segments.isEmpty()) return

        val total = state.totalTimelineDurationMs
        if (state.timelinePositionMs >= total - 50L) {
            val first = state.segments.first()
            _uiState.update {
                it.copy(
                    playbackMode = VideoPlaybackMode.TIMELINE,
                    selectedSegmentId = first.id,
                    timelinePositionMs = 0L,
                    isPlaying = true,
                    pendingSeekRequest = nextSeekRequest(first.id, first.sourceUri, first.trimStartMs),
                )
            }
        } else {
            _uiState.update {
                it.copy(
                    playbackMode = VideoPlaybackMode.TIMELINE,
                    isPlaying = true,
                )
            }
        }
    }

    fun updatePlaybackPosition(positionMs: Long) {
        val state = _uiState.value
        val active = state.activeSegment ?: return
        onPlayerProgress(active.id, positionMs)
    }

    fun onPlayerProgress(activeSegmentId: String, sourcePositionMs: Long) {
        val state = _uiState.value
        if (state.segments.isEmpty()) return

        val advance = VideoTimelineMath.computePlaybackAdvance(
            segments = state.segments,
            activeSegmentId = activeSegmentId,
            reportedSourceMs = sourcePositionMs,
            playbackMode = state.playbackMode,
        )
        val targetSegment = state.segments.firstOrNull { it.id == advance.targetSegmentId }

        _uiState.update { current ->
            current.copy(
                timelinePositionMs = advance.timelinePositionMs,
                selectedSegmentId = if (current.playbackMode == VideoPlaybackMode.TIMELINE) {
                    advance.targetSegmentId ?: current.selectedSegmentId
                } else {
                    current.selectedSegmentId
                },
                isPlaying = if (advance.shouldStopPlayback) false else current.isPlaying,
                pendingSeekRequest = if (advance.shouldSeekPlayer && targetSegment != null) {
                    nextSeekRequest(targetSegment.id, targetSegment.sourceUri, advance.targetSourcePositionMs)
                } else {
                    current.pendingSeekRequest
                },
            )
        }
    }

    // --- EXPORT OPTIONS & UNIFIED RENDER EXPORT ---

    fun setExportResolution(resolution: VideoExportResolution) {
        _uiState.update { it.copy(exportOptions = it.exportOptions.copy(resolution = resolution)) }
    }

    fun setExportFrameRate(frameRate: VideoExportFrameRate) {
        _uiState.update { it.copy(exportOptions = it.exportOptions.copy(frameRate = frameRate)) }
    }

    fun setUseFastLosslessWhenUnedited(enabled: Boolean) {
        _uiState.update {
            it.copy(exportOptions = it.exportOptions.copy(useFastLosslessWhenUnedited = enabled))
        }
    }

    fun exportToGallery(outputBaseName: String) {
        val state = _uiState.value
        val selected = state.selectedSegment ?: return
        val meta = state.metadata ?: return
        if (state.isExporting) return

        val renderEngine = videoRenderExportEngine
        if (renderEngine != null) {
            exportJob = viewModelScope.launch {
                _uiState.update {
                    it.copy(
                        isPlaying = false,
                        isExporting = true,
                        exportProgress = 0.04f,
                        exportStageLabel = "Preparing export...",
                        errorMessage = null,
                        statusMessage = null,
                        lastExportSuccess = null,
                        lastRenderExportSuccess = null,
                    )
                }
                try {
                    val result = renderEngine.exportToMediaStore(
                        segments = listOf(selected),
                        outputBaseName = outputBaseName,
                        options = state.exportOptions,
                        capabilities = state.capabilities,
                        maxBufferBytes = state.performanceProfile.muxBufferCapBytes,
                    ) { progress, stage ->
                        _uiState.update {
                            it.copy(exportProgress = progress, exportStageLabel = stage)
                        }
                    }
                    handleRenderExportResult(
                        result = result,
                        destinationLabel = "Movies/Dauson Studio",
                        isMerge = false,
                    )
                } catch (_: CancellationException) {
                    _uiState.update {
                        it.copy(
                            isExporting = false,
                            exportProgress = 0f,
                            exportStageLabel = "",
                            statusMessage = "Video export cancelled.",
                        )
                    }
                }
            }
            return
        }

        val sourceUri = runCatching { Uri.parse(meta.uriString) }.getOrNull() ?: return
        val clamped = VideoTrimMath.clampTrimRange(state.trimStartMs, state.trimEndMs, meta.durationMs)
        val bufferCap = state.performanceProfile.muxBufferCapBytes

        exportJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isPlaying = false,
                    isExporting = true,
                    exportProgress = 0.05f,
                    exportStageLabel = "Starting trim export...",
                    errorMessage = null,
                    statusMessage = null,
                    lastExportSuccess = null,
                )
            }
            try {
                val effectiveRotation = selected.effectiveRotationDegrees
                val result = videoTrimEngine.trimAndExportToMediaStore(
                    sourceUri = sourceUri,
                    startMs = clamped.startMs,
                    endMs = clamped.endMs,
                    rotationDegrees = effectiveRotation,
                    outputBaseName = outputBaseName,
                    maxBufferBytes = bufferCap,
                ) { progress, stage ->
                    _uiState.update {
                        it.copy(exportProgress = progress, exportStageLabel = stage)
                    }
                }
                handleExportResult(result, destinationLabel = "Movies/Dauson Studio")
            } catch (_: CancellationException) {
                _uiState.update {
                    it.copy(
                        isExporting = false,
                        exportProgress = 0f,
                        exportStageLabel = "",
                        statusMessage = "Video export cancelled.",
                    )
                }
            }
        }
    }

    fun exportToDocumentUri(targetUri: Uri, displayName: String) {
        val state = _uiState.value
        val selected = state.selectedSegment ?: return
        val meta = state.metadata ?: return
        if (state.isExporting) return

        val renderEngine = videoRenderExportEngine
        if (renderEngine != null) {
            exportJob = viewModelScope.launch {
                _uiState.update {
                    it.copy(
                        isPlaying = false,
                        isExporting = true,
                        exportProgress = 0.04f,
                        exportStageLabel = "Preparing export...",
                        errorMessage = null,
                        statusMessage = null,
                        lastExportSuccess = null,
                        lastRenderExportSuccess = null,
                    )
                }
                try {
                    val result = renderEngine.exportToDocumentUri(
                        segments = listOf(selected),
                        targetUri = targetUri,
                        displayName = displayName,
                        options = state.exportOptions,
                        capabilities = state.capabilities,
                        maxBufferBytes = state.performanceProfile.muxBufferCapBytes,
                    ) { progress, stage ->
                        _uiState.update {
                            it.copy(exportProgress = progress, exportStageLabel = stage)
                        }
                    }
                    handleRenderExportResult(
                        result = result,
                        destinationLabel = "selected folder",
                        isMerge = false,
                    )
                } catch (_: CancellationException) {
                    _uiState.update {
                        it.copy(
                            isExporting = false,
                            exportProgress = 0f,
                            exportStageLabel = "",
                            statusMessage = "Video export cancelled.",
                        )
                    }
                }
            }
            return
        }

        val sourceUri = runCatching { Uri.parse(meta.uriString) }.getOrNull() ?: return
        val clamped = VideoTrimMath.clampTrimRange(state.trimStartMs, state.trimEndMs, meta.durationMs)
        val bufferCap = state.performanceProfile.muxBufferCapBytes

        exportJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isPlaying = false,
                    isExporting = true,
                    exportProgress = 0.05f,
                    exportStageLabel = "Starting trim export...",
                    errorMessage = null,
                    statusMessage = null,
                    lastExportSuccess = null,
                )
            }
            try {
                val effectiveRotation = selected.effectiveRotationDegrees
                val result = videoTrimEngine.trimAndExportToDocumentUri(
                    sourceUri = sourceUri,
                    targetUri = targetUri,
                    displayName = displayName,
                    startMs = clamped.startMs,
                    endMs = clamped.endMs,
                    rotationDegrees = effectiveRotation,
                    maxBufferBytes = bufferCap,
                ) { progress, stage ->
                    _uiState.update {
                        it.copy(exportProgress = progress, exportStageLabel = stage)
                    }
                }
                handleExportResult(result, destinationLabel = "selected folder")
            } catch (_: CancellationException) {
                _uiState.update {
                    it.copy(
                        isExporting = false,
                        exportProgress = 0f,
                        exportStageLabel = "",
                        statusMessage = "Video export cancelled.",
                    )
                }
            }
        }
    }

    fun cancelExport() {
        exportJob?.cancel()
        exportJob = null
    }

    private fun handleRenderExportResult(
        result: VideoRenderExportResult,
        destinationLabel: String,
        isMerge: Boolean,
    ) {
        when (result) {
            is VideoRenderExportResult.Success -> {
                val modeLabel = if (result.usedReencoding) "rendered" else "lossless copy"
                val opsText = if (result.appliedOperations.isNotEmpty()) {
                    " Applied: ${result.appliedOperations.joinToString(", ")}."
                } else {
                    ""
                }
                val extra = result.note?.let { " $it" }.orEmpty()
                _uiState.update {
                    it.copy(
                        isExporting = false,
                        exportProgress = 1f,
                        exportStageLabel = "",
                        lastRenderExportSuccess = result,
                        lastExportSuccess = if (!isMerge) {
                            VideoTrimExportResult.Success(
                                outputUri = result.outputUri,
                                outputDisplayName = result.outputDisplayName,
                                outputDurationMs = result.outputDurationMs,
                                bytesWritten = result.bytesWritten,
                                keyframeAlignedStartMs = 0L,
                            )
                        } else {
                            it.lastExportSuccess
                        },
                        lastMergeExportSuccess = if (isMerge) {
                            VideoMergeExportResult.Success(
                                outputUri = result.outputUri,
                                outputDisplayName = result.outputDisplayName,
                                outputDurationMs = result.outputDurationMs,
                                mergedClipCount = result.exportedClipCount,
                                bytesWritten = result.bytesWritten,
                                audioIncluded = true,
                                note = result.note,
                            )
                        } else {
                            it.lastMergeExportSuccess
                        },
                        statusMessage = "Saved '${result.outputDisplayName}' (${result.outputResolution}, ${VideoTrimMath.formatTrimTimestamp(result.outputDurationMs)}, $modeLabel) to $destinationLabel.$opsText$extra",
                    )
                }
            }
            is VideoRenderExportResult.UnsupportedOperation -> {
                _uiState.update {
                    it.copy(
                        isExporting = false,
                        exportProgress = 0f,
                        exportStageLabel = "",
                        errorMessage = "Unsupported export operation: ${result.reasons.joinToString(" ")}",
                    )
                }
            }
            is VideoRenderExportResult.InsufficientStorage -> {
                _uiState.update {
                    it.copy(
                        isExporting = false,
                        exportProgress = 0f,
                        exportStageLabel = "",
                        errorMessage = "Insufficient storage (${result.availableMb} MB free, ~${result.requiredMb} MB needed). Free space before exporting.",
                    )
                }
            }
            is VideoRenderExportResult.Failure -> {
                _uiState.update {
                    it.copy(
                        isExporting = false,
                        exportProgress = 0f,
                        exportStageLabel = "",
                        errorMessage = "Export failed: ${result.reason}",
                    )
                }
            }
        }
    }

    private fun handleExportResult(result: VideoTrimExportResult, destinationLabel: String) {
        when (result) {
            is VideoTrimExportResult.Success -> {
                _uiState.update {
                    it.copy(
                        isExporting = false,
                        exportProgress = 1f,
                        exportStageLabel = "",
                        lastExportSuccess = result,
                        statusMessage = "Saved '${result.outputDisplayName}' (${VideoTrimMath.formatTrimTimestamp(result.outputDurationMs)}) to $destinationLabel.",
                    )
                }
            }
            is VideoTrimExportResult.InsufficientStorage -> {
                _uiState.update {
                    it.copy(
                        isExporting = false,
                        exportProgress = 0f,
                        exportStageLabel = "",
                        errorMessage = "Insufficient storage (${result.availableMb} MB free, ~${result.requiredMb} MB needed). Clear cache or free space.",
                    )
                }
            }
            is VideoTrimExportResult.Failure -> {
                _uiState.update {
                    it.copy(
                        isExporting = false,
                        exportProgress = 0f,
                        exportStageLabel = "",
                        errorMessage = "Export failed: ${result.reason}",
                    )
                }
            }
        }
    }

    private fun persistTimelineIfProjectOpen() {
        val projectId = initialProjectId ?: return
        val state = _uiState.value
        val project = state.activeProject ?: return
        viewModelScope.launch {
            val timelineState = VideoTimelineState(
                segments = state.segments,
                selectedSegmentId = state.selectedSegmentId,
                playheadPositionMs = state.timelinePositionMs,
            )
            projectRepository.saveProjectManifest(
                projectId = projectId,
                manifest = project.manifest.copy(videoTimelineState = timelineState),
                openedInMode = state.settings.editingMode,
                isAutosave = true,
            )
        }
    }

    private fun nextSeekRequest(segmentId: String, sourceUri: String, sourcePositionMs: Long): VideoSeekRequest {
        seekCounter += 1L
        return VideoSeekRequest(
            id = seekCounter,
            segmentId = segmentId,
            sourceUri = sourceUri,
            sourcePositionMs = sourcePositionMs,
        )
    }

    // --- 9. LIVE PREVIEW TOOL CATEGORIES, NON-DESTRUCTIVE EDITS & UNDO/REDO ---

    fun selectToolCategory(category: VideoToolCategory) {
        _uiState.update { it.copy(activeToolCategory = category) }
    }

    fun recordUndoCheckpoint() {
        pushUndoSnapshot()
        _uiState.update {
            it.copy(canUndo = undoStack.isNotEmpty(), canRedo = redoStack.isNotEmpty())
        }
    }

    fun undo() {
        if (undoStack.isEmpty()) return
        val currentSnapshot = currentTimelineSnapshot()
        val previous = undoStack.removeLast()
        redoStack.addLast(currentSnapshot)
        trimHistorySize(redoStack)
        applyTimelineSnapshot(previous, status = "Undid last edit.")
    }

    fun redo() {
        if (redoStack.isEmpty()) return
        val currentSnapshot = currentTimelineSnapshot()
        val next = redoStack.removeLast()
        undoStack.addLast(currentSnapshot)
        trimHistorySize(undoStack)
        applyTimelineSnapshot(next, status = "Redid edit.")
    }

    fun updateSelectedEdits(
        recordUndo: Boolean = true,
        transform: (VideoClipEdits) -> VideoClipEdits,
    ) {
        val state = _uiState.value
        val target = state.selectedSegment ?: return
        val nextEdits = transform(target.edits)
        if (nextEdits == target.edits) return
        if (recordUndo) {
            pushUndoSnapshot()
        }
        val updatedSegments = state.segments.map { seg ->
            if (seg.id == target.id) seg.copy(edits = nextEdits) else seg
        }
        _uiState.update {
            it.copy(
                segments = updatedSegments,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
                errorMessage = null,
            )
        }
        persistTimelineIfProjectOpen()
    }

    fun setAspectRatio(preset: VideoAspectRatioPreset) {
        updateSelectedEdits(recordUndo = true) { it.copy(aspectRatio = preset) }
    }

    fun rotateSelectedClip90() {
        updateSelectedEdits(recordUndo = true) {
            it.copy(rotationDegrees = VideoClipEdits.normalizedRotation(it.rotationDegrees + 90))
        }
    }

    fun toggleFlipHorizontal() {
        updateSelectedEdits(recordUndo = true) { it.copy(flipHorizontal = !it.flipHorizontal) }
    }

    fun toggleFlipVertical() {
        updateSelectedEdits(recordUndo = true) { it.copy(flipVertical = !it.flipVertical) }
    }

    fun resetSelectedTransform() {
        updateSelectedEdits(recordUndo = true) { VideoEditMath.resetTransform(it) }
    }

    fun setFilterPreset(preset: VideoFilterPreset) {
        updateSelectedEdits(recordUndo = true) { it.copy(filterPreset = preset) }
    }

    fun resetSelectedColor() {
        updateSelectedEdits(recordUndo = true) { VideoEditMath.resetColor(it) }
    }

    fun setPlaybackSpeed(speed: Float, recordUndo: Boolean = false) {
        val clamped = speed.coerceIn(0.25f, 2.5f)
        updateSelectedEdits(recordUndo = recordUndo) { it.copy(speed = clamped) }
    }

    fun toggleSelectedMute() {
        updateSelectedEdits(recordUndo = true) { it.copy(isMuted = !it.isMuted) }
    }

    fun resetSelectedAudio() {
        updateSelectedEdits(recordUndo = true) { VideoEditMath.resetAudio(it) }
    }

    fun addTextOverlay(overlay: VideoTextOverlay) {
        val clean = overlay.copy(text = overlay.text.trim())
        if (clean.text.isEmpty()) return
        updateSelectedEdits(recordUndo = true) { it.copy(textOverlays = it.textOverlays + clean) }
    }

    fun updateTextOverlay(overlay: VideoTextOverlay, recordUndo: Boolean = false) {
        updateSelectedEdits(recordUndo = recordUndo) { current ->
            current.copy(
                textOverlays = current.textOverlays.map { existing ->
                    if (existing.id == overlay.id) overlay else existing
                },
            )
        }
    }

    fun deleteTextOverlay(overlayId: String) {
        updateSelectedEdits(recordUndo = true) { current ->
            current.copy(textOverlays = current.textOverlays.filterNot { it.id == overlayId })
        }
    }

    fun updateWatermark(config: VideoWatermarkConfig, recordUndo: Boolean = false) {
        updateSelectedEdits(recordUndo = recordUndo) { it.copy(watermark = config) }
    }

    private fun currentTimelineSnapshot(): VideoTimelineState {
        val state = _uiState.value
        return VideoTimelineState(
            segments = state.segments,
            selectedSegmentId = state.selectedSegmentId,
            playheadPositionMs = state.timelinePositionMs,
        )
    }

    private fun pushUndoSnapshot() {
        undoStack.addLast(currentTimelineSnapshot())
        trimHistorySize(undoStack)
        redoStack.clear()
    }

    private fun trimHistorySize(stack: ArrayDeque<VideoTimelineState>) {
        while (stack.size > maxHistoryEntries) {
            stack.removeFirst()
        }
    }

    private fun applyTimelineSnapshot(snapshot: VideoTimelineState, status: String) {
        val total = VideoTimelineMath.totalDurationMs(snapshot.segments)
        val clampedPos = snapshot.playheadPositionMs.coerceIn(0L, total)
        val mapping = VideoTimelineMath.locateAtTimelinePosition(snapshot.segments, clampedPos)
        val validSelectedId = snapshot.selectedSegmentId
            ?.takeIf { id -> snapshot.segments.any { it.id == id } }
            ?: mapping?.segment?.id
        _uiState.update {
            it.copy(
                segments = snapshot.segments,
                selectedSegmentId = validSelectedId,
                timelinePositionMs = clampedPos,
                isPlaying = false,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
                pendingSeekRequest = mapping?.let { m ->
                    nextSeekRequest(m.segment.id, m.segment.sourceUri, m.sourcePositionMs)
                },
                statusMessage = status,
                errorMessage = null,
            )
        }
        persistTimelineIfProjectOpen()
    }

    fun clearFeedback() {
        _uiState.update { it.copy(statusMessage = null, errorMessage = null) }
    }

    fun clearLastExportSuccess() {
        _uiState.update { it.copy(lastExportSuccess = null) }
    }

    override fun onCleared() {
        super.onCleared()
        exportJob?.cancel()
    }
}
