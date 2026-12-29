package com.example.ui.video

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.preferences.StudioPreferencesRepository
import com.example.data.local.preferences.StudioSettings
import com.example.data.repository.MediaLibraryRepository
import com.example.data.repository.ProjectRepository
import com.example.data.video.VideoLoadResult
import com.example.data.video.VideoMetadata
import com.example.data.video.VideoTrimEngine
import com.example.data.video.VideoTrimExportResult
import com.example.domain.model.MediaAsset
import com.example.domain.model.MediaType
import com.example.domain.model.StudioProject
import com.example.domain.video.VideoTrimMath
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class VideoTrimUiState(
    val activeProject: StudioProject? = null,
    val settings: StudioSettings = StudioSettings(),
    val libraryVideos: List<MediaAsset> = emptyList(),
    val metadata: VideoMetadata? = null,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = 0L,
    val currentPositionMs: Long = 0L,
    val isPlaying: Boolean = false,
    val isLoadingVideo: Boolean = false,
    val isExporting: Boolean = false,
    val exportProgress: Float = 0f,
    val exportStageLabel: String = "",
    val errorMessage: String? = null,
    val statusMessage: String? = null,
    val lastExportSuccess: VideoTrimExportResult.Success? = null,
) {
    val selectedDurationMs: Long
        get() = (trimEndMs - trimStartMs).coerceAtLeast(0L)

    val hasVideo: Boolean
        get() = metadata != null && metadata.durationMs > 0L

    val hasTrimChanged: Boolean
        get() = metadata != null && (trimStartMs > 0L || trimEndMs < metadata.durationMs)
}

class VideoTrimViewModel(
    private val context: Context,
    private val projectRepository: ProjectRepository,
    private val mediaLibraryRepository: MediaLibraryRepository,
    private val preferencesRepository: StudioPreferencesRepository,
    private val videoTrimEngine: VideoTrimEngine,
    private val initialProjectId: String?,
) : ViewModel() {

    private val _uiState = MutableStateFlow(VideoTrimUiState())
    val uiState: StateFlow<VideoTrimUiState> = _uiState.asStateFlow()

    private var exportJob: Job? = null
    private var loadedProjectVideoOnce = false

    init {
        viewModelScope.launch {
            preferencesRepository.settingsFlow.collectLatest { settings ->
                _uiState.update { it.copy(settings = settings) }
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
                    if (project != null && !loadedProjectVideoOnce && _uiState.value.metadata == null) {
                        loadedProjectVideoOnce = true
                        val linkedVideo = projectRepository.observeLinkedAssets(initialProjectId)
                            .first()
                            .firstOrNull { it.mediaType == MediaType.VIDEO }
                        if (linkedVideo != null) {
                            selectLibraryVideo(linkedVideo)
                        }
                    }
                }
            }
        }
    }

    fun selectVideo(uri: Uri) {
        exportJob?.cancel()
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
        loadVideoUri(uri)
    }

    fun selectLibraryVideo(asset: MediaAsset) {
        exportJob?.cancel()
        val uri = runCatching { Uri.parse(asset.effectiveUriString) }.getOrNull()
        if (uri == null) {
            _uiState.update {
                it.copy(errorMessage = "Could not open linked video '${asset.displayName}'.")
            }
            return
        }
        loadVideoUri(uri)
    }

    private fun loadVideoUri(uri: Uri) {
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
                    val meta = result.metadata
                    val clamped = VideoTrimMath.clampTrimRange(
                        startMs = 0L,
                        endMs = meta.durationMs,
                        totalDurationMs = meta.durationMs,
                    )
                    _uiState.update {
                        it.copy(
                            metadata = meta,
                            trimStartMs = clamped.startMs,
                            trimEndMs = clamped.endMs,
                            currentPositionMs = clamped.startMs,
                            isPlaying = false,
                            isLoadingVideo = false,
                            statusMessage = "Loaded '${meta.displayName}' (${meta.resolutionLabel}, ${VideoTrimMath.formatTrimTimestamp(meta.durationMs)}).",
                        )
                    }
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

    fun updateTrimRange(startMs: Long, endMs: Long) {
        val total = _uiState.value.metadata?.durationMs ?: return
        val clamped = VideoTrimMath.clampTrimRange(
            startMs = startMs,
            endMs = endMs,
            totalDurationMs = total,
        )
        _uiState.update {
            it.copy(
                trimStartMs = clamped.startMs,
                trimEndMs = clamped.endMs,
                currentPositionMs = it.currentPositionMs.coerceIn(clamped.startMs, clamped.endMs),
            )
        }
    }

    fun nudgeTrimStart(deltaMs: Long) {
        val state = _uiState.value
        val total = state.metadata?.durationMs ?: return
        val maxStart = (state.trimEndMs - VideoTrimMath.MIN_TRIM_DURATION_MS).coerceAtLeast(0L)
        val nextStart = (state.trimStartMs + deltaMs).coerceIn(0L, maxStart)
        val clamped = VideoTrimMath.clampTrimRange(nextStart, state.trimEndMs, total)
        _uiState.update {
            it.copy(
                trimStartMs = clamped.startMs,
                trimEndMs = clamped.endMs,
                currentPositionMs = clamped.startMs,
            )
        }
    }

    fun nudgeTrimEnd(deltaMs: Long) {
        val state = _uiState.value
        val total = state.metadata?.durationMs ?: return
        val minEnd = (state.trimStartMs + VideoTrimMath.MIN_TRIM_DURATION_MS).coerceAtMost(total)
        val nextEnd = (state.trimEndMs + deltaMs).coerceIn(minEnd, total)
        val clamped = VideoTrimMath.clampTrimRange(state.trimStartMs, nextEnd, total)
        _uiState.update {
            it.copy(
                trimStartMs = clamped.startMs,
                trimEndMs = clamped.endMs,
                currentPositionMs = clamped.endMs,
            )
        }
    }

    fun setTrimStartToCurrent() {
        val state = _uiState.value
        updateTrimRange(startMs = state.currentPositionMs, endMs = state.trimEndMs)
    }

    fun setTrimEndToCurrent() {
        val state = _uiState.value
        updateTrimRange(startMs = state.trimStartMs, endMs = state.currentPositionMs)
    }

    fun resetTrimRange() {
        val total = _uiState.value.metadata?.durationMs ?: return
        updateTrimRange(startMs = 0L, endMs = total)
        _uiState.update {
            it.copy(
                currentPositionMs = 0L,
                statusMessage = "Trim range reset to full video.",
            )
        }
    }

    fun updatePlaybackPosition(positionMs: Long) {
        val total = _uiState.value.metadata?.durationMs ?: return
        _uiState.update { it.copy(currentPositionMs = positionMs.coerceIn(0L, total)) }
    }

    fun setPlaying(playing: Boolean) {
        _uiState.update { it.copy(isPlaying = playing) }
    }

    fun exportToGallery(outputBaseName: String) {
        val state = _uiState.value
        val meta = state.metadata ?: return
        if (state.isExporting) return

        val sourceUri = runCatching { Uri.parse(meta.uriString) }.getOrNull() ?: return
        val clamped = VideoTrimMath.clampTrimRange(state.trimStartMs, state.trimEndMs, meta.durationMs)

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
                val result = videoTrimEngine.trimAndExportToMediaStore(
                    sourceUri = sourceUri,
                    startMs = clamped.startMs,
                    endMs = clamped.endMs,
                    rotationDegrees = meta.rotationDegrees,
                    outputBaseName = outputBaseName,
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
        val meta = state.metadata ?: return
        if (state.isExporting) return

        val sourceUri = runCatching { Uri.parse(meta.uriString) }.getOrNull() ?: return
        val clamped = VideoTrimMath.clampTrimRange(state.trimStartMs, state.trimEndMs, meta.durationMs)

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
                val result = videoTrimEngine.trimAndExportToDocumentUri(
                    sourceUri = sourceUri,
                    targetUri = targetUri,
                    displayName = displayName,
                    startMs = clamped.startMs,
                    endMs = clamped.endMs,
                    rotationDegrees = meta.rotationDegrees,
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
