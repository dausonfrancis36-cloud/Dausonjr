package com.example.ui.photo

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.capabilities.AndroidDeviceCapabilityDetector
import com.example.data.local.preferences.StudioPreferencesRepository
import com.example.data.local.preferences.StudioSettings
import com.example.data.photo.PhotoCollageRenderer
import com.example.data.photo.PhotoDecodeResult
import com.example.data.photo.PhotoExportResult
import com.example.data.photo.PhotoProcessingEngine
import com.example.data.repository.MediaImportResult
import com.example.data.repository.MediaLibraryRepository
import com.example.data.repository.ProjectRepository
import com.example.domain.capabilities.FeatureAccessState
import com.example.domain.capabilities.FeatureGate
import com.example.domain.model.CollageLayout
import com.example.domain.model.CollageSlot
import com.example.domain.model.CropAspectPreset
import com.example.domain.model.DeviceCapabilities
import com.example.domain.model.HslChannelAdjustment
import com.example.domain.model.HslColorChannel
import com.example.domain.model.MediaAsset
import com.example.domain.model.MediaType
import com.example.domain.model.NormalizedCropRect
import com.example.domain.model.PerformanceTier
import com.example.domain.model.PhotoBlurMode
import com.example.domain.model.PhotoBlurState
import com.example.domain.model.PhotoBlurStroke
import com.example.domain.model.PhotoBrushStroke
import com.example.domain.model.PhotoCollageState
import com.example.domain.model.PhotoCreativeDefaults
import com.example.domain.model.PhotoEditState
import com.example.domain.model.PhotoExportFormat
import com.example.domain.model.PhotoFilterPreset
import com.example.domain.model.PhotoFontFamily
import com.example.domain.model.PhotoFramePreset
import com.example.domain.model.PhotoGraphicKind
import com.example.domain.model.PhotoGraphicOverlay
import com.example.domain.model.PhotoOverlayDefaults
import com.example.domain.model.PhotoRetouchDefaults
import com.example.domain.model.PhotoShapeType
import com.example.domain.model.PhotoStickerPreset
import com.example.domain.model.PhotoTextAlign
import com.example.domain.model.PhotoTextOverlay
import com.example.domain.model.PhotoWatermarkPosition
import com.example.domain.model.PhotoWatermarkState
import com.example.domain.model.PhotoWatermarkType
import com.example.domain.model.ProjectStatus
import com.example.domain.model.RedEyeCorrection
import com.example.domain.model.StudioProject
import com.example.domain.model.StudioType
import com.example.domain.photo.PhotoColorMath
import com.example.domain.photo.PhotoEditHistory
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.abs
import kotlin.math.roundToInt

enum class PhotoToolTab(val label: String) {
    CROP("Crop & Rotate"),
    ADJUST("Adjust"),
    FILTERS("Filters"),
    RED_EYE("Red-Eye"),
    BLUR("Blur"),
    TEXT("Text"),
    FRAME("Frame"),
    STICKERS("Stickers"),
    DRAW("Draw"),
    WATERMARK("Watermark"),
    COLLAGE("Collage"),
    RESIZE("Resize"),
}

data class PhotoEditorUiState(
    val activeProject: StudioProject? = null,
    val settings: StudioSettings = StudioSettings(),
    val capabilities: DeviceCapabilities? = null,
    val libraryPhotos: List<MediaAsset> = emptyList(),
    val editState: PhotoEditState = PhotoEditState(),
    val activeTab: PhotoToolTab = PhotoToolTab.ADJUST,
    val selectedHslChannel: HslColorChannel = HslColorChannel.RED,
    val selectedTextId: String? = null,
    val selectedGraphicId: String? = null,
    val redEyeRadiusFraction: Float = PhotoRetouchDefaults.DEFAULT_RED_EYE_RADIUS,
    val redEyeStrength: Float = PhotoRetouchDefaults.DEFAULT_RED_EYE_STRENGTH,
    val blurBrushSizeFraction: Float = PhotoRetouchDefaults.DEFAULT_BLUR_BRUSH_SIZE,
    val blurIsEraser: Boolean = false,
    val brushColorArgb: Long = 0xFFEF4444L,
    val brushSizeFraction: Float = 0.015f,
    val brushOpacity: Float = 1f,
    val brushIsEraser: Boolean = false,
    val watermarkPreviewRevision: Int = 0,
    val hasSavedWatermarkPreset: Boolean = false,
    val collageState: PhotoCollageState = PhotoCollageState(),
    val collagePreviewRevision: Int = 0,
    val selectedCollageSlotId: String? = null,
    val isLoadingCollage: Boolean = false,
    val isExportingCollage: Boolean = false,
    val previewBitmap: ImageBitmap? = null,
    val previewWidth: Int = 0,
    val previewHeight: Int = 0,
    val outputWidth: Int = 0,
    val outputHeight: Int = 0,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val undoCount: Int = 0,
    val redoCount: Int = 0,
    val isPreviewingOriginal: Boolean = false,
    val isLoadingImage: Boolean = false,
    val isSourceMissing: Boolean = false,
    val isExporting: Boolean = false,
    val exportProgress: Float = 0f,
    val exportStageLabel: String = "",
    val hasUnsavedChanges: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val lastExportSuccess: PhotoExportResult.Success? = null,
    val featureAccessList: List<FeatureAccessState> = emptyList(),
)

class PhotoEditorViewModel(
    private val projectRepository: ProjectRepository,
    private val mediaLibraryRepository: MediaLibraryRepository,
    private val preferencesRepository: StudioPreferencesRepository,
    private val capabilityDetector: AndroidDeviceCapabilityDetector,
    private val photoEngine: PhotoProcessingEngine,
    private val initialProjectId: String?,
    private val collageRenderer: PhotoCollageRenderer? = null,
) : ViewModel() {

    private val history = PhotoEditHistory()
    private val _uiState = MutableStateFlow(PhotoEditorUiState())
    val uiState: StateFlow<PhotoEditorUiState> = _uiState.asStateFlow()

    private data class PreviewGeometryKey(
        val baseWidth: Int,
        val baseHeight: Int,
        val cropRect: NormalizedCropRect,
        val rotationQuarterTurns: Int,
        val straightenDegrees: Float,
        val flipHorizontal: Boolean,
        val flipVertical: Boolean,
        val resizeWidth: Int?,
        val resizeHeight: Int?,
        val applyCrop: Boolean,
        val maxRenderDimension: Int,
    )

    private data class PreviewEffectsKey(
        val geometryKey: PreviewGeometryKey,
        val highlights: Float,
        val shadows: Float,
        val sharpness: Float,
        val clarity: Float,
        val filmGrain: Float,
        val filmTexture: Float,
        val hslAdjustments: Map<HslColorChannel, HslChannelAdjustment>,
        val redEyeCorrections: List<RedEyeCorrection>,
        val blur: PhotoBlurState,
    )

    private var basePreviewBitmap: Bitmap? = null
    private var activeRenderedBitmap: Bitmap? = null
    private var activeRenderedImageBitmap: ImageBitmap? = null
    private var renderedGeometryKey: PreviewGeometryKey? = null
    private var effectBufferA: Bitmap? = null
    private var effectImageA: ImageBitmap? = null
    private var effectBufferB: Bitmap? = null
    private var effectImageB: ImageBitmap? = null
    private var useEffectSlotA: Boolean = true
    private var renderedEffectsKey: PreviewEffectsKey? = null
    private var activeEffectImageBitmap: ImageBitmap? = null
    private var retiredBitmap: Bitmap? = null
    private var renderJob: Job? = null
    private var watermarkDecodeJob: Job? = null
    private var collageDecodeJob: Job? = null
    private var watermarkRawBitmap: Bitmap? = null
    private var watermarkLoadedUri: String? = null
    private var savedWatermarkJson: String? = null
    private val collageRawBitmaps = mutableMapOf<String, Bitmap>()
    private val watermarkJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private var projectIdToLoad: String? = initialProjectId
    private var loadedSourceKey: String? = null

    init {
        viewModelScope.launch {
            val caps = capabilityDetector.inspectCapabilities()
            _uiState.update { it.copy(capabilities = caps) }
        }
        viewModelScope.launch {
            preferencesRepository.settingsFlow.collectLatest { settings ->
                val accessList = FeatureGate.accessMatrixForStudio(StudioType.PHOTO, settings.editingMode)
                _uiState.update {
                    it.copy(
                        settings = settings,
                        featureAccessList = accessList,
                    )
                }
            }
        }
        viewModelScope.launch {
            preferencesRepository.savedWatermarkJsonFlow.collectLatest { json ->
                savedWatermarkJson = json
                _uiState.update { it.copy(hasSavedWatermarkPreset = !json.isNullOrBlank()) }
            }
        }
        viewModelScope.launch {
            mediaLibraryRepository.observeAssetsByType(MediaType.PHOTO).collectLatest { photos ->
                _uiState.update { it.copy(libraryPhotos = photos) }
            }
        }
        if (initialProjectId != null) {
            observeProjectSession(initialProjectId)
        }
    }

    fun getWatermarkRawBitmap(): Bitmap? =
        watermarkRawBitmap?.takeIf { !it.isRecycled }

    fun getCollageSlotRawBitmaps(): Map<String, Bitmap> =
        collageRawBitmaps.filterValues { !it.isRecycled }

    fun getCollageRenderer(): PhotoCollageRenderer? = collageRenderer

    private fun observeProjectSession(projectId: String) {
        projectIdToLoad = projectId
        viewModelScope.launch {
            projectRepository.observeProject(projectId).collectLatest { project ->
                if (project == null) return@collectLatest
                _uiState.update { it.copy(activeProject = project) }

                val savedPhotoState = project.manifest.photoState
                val savedUri = savedPhotoState?.sourceUri
                if (savedUri != null) {
                    val linkedAsset = savedPhotoState.sourceAssetId?.let {
                        mediaLibraryRepository.getAssetById(it)
                    }
                    val preferredUri = linkedAsset?.effectiveUriString ?: savedUri
                    val fallbackUri = linkedAsset?.sourceUri?.takeIf { it != preferredUri }
                        ?: savedUri.takeIf { it != preferredUri }
                    val sessionKey = "${project.id}|$preferredUri"
                    if (loadedSourceKey != sessionKey) {
                        loadedSourceKey = sessionKey
                        loadPhotoFromState(
                            state = savedPhotoState.copy(sourceUri = preferredUri),
                            fallbackUriString = fallbackUri,
                        )
                    }
                } else {
                    val linkedPhoto = projectRepository.observeLinkedAssets(projectId).first()
                        .firstOrNull { it.mediaType == MediaType.PHOTO }
                    if (linkedPhoto != null) {
                        val sessionKey = "${project.id}|${linkedPhoto.effectiveUriString}"
                        if (loadedSourceKey != sessionKey) {
                            loadedSourceKey = sessionKey
                            loadAssetIntoEditor(linkedPhoto)
                        }
                    }
                }
            }
        }
    }

    fun selectTab(tab: PhotoToolTab) {
        if (_uiState.value.activeTab == tab) return
        _uiState.update { it.copy(activeTab = tab) }
        scheduleRender()
    }

    fun importPhotoFromPicker(uri: Uri) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoadingImage = true,
                    isSourceMissing = false,
                    errorMessage = null,
                    statusMessage = null,
                )
            }
            when (val importResult = mediaLibraryRepository.importMediaUriSafe(uri, MediaType.PHOTO)) {
                is MediaImportResult.Success -> {
                    openOrCreateProjectForAsset(importResult.asset)
                }
                is MediaImportResult.UnsupportedType -> {
                    _uiState.update {
                        it.copy(
                            isLoadingImage = false,
                            errorMessage = "Unsupported image format (${importResult.detectedMime}). Supported formats: JPEG, PNG, WebP.",
                        )
                    }
                }
                is MediaImportResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isLoadingImage = false,
                            errorMessage = "Import failed: ${importResult.message}",
                        )
                    }
                }
            }
        }
    }

    /**
     * Relinks a missing or revoked photo source while keeping all non-destructive adjustments intact.
     */
    fun relinkMissingSource(uri: Uri) {
        viewModelScope.launch {
            val currentState = _uiState.value.editState
            _uiState.update { it.copy(isLoadingImage = true, errorMessage = null, statusMessage = null) }

            val existingAssetId = currentState.sourceAssetId
            val result = if (existingAssetId != null && mediaLibraryRepository.getAssetById(existingAssetId) != null) {
                mediaLibraryRepository.relinkAssetSafe(existingAssetId, uri)
            } else {
                mediaLibraryRepository.importMediaUriSafe(uri, MediaType.PHOTO)
            }

            when (result) {
                is MediaImportResult.Success -> {
                    val asset = result.asset
                    _uiState.value.activeProject?.let { project ->
                        projectRepository.linkAssetToProject(project.id, asset)
                        loadedSourceKey = "${project.id}|${asset.effectiveUriString}"
                    }
                    val preservedState = currentState.copy(
                        sourceAssetId = asset.id,
                        sourceUri = asset.effectiveUriString,
                        sourceDisplayName = asset.displayName,
                        sourceWidth = asset.width.takeIf { it > 0 } ?: currentState.sourceWidth,
                        sourceHeight = asset.height.takeIf { it > 0 } ?: currentState.sourceHeight,
                    )
                    loadPhotoFromState(
                        state = preservedState,
                        fallbackUriString = asset.sourceUri.takeIf { it != asset.effectiveUriString },
                    )
                    maybeAutosave()
                }
                is MediaImportResult.UnsupportedType -> {
                    _uiState.update {
                        it.copy(
                            isLoadingImage = false,
                            errorMessage = "Unsupported image format (${result.detectedMime}). Supported formats: JPEG, PNG, WebP.",
                        )
                    }
                }
                is MediaImportResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isLoadingImage = false,
                            errorMessage = "Relink failed: ${result.message}",
                        )
                    }
                }
            }
        }
    }

    fun onImportCancelled() {
        _uiState.update { it.copy(statusMessage = "Photo selection cancelled.") }
    }

    fun loadExistingLibraryPhoto(asset: MediaAsset) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoadingImage = true,
                    isSourceMissing = false,
                    errorMessage = null,
                    statusMessage = null,
                )
            }
            openOrCreateProjectForAsset(asset)
        }
    }

    private suspend fun openOrCreateProjectForAsset(asset: MediaAsset) {
        var project = _uiState.value.activeProject
        if (project == null) {
            val cleanTitle = asset.displayName.substringBeforeLast('.').ifBlank { "Photo Edit" }
            project = projectRepository.createProject(
                name = cleanTitle,
                studioType = StudioType.PHOTO,
                currentMode = _uiState.value.settings.editingMode,
                targetWidth = asset.width.takeIf { it > 0 } ?: 1920,
                targetHeight = asset.height.takeIf { it > 0 } ?: 1080,
                targetFps = 0,
                useProxyMedia = _uiState.value.settings.proxyEditingEnabled,
            )
            projectRepository.linkAssetToProject(project.id, asset)
            loadedSourceKey = "${project.id}|${asset.effectiveUriString}"
            _uiState.update { it.copy(activeProject = project) }
            observeProjectSession(project.id)
        } else {
            projectRepository.linkAssetToProject(project.id, asset)
            loadedSourceKey = "${project.id}|${asset.effectiveUriString}"
        }
        loadAssetIntoEditor(asset)
    }

    private suspend fun loadAssetIntoEditor(asset: MediaAsset) {
        val initialState = PhotoEditState(
            sourceAssetId = asset.id,
            sourceUri = asset.effectiveUriString,
            sourceDisplayName = asset.displayName,
            sourceWidth = asset.width,
            sourceHeight = asset.height,
        )
        loadPhotoFromState(
            state = initialState,
            fallbackUriString = asset.sourceUri.takeIf { it != asset.effectiveUriString },
        )
    }

    private suspend fun loadPhotoFromState(
        state: PhotoEditState,
        fallbackUriString: String? = null,
    ) {
        val sourceUri = state.sourceUri ?: return
        _uiState.update { it.copy(isLoadingImage = true, isSourceMissing = false, errorMessage = null) }

        val maxPreview = preferredMaxPreviewDimension()
        when (val decodeResult = photoEngine.loadPreviewBitmap(sourceUri, maxPreview, fallbackUriString)) {
            is PhotoDecodeResult.Success -> {
                renderJob?.cancel()
                val oldBase = basePreviewBitmap
                val oldRendered = activeRenderedBitmap
                val newBase = decodeResult.previewBitmap
                val newBaseImage = newBase.asImageBitmap()
                basePreviewBitmap = newBase
                activeRenderedBitmap = null
                activeRenderedImageBitmap = null
                renderedGeometryKey = null
                renderedEffectsKey = null
                activeEffectImageBitmap = null

                val hydratedState = state.copy(
                    sourceUri = decodeResult.resolvedUriString,
                    sourceWidth = decodeResult.orientedSourceWidth,
                    sourceHeight = decodeResult.orientedSourceHeight,
                )
                history.resetWithSource(hydratedState)
                syncStateFromHistory(hasUnsaved = false)
                _uiState.update {
                    it.copy(
                        previewBitmap = newBaseImage,
                        previewWidth = newBase.width,
                        previewHeight = newBase.height,
                        isLoadingImage = false,
                        isSourceMissing = false,
                        isPreviewingOriginal = false,
                        statusMessage = "Loaded '${hydratedState.sourceDisplayName}' (${decodeResult.orientedSourceWidth}×${decodeResult.orientedSourceHeight}). Original file untouched.",
                    )
                }
                if (oldRendered !== oldBase) {
                    retireBitmap(oldRendered)
                }
                retireBitmap(oldBase)
                scheduleRender()
            }
            is PhotoDecodeResult.UnsupportedFormat -> {
                _uiState.update {
                    it.copy(
                        isLoadingImage = false,
                        isSourceMissing = false,
                        editState = state,
                        errorMessage = "Unsupported image format (${decodeResult.mimeType}). Use JPEG, PNG, or WebP.",
                    )
                }
            }
            is PhotoDecodeResult.InvalidImage -> {
                _uiState.update {
                    it.copy(
                        isLoadingImage = false,
                        isSourceMissing = decodeResult.isMissingOrRevoked,
                        editState = state,
                        errorMessage = "Invalid or unreadable image: ${decodeResult.reason}",
                    )
                }
            }
        }
    }

    // --- Crop, Rotate & Resize Controls ---

    fun selectCropAspectPreset(preset: CropAspectPreset) {
        val current = _uiState.value.editState
        val (orientedW, orientedH) = PhotoColorMath.computeOrientedDimensions(
            sourceWidth = current.sourceWidth,
            sourceHeight = current.sourceHeight,
            rotationQuarterTurns = current.rotationQuarterTurns,
        )
        val rect = PhotoColorMath.applyAspectPresetCrop(preset, orientedW, orientedH)
        commitNewState(current.copy(cropRect = rect))
    }

    fun updateCropLive(cropRect: NormalizedCropRect) {
        val clamped = PhotoColorMath.clampCropRect(
            left = cropRect.left,
            top = cropRect.top,
            right = cropRect.right,
            bottom = cropRect.bottom,
            aspectPreset = cropRect.aspectPreset,
        )
        updateDraftState(_uiState.value.editState.copy(cropRect = clamped))
    }

    fun resetCrop() {
        val current = _uiState.value.editState
        commitNewState(
            current.copy(
                cropRect = NormalizedCropRect(),
                rotationQuarterTurns = 0,
                straightenDegrees = 0f,
                flipHorizontal = false,
                flipVertical = false,
            )
        )
    }

    fun rotateLeft90() {
        val current = _uiState.value.editState
        val nextTurns = ((current.rotationQuarterTurns - 1) % 4 + 4) % 4
        commitNewState(current.copy(rotationQuarterTurns = nextTurns))
    }

    fun rotateRight90() {
        val current = _uiState.value.editState
        val nextTurns = (current.rotationQuarterTurns + 1) % 4
        commitNewState(current.copy(rotationQuarterTurns = nextTurns))
    }

    fun toggleFlipHorizontal() {
        val current = _uiState.value.editState
        commitNewState(current.copy(flipHorizontal = !current.flipHorizontal))
    }

    fun toggleFlipVertical() {
        val current = _uiState.value.editState
        commitNewState(current.copy(flipVertical = !current.flipVertical))
    }

    fun updateStraightenLive(degrees: Float) {
        updateDraftState(_uiState.value.editState.copy(straightenDegrees = degrees.coerceIn(-45f, 45f)))
    }

    fun applyResizeScalePercent(percent: Int) {
        val current = _uiState.value.editState
        val (croppedW, croppedH) = PhotoColorMath.computeCroppedDimensions(
            sourceWidth = current.sourceWidth,
            sourceHeight = current.sourceHeight,
            state = current,
        )
        if (croppedW <= 0 || croppedH <= 0) return
        if (percent >= 100) {
            commitNewState(current.copy(resizeWidth = null, resizeHeight = null))
        } else {
            val scale = percent.coerceIn(10, 100) / 100f
            val newW = (croppedW * scale).roundToInt().coerceAtLeast(16)
            val newH = (croppedH * scale).roundToInt().coerceAtLeast(16)
            commitNewState(current.copy(resizeWidth = newW, resizeHeight = newH))
        }
    }

    fun applyResizeMaxEdge(maxEdgePx: Int) {
        val current = _uiState.value.editState
        val (croppedW, croppedH) = PhotoColorMath.computeCroppedDimensions(
            sourceWidth = current.sourceWidth,
            sourceHeight = current.sourceHeight,
            state = current,
        )
        if (croppedW <= 0 || croppedH <= 0) return
        val largest = maxOf(croppedW, croppedH)
        if (largest <= maxEdgePx) {
            commitNewState(current.copy(resizeWidth = null, resizeHeight = null))
            return
        }
        val ratio = maxEdgePx.toFloat() / largest.toFloat()
        val targetW = (croppedW * ratio).roundToInt().coerceAtLeast(16)
        val targetH = (croppedH * ratio).roundToInt().coerceAtLeast(16)
        commitNewState(current.copy(resizeWidth = targetW, resizeHeight = targetH))
    }

    fun applyCustomResize(width: Int?, height: Int?, lockAspect: Boolean) {
        val current = _uiState.value.editState
        val (croppedW, croppedH) = PhotoColorMath.computeCroppedDimensions(
            sourceWidth = current.sourceWidth,
            sourceHeight = current.sourceHeight,
            state = current,
        )
        if (croppedW <= 0 || croppedH <= 0) return

        val inputError = PhotoColorMath.validateResizeDimensions(
            width = width,
            height = if (lockAspect && width != null && width != current.resizeWidth) null else height,
            maxDimension = PhotoProcessingEngine.MAX_EXPORT_DIMENSION,
        )
        if (inputError != null) {
            _uiState.update { it.copy(errorMessage = inputError) }
            return
        }

        val (finalW, finalH) = if (lockAspect) {
            when {
                width != null && (height == null || width != current.resizeWidth) -> {
                    val proportionalH = (width * (croppedH.toFloat() / croppedW)).roundToInt()
                    width to proportionalH
                }
                height != null -> {
                    val proportionalW = (height * (croppedW.toFloat() / croppedH)).roundToInt()
                    proportionalW to height
                }
                else -> width to height
            }
        } else {
            width to height
        }

        val outputError = PhotoColorMath.validateResizeDimensions(
            width = finalW,
            height = finalH,
            maxDimension = PhotoProcessingEngine.MAX_EXPORT_DIMENSION,
        )
        if (outputError != null) {
            _uiState.update { it.copy(errorMessage = outputError) }
            return
        }

        _uiState.update { it.copy(errorMessage = null) }
        commitNewState(
            current.copy(
                resizeWidth = finalW,
                resizeHeight = finalH,
                resizeLockAspect = lockAspect,
            )
        )
    }

    fun resetResize() {
        val current = _uiState.value.editState
        commitNewState(current.copy(resizeWidth = null, resizeHeight = null))
    }

    // --- Tonal & Color Adjustments ---

    fun updateBrightnessLive(value: Float) {
        updateDraftState(_uiState.value.editState.copy(brightness = value.coerceIn(-1f, 1f)))
    }

    fun resetBrightness() {
        val current = _uiState.value.editState
        if (abs(current.brightness) <= 0.0001f) return
        commitNewState(current.copy(brightness = 0f))
    }

    fun updateContrastLive(value: Float) {
        updateDraftState(_uiState.value.editState.copy(contrast = value.coerceIn(0.2f, 2.0f)))
    }

    fun resetContrast() {
        val current = _uiState.value.editState
        if (abs(current.contrast - 1f) <= 0.0001f) return
        commitNewState(current.copy(contrast = 1f))
    }

    fun updateSaturationLive(value: Float) {
        updateDraftState(_uiState.value.editState.copy(saturation = value.coerceIn(0f, 2.0f)))
    }

    fun resetSaturation() {
        val current = _uiState.value.editState
        if (abs(current.saturation - 1f) <= 0.0001f) return
        commitNewState(current.copy(saturation = 1f))
    }

    fun updateVibranceLive(value: Float) {
        updateDraftState(_uiState.value.editState.copy(vibrance = value.coerceIn(-1f, 1f)))
    }

    fun resetVibrance() {
        val current = _uiState.value.editState
        if (abs(current.vibrance) <= 0.0001f) return
        commitNewState(current.copy(vibrance = 0f))
    }

    fun updateWarmthLive(value: Float) {
        updateDraftState(_uiState.value.editState.copy(warmth = value.coerceIn(-1f, 1f)))
    }

    fun resetWarmth() {
        val current = _uiState.value.editState
        if (abs(current.warmth) <= 0.0001f) return
        commitNewState(current.copy(warmth = 0f))
    }

    fun updateTintLive(value: Float) {
        updateDraftState(_uiState.value.editState.copy(tint = value.coerceIn(-1f, 1f)))
    }

    fun resetTint() {
        val current = _uiState.value.editState
        if (abs(current.tint) <= 0.0001f) return
        commitNewState(current.copy(tint = 0f))
    }

    fun resetColorGrading() {
        val current = _uiState.value.editState
        if (!current.hasColorGradingAdjustments) return
        commitNewState(
            current.copy(
                warmth = 0f,
                tint = 0f,
                saturation = 1f,
                vibrance = 0f,
            )
        )
    }

    // --- Highlights & Shadows ---

    fun updateHighlightsLive(value: Float) {
        updateDraftState(_uiState.value.editState.copy(highlights = value.coerceIn(-1f, 1f)))
    }

    fun resetHighlights() {
        val current = _uiState.value.editState
        if (abs(current.highlights) <= 0.0001f) return
        commitNewState(current.copy(highlights = 0f))
    }

    fun updateShadowsLive(value: Float) {
        updateDraftState(_uiState.value.editState.copy(shadows = value.coerceIn(-1f, 1f)))
    }

    fun resetShadows() {
        val current = _uiState.value.editState
        if (abs(current.shadows) <= 0.0001f) return
        commitNewState(current.copy(shadows = 0f))
    }

    fun resetHighlightsShadows() {
        val current = _uiState.value.editState
        if (!current.hasToneRecoveryAdjustments) return
        commitNewState(current.copy(highlights = 0f, shadows = 0f))
    }

    // --- Sharpness & Clarity ---

    fun updateSharpnessLive(value: Float) {
        updateDraftState(_uiState.value.editState.copy(sharpness = value.coerceIn(0f, 1f)))
    }

    fun resetSharpness() {
        val current = _uiState.value.editState
        if (abs(current.sharpness) <= 0.0001f) return
        commitNewState(current.copy(sharpness = 0f))
    }

    fun updateClarityLive(value: Float) {
        updateDraftState(_uiState.value.editState.copy(clarity = value.coerceIn(-1f, 1f)))
    }

    fun resetClarity() {
        val current = _uiState.value.editState
        if (abs(current.clarity) <= 0.0001f) return
        commitNewState(current.copy(clarity = 0f))
    }

    fun resetSharpnessClarity() {
        val current = _uiState.value.editState
        if (!current.hasDetailAdjustments) return
        commitNewState(current.copy(sharpness = 0f, clarity = 0f))
    }

    // --- Vignette ---

    fun updateVignetteIntensityLive(value: Float) {
        updateDraftState(_uiState.value.editState.copy(vignetteIntensity = value.coerceIn(-1f, 1f)))
    }

    fun resetVignetteIntensity() {
        val current = _uiState.value.editState
        if (abs(current.vignetteIntensity) <= 0.0001f) return
        commitNewState(current.copy(vignetteIntensity = 0f))
    }

    fun updateVignetteSizeLive(value: Float) {
        updateDraftState(_uiState.value.editState.copy(vignetteSize = value.coerceIn(0f, 1f)))
    }

    fun resetVignetteSize() {
        val current = _uiState.value.editState
        if (abs(current.vignetteSize - 0.5f) <= 0.0001f) return
        commitNewState(current.copy(vignetteSize = 0.5f))
    }

    fun updateVignetteSoftnessLive(value: Float) {
        updateDraftState(_uiState.value.editState.copy(vignetteSoftness = value.coerceIn(0.05f, 1f)))
    }

    fun resetVignetteSoftness() {
        val current = _uiState.value.editState
        if (abs(current.vignetteSoftness - 0.6f) <= 0.0001f) return
        commitNewState(current.copy(vignetteSoftness = 0.6f))
    }

    fun resetVignette() {
        val current = _uiState.value.editState
        if (!current.hasVignetteAdjustments) return
        commitNewState(
            current.copy(
                vignetteIntensity = 0f,
                vignetteSize = 0.5f,
                vignetteSoftness = 0.6f,
            )
        )
    }

    // --- Grain & Film Effect ---

    fun updateFilmGrainLive(value: Float) {
        updateDraftState(_uiState.value.editState.copy(filmGrain = value.coerceIn(0f, 1f)))
    }

    fun resetFilmGrain() {
        val current = _uiState.value.editState
        if (current.filmGrain <= 0.0001f) return
        commitNewState(current.copy(filmGrain = 0f))
    }

    fun updateFilmTextureLive(value: Float) {
        updateDraftState(_uiState.value.editState.copy(filmTexture = value.coerceIn(0f, 1f)))
    }

    fun resetFilmTexture() {
        val current = _uiState.value.editState
        if (current.filmTexture <= 0.0001f) return
        commitNewState(current.copy(filmTexture = 0f))
    }

    fun resetGrainAndFilm() {
        val current = _uiState.value.editState
        if (!current.hasFilmEffects) return
        commitNewState(current.copy(filmGrain = 0f, filmTexture = 0f))
    }

    // --- HSL Color Mixer ---

    fun selectHslChannel(channel: HslColorChannel) {
        if (_uiState.value.selectedHslChannel == channel) return
        _uiState.update { it.copy(selectedHslChannel = channel) }
    }

    fun updateHslHueLive(channel: HslColorChannel, value: Float) {
        val current = _uiState.value.editState
        val existing = current.hslAdjustments[channel] ?: HslChannelAdjustment()
        val updated = existing.copy(hue = value.coerceIn(-1f, 1f))
        updateDraftState(current.copy(hslAdjustments = buildUpdatedHslMap(current.hslAdjustments, channel, updated)))
    }

    fun updateHslSaturationLive(channel: HslColorChannel, value: Float) {
        val current = _uiState.value.editState
        val existing = current.hslAdjustments[channel] ?: HslChannelAdjustment()
        val updated = existing.copy(saturation = value.coerceIn(-1f, 1f))
        updateDraftState(current.copy(hslAdjustments = buildUpdatedHslMap(current.hslAdjustments, channel, updated)))
    }

    fun updateHslLuminanceLive(channel: HslColorChannel, value: Float) {
        val current = _uiState.value.editState
        val existing = current.hslAdjustments[channel] ?: HslChannelAdjustment()
        val updated = existing.copy(luminance = value.coerceIn(-1f, 1f))
        updateDraftState(current.copy(hslAdjustments = buildUpdatedHslMap(current.hslAdjustments, channel, updated)))
    }

    fun resetHslHue(channel: HslColorChannel) {
        val current = _uiState.value.editState
        val existing = current.hslAdjustments[channel] ?: return
        if (abs(existing.hue) <= 0.0001f) return
        val updated = existing.copy(hue = 0f)
        commitNewState(current.copy(hslAdjustments = buildUpdatedHslMap(current.hslAdjustments, channel, updated)))
    }

    fun resetHslSaturation(channel: HslColorChannel) {
        val current = _uiState.value.editState
        val existing = current.hslAdjustments[channel] ?: return
        if (abs(existing.saturation) <= 0.0001f) return
        val updated = existing.copy(saturation = 0f)
        commitNewState(current.copy(hslAdjustments = buildUpdatedHslMap(current.hslAdjustments, channel, updated)))
    }

    fun resetHslLuminance(channel: HslColorChannel) {
        val current = _uiState.value.editState
        val existing = current.hslAdjustments[channel] ?: return
        if (abs(existing.luminance) <= 0.0001f) return
        val updated = existing.copy(luminance = 0f)
        commitNewState(current.copy(hslAdjustments = buildUpdatedHslMap(current.hslAdjustments, channel, updated)))
    }

    fun resetHslChannel(channel: HslColorChannel) {
        val current = _uiState.value.editState
        val existing = current.hslAdjustments[channel] ?: return
        if (existing.isNeutral) return
        commitNewState(current.copy(hslAdjustments = current.hslAdjustments - channel))
    }

    fun resetAllHsl() {
        val current = _uiState.value.editState
        if (!current.hasHslAdjustments) return
        commitNewState(current.copy(hslAdjustments = emptyMap()))
    }

    private fun buildUpdatedHslMap(
        existing: Map<HslColorChannel, HslChannelAdjustment>,
        channel: HslColorChannel,
        adjustment: HslChannelAdjustment,
    ): Map<HslColorChannel, HslChannelAdjustment> {
        return if (adjustment.isNeutral) {
            existing - channel
        } else {
            existing + (channel to adjustment)
        }
    }

    // --- Filters ---

    fun selectFilter(preset: PhotoFilterPreset) {
        val current = _uiState.value.editState
        commitNewState(
            current.copy(
                filter = preset,
                filterStrength = if (preset == PhotoFilterPreset.NONE) 1f else current.filterStrength.coerceIn(0.1f, 1f),
            )
        )
    }

    fun resetFilter() {
        val current = _uiState.value.editState
        if (current.filter == PhotoFilterPreset.NONE && abs(current.filterStrength - 1f) <= 0.0001f) return
        commitNewState(current.copy(filter = PhotoFilterPreset.NONE, filterStrength = 1f))
    }

    fun updateFilterStrengthLive(strength: Float) {
        updateDraftState(_uiState.value.editState.copy(filterStrength = strength.coerceIn(0f, 1f)))
    }

    // --- Text & Typography Overlays ---

    fun addTextOverlay(initialText: String = "Your Text") {
        val current = _uiState.value.editState
        val offset = ((current.textOverlays.size % 5) - 2) * 0.04f
        val newOverlay = PhotoTextOverlay(
            id = "txt_${System.nanoTime()}",
            text = initialText.ifBlank { "Your Text" },
            x = PhotoOverlayDefaults.clampNormalizedCoord(0.5f + offset),
            y = PhotoOverlayDefaults.clampNormalizedCoord(0.5f + offset),
        )
        _uiState.update { it.copy(selectedTextId = newOverlay.id, selectedGraphicId = null) }
        commitNewState(current.copy(textOverlays = current.textOverlays + newOverlay))
    }

    fun selectTextOverlay(id: String?) {
        _uiState.update { it.copy(selectedTextId = id, selectedGraphicId = if (id != null) null else it.selectedGraphicId) }
    }

    fun updateSelectedTextContent(text: String) {
        val id = _uiState.value.selectedTextId ?: return
        updateTextOverlayDraft(id) { it.copy(text = text) }
    }

    fun updateSelectedTextFont(fontFamily: PhotoFontFamily) {
        val id = _uiState.value.selectedTextId ?: return
        commitTextOverlayUpdate(id) { it.copy(fontFamily = fontFamily) }
    }

    fun updateSelectedTextSizeLive(sizeSp: Float) {
        val id = _uiState.value.selectedTextId ?: return
        val clamped = sizeSp.coerceIn(PhotoOverlayDefaults.MIN_FONT_SIZE_SP, PhotoOverlayDefaults.MAX_FONT_SIZE_SP)
        updateTextOverlayDraft(id) { it.copy(fontSizeSp = clamped) }
    }

    fun updateSelectedTextColor(colorArgb: Long) {
        val id = _uiState.value.selectedTextId ?: return
        commitTextOverlayUpdate(id) { it.copy(colorArgb = colorArgb) }
    }

    fun updateSelectedTextAlignment(alignment: PhotoTextAlign) {
        val id = _uiState.value.selectedTextId ?: return
        commitTextOverlayUpdate(id) { it.copy(alignment = alignment) }
    }

    fun toggleSelectedTextBold() {
        val id = _uiState.value.selectedTextId ?: return
        commitTextOverlayUpdate(id) { it.copy(bold = !it.bold) }
    }

    fun toggleSelectedTextItalic() {
        val id = _uiState.value.selectedTextId ?: return
        commitTextOverlayUpdate(id) { it.copy(italic = !it.italic) }
    }

    fun updateSelectedTextRotationLive(degrees: Float) {
        val id = _uiState.value.selectedTextId ?: return
        val clamped = PhotoOverlayDefaults.clampRotation(degrees)
        updateTextOverlayDraft(id) { it.copy(rotationDegrees = clamped) }
    }

    fun toggleSelectedTextBackground() {
        val id = _uiState.value.selectedTextId ?: return
        commitTextOverlayUpdate(id) { it.copy(hasBackground = !it.hasBackground) }
    }

    fun updateSelectedTextBackgroundColor(colorArgb: Long) {
        val id = _uiState.value.selectedTextId ?: return
        commitTextOverlayUpdate(id) { it.copy(hasBackground = true, backgroundColorArgb = colorArgb) }
    }

    fun toggleSelectedTextShadow() {
        val id = _uiState.value.selectedTextId ?: return
        commitTextOverlayUpdate(id) { it.copy(hasShadow = !it.hasShadow) }
    }

    fun moveTextOverlayLive(id: String, x: Float, y: Float) {
        updateTextOverlayDraft(id) {
            it.copy(
                x = PhotoOverlayDefaults.clampNormalizedCoord(x),
                y = PhotoOverlayDefaults.clampNormalizedCoord(y),
            )
        }
    }

    fun deleteTextOverlay(id: String) {
        val current = _uiState.value.editState
        val next = current.textOverlays.filterNot { it.id == id }
        if (next.size == current.textOverlays.size) return
        _uiState.update { state ->
            state.copy(selectedTextId = next.lastOrNull()?.id.takeIf { state.selectedTextId == id } ?: state.selectedTextId)
        }
        commitNewState(current.copy(textOverlays = next))
    }

    private fun updateTextOverlayDraft(id: String, transform: (PhotoTextOverlay) -> PhotoTextOverlay) {
        val current = _uiState.value.editState
        var changed = false
        val updated = current.textOverlays.map { item ->
            if (item.id == id) {
                val next = transform(item)
                if (next != item) changed = true
                next
            } else {
                item
            }
        }
        if (changed) updateDraftState(current.copy(textOverlays = updated))
    }

    private fun commitTextOverlayUpdate(id: String, transform: (PhotoTextOverlay) -> PhotoTextOverlay) {
        val current = _uiState.value.editState
        var changed = false
        val updated = current.textOverlays.map { item ->
            if (item.id == id) {
                val next = transform(item)
                if (next != item) changed = true
                next
            } else {
                item
            }
        }
        if (changed) commitNewState(current.copy(textOverlays = updated))
    }

    // --- Borders & Frames ---

    fun applyFramePreset(preset: PhotoFramePreset) {
        val current = _uiState.value.editState
        commitNewState(current.copy(border = PhotoOverlayDefaults.framePresetState(preset)))
    }

    fun updateBorderThicknessLive(thickness: Float) {
        val current = _uiState.value.editState
        val clamped = thickness.coerceIn(0f, PhotoOverlayDefaults.MAX_BORDER_THICKNESS)
        updateDraftState(current.copy(border = current.border.copy(thickness = clamped)))
    }

    fun updateBorderColor(colorArgb: Long) {
        val current = _uiState.value.editState
        val nextThickness = if (current.border.thickness <= 0.001f) 0.04f else current.border.thickness
        commitNewState(current.copy(border = current.border.copy(colorArgb = colorArgb, thickness = nextThickness)))
    }

    fun updateBorderCornerRadiusLive(radius: Float) {
        val current = _uiState.value.editState
        val clamped = radius.coerceIn(0f, PhotoOverlayDefaults.MAX_CORNER_RADIUS)
        updateDraftState(current.copy(border = current.border.copy(cornerRadius = clamped)))
    }

    fun resetBorder() {
        val current = _uiState.value.editState
        if (!current.border.isActive) return
        commitNewState(current.copy(border = PhotoOverlayDefaults.framePresetState(PhotoFramePreset.NONE)))
    }

    // --- Stickers & Shapes ---

    fun addStickerOverlay(preset: PhotoStickerPreset) {
        val current = _uiState.value.editState
        val offset = ((current.graphicOverlays.size % 5) - 2) * 0.04f
        val newOverlay = PhotoGraphicOverlay(
            id = "stk_${System.nanoTime()}",
            kind = PhotoGraphicKind.STICKER,
            stickerPreset = preset,
            x = PhotoOverlayDefaults.clampNormalizedCoord(0.5f + offset),
            y = PhotoOverlayDefaults.clampNormalizedCoord(0.5f + offset),
            sizeFraction = 0.24f,
        )
        _uiState.update { it.copy(selectedGraphicId = newOverlay.id, selectedTextId = null) }
        commitNewState(current.copy(graphicOverlays = current.graphicOverlays + newOverlay))
    }

    fun addShapeOverlay(shapeType: PhotoShapeType) {
        val current = _uiState.value.editState
        val offset = ((current.graphicOverlays.size % 5) - 2) * 0.04f
        val newOverlay = PhotoGraphicOverlay(
            id = "shp_${System.nanoTime()}",
            kind = PhotoGraphicKind.SHAPE,
            shapeType = shapeType,
            x = PhotoOverlayDefaults.clampNormalizedCoord(0.5f + offset),
            y = PhotoOverlayDefaults.clampNormalizedCoord(0.5f + offset),
            sizeFraction = 0.26f,
            colorArgb = 0xFFEF4444L,
            filled = shapeType != PhotoShapeType.ARROW && shapeType != PhotoShapeType.LINE,
        )
        _uiState.update { it.copy(selectedGraphicId = newOverlay.id, selectedTextId = null) }
        commitNewState(current.copy(graphicOverlays = current.graphicOverlays + newOverlay))
    }

    fun selectGraphicOverlay(id: String?) {
        _uiState.update { it.copy(selectedGraphicId = id, selectedTextId = if (id != null) null else it.selectedTextId) }
    }

    fun updateSelectedGraphicSizeLive(sizeFraction: Float) {
        val id = _uiState.value.selectedGraphicId ?: return
        val clamped = sizeFraction.coerceIn(PhotoOverlayDefaults.MIN_GRAPHIC_SIZE, PhotoOverlayDefaults.MAX_GRAPHIC_SIZE)
        updateGraphicOverlayDraft(id) { it.copy(sizeFraction = clamped) }
    }

    fun updateSelectedGraphicRotationLive(degrees: Float) {
        val id = _uiState.value.selectedGraphicId ?: return
        val clamped = PhotoOverlayDefaults.clampRotation(degrees)
        updateGraphicOverlayDraft(id) { it.copy(rotationDegrees = clamped) }
    }

    fun updateSelectedGraphicColor(colorArgb: Long) {
        val id = _uiState.value.selectedGraphicId ?: return
        commitGraphicOverlayUpdate(id) { it.copy(colorArgb = colorArgb) }
    }

    fun toggleSelectedGraphicFilled() {
        val id = _uiState.value.selectedGraphicId ?: return
        commitGraphicOverlayUpdate(id) { it.copy(filled = !it.filled) }
    }

    fun moveGraphicOverlayLive(id: String, x: Float, y: Float) {
        updateGraphicOverlayDraft(id) {
            it.copy(
                x = PhotoOverlayDefaults.clampNormalizedCoord(x),
                y = PhotoOverlayDefaults.clampNormalizedCoord(y),
            )
        }
    }

    fun deleteGraphicOverlay(id: String) {
        val current = _uiState.value.editState
        val next = current.graphicOverlays.filterNot { it.id == id }
        if (next.size == current.graphicOverlays.size) return
        _uiState.update { state ->
            state.copy(selectedGraphicId = next.lastOrNull()?.id.takeIf { state.selectedGraphicId == id } ?: state.selectedGraphicId)
        }
        commitNewState(current.copy(graphicOverlays = next))
    }

    private fun updateGraphicOverlayDraft(id: String, transform: (PhotoGraphicOverlay) -> PhotoGraphicOverlay) {
        val current = _uiState.value.editState
        var changed = false
        val updated = current.graphicOverlays.map { item ->
            if (item.id == id) {
                val next = transform(item)
                if (next != item) changed = true
                next
            } else {
                item
            }
        }
        if (changed) updateDraftState(current.copy(graphicOverlays = updated))
    }

    private fun commitGraphicOverlayUpdate(id: String, transform: (PhotoGraphicOverlay) -> PhotoGraphicOverlay) {
        val current = _uiState.value.editState
        var changed = false
        val updated = current.graphicOverlays.map { item ->
            if (item.id == id) {
                val next = transform(item)
                if (next != item) changed = true
                next
            } else {
                item
            }
        }
        if (changed) commitNewState(current.copy(graphicOverlays = updated))
    }

    // --- Drawing Brush Controls ---

    fun setBrushColor(colorArgb: Long) {
        _uiState.update { it.copy(brushColorArgb = colorArgb, brushIsEraser = false) }
    }

    fun setBrushSize(sizeFraction: Float) {
        val clamped = sizeFraction.coerceIn(PhotoCreativeDefaults.MIN_BRUSH_SIZE, PhotoCreativeDefaults.MAX_BRUSH_SIZE)
        _uiState.update { it.copy(brushSizeFraction = clamped) }
    }

    fun setBrushOpacity(opacity: Float) {
        _uiState.update { it.copy(brushOpacity = opacity.coerceIn(0.05f, 1f)) }
    }

    fun setBrushEraser(isEraser: Boolean) {
        _uiState.update { it.copy(brushIsEraser = isEraser) }
    }

    fun commitBrushStroke(stroke: PhotoBrushStroke) {
        if (stroke.points.isEmpty()) return
        val current = _uiState.value.editState
        commitNewState(current.copy(drawingStrokes = current.drawingStrokes + stroke))
    }

    fun clearAllBrushStrokes() {
        val current = _uiState.value.editState
        if (current.drawingStrokes.isEmpty()) return
        commitNewState(current.copy(drawingStrokes = emptyList()))
    }

    // --- Watermark Controls ---

    fun setWatermarkType(type: PhotoWatermarkType) {
        val current = _uiState.value.editState
        val nextText = if (type == PhotoWatermarkType.TEXT && current.watermark.text.isBlank()) {
            "© Dauson Studio"
        } else {
            current.watermark.text
        }
        commitNewState(current.copy(watermark = current.watermark.copy(type = type, text = nextText)))
    }

    fun updateWatermarkTextLive(text: String) {
        val current = _uiState.value.editState
        updateDraftState(
            current.copy(
                watermark = current.watermark.copy(
                    type = PhotoWatermarkType.TEXT,
                    text = text,
                )
            )
        )
    }

    fun importWatermarkImage(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(errorMessage = null, statusMessage = null) }
            val resolvedUri = when (val importRes = mediaLibraryRepository.importMediaUriSafe(uri, MediaType.PHOTO)) {
                is MediaImportResult.Success -> importRes.asset.effectiveUriString
                else -> uri.toString()
            }
            val current = _uiState.value.editState
            val nextWatermark = current.watermark.copy(
                type = PhotoWatermarkType.IMAGE,
                imageUri = resolvedUri,
            )
            commitNewState(current.copy(watermark = nextWatermark))
            syncWatermarkPreviewBitmap(resolvedUri)
            _uiState.update { it.copy(statusMessage = "Watermark logo imported.") }
        }
    }

    fun setWatermarkPosition(position: PhotoWatermarkPosition) {
        val current = _uiState.value.editState
        commitNewState(current.copy(watermark = current.watermark.copy(position = position)))
    }

    fun moveWatermarkLive(x: Float, y: Float) {
        val current = _uiState.value.editState
        updateDraftState(
            current.copy(
                watermark = current.watermark.copy(
                    position = PhotoWatermarkPosition.CUSTOM,
                    x = x.coerceIn(0f, 1f),
                    y = y.coerceIn(0f, 1f),
                )
            )
        )
    }

    fun updateWatermarkSizeLive(sizeFraction: Float) {
        val current = _uiState.value.editState
        val clamped = sizeFraction.coerceIn(PhotoCreativeDefaults.MIN_WATERMARK_SIZE, PhotoCreativeDefaults.MAX_WATERMARK_SIZE)
        updateDraftState(current.copy(watermark = current.watermark.copy(sizeFraction = clamped)))
    }

    fun updateWatermarkRotationLive(degrees: Float) {
        val current = _uiState.value.editState
        updateDraftState(current.copy(watermark = current.watermark.copy(rotationDegrees = PhotoOverlayDefaults.clampRotation(degrees))))
    }

    fun updateWatermarkOpacityLive(opacity: Float) {
        val current = _uiState.value.editState
        updateDraftState(current.copy(watermark = current.watermark.copy(opacity = opacity.coerceIn(0.05f, 1f))))
    }

    fun setWatermarkColor(colorArgb: Long) {
        val current = _uiState.value.editState
        commitNewState(current.copy(watermark = current.watermark.copy(colorArgb = colorArgb)))
    }

    fun setWatermarkFont(fontFamily: PhotoFontFamily) {
        val current = _uiState.value.editState
        commitNewState(current.copy(watermark = current.watermark.copy(fontFamily = fontFamily)))
    }

    fun setWatermarkAlignment(alignment: PhotoTextAlign) {
        val current = _uiState.value.editState
        commitNewState(current.copy(watermark = current.watermark.copy(alignment = alignment)))
    }

    fun updateWatermarkMarginLive(marginFraction: Float) {
        val current = _uiState.value.editState
        updateDraftState(current.copy(watermark = current.watermark.copy(marginFraction = marginFraction.coerceIn(0f, 0.25f))))
    }

    fun removeWatermark() {
        val current = _uiState.value.editState
        if (current.watermark.type == PhotoWatermarkType.NONE && current.watermark.imageUri == null) return
        commitNewState(current.copy(watermark = current.watermark.copy(type = PhotoWatermarkType.NONE)))
    }

    fun savePreferredWatermark() {
        val wm = _uiState.value.editState.watermark
        if (!wm.isActive) {
            _uiState.update { it.copy(errorMessage = "Configure a text or logo watermark before saving as default.") }
            return
        }
        viewModelScope.launch {
            val encoded = runCatching { watermarkJson.encodeToString(wm) }.getOrNull()
            if (encoded == null) {
                _uiState.update { it.copy(errorMessage = "Could not serialize watermark settings.") }
                return@launch
            }
            val result = preferencesRepository.setSavedWatermarkJson(encoded)
            if (result.isSuccess) {
                savedWatermarkJson = encoded
                _uiState.update {
                    it.copy(
                        hasSavedWatermarkPreset = true,
                        statusMessage = "Saved watermark as reusable default.",
                    )
                }
            } else {
                _uiState.update { it.copy(errorMessage = "Failed to save watermark preference.") }
            }
        }
    }

    fun loadPreferredWatermark() {
        val json = savedWatermarkJson
        if (json.isNullOrBlank()) {
            _uiState.update { it.copy(errorMessage = "No saved watermark preset found.") }
            return
        }
        val decoded = runCatching { watermarkJson.decodeFromString<PhotoWatermarkState>(json) }.getOrNull()
        if (decoded == null) {
            _uiState.update { it.copy(errorMessage = "Saved watermark preset could not be read.") }
            return
        }
        val current = _uiState.value.editState
        commitNewState(current.copy(watermark = decoded))
        syncWatermarkPreviewBitmap(decoded.imageUri)
        _uiState.update { it.copy(statusMessage = "Applied saved watermark preset.") }
    }

    private fun syncWatermarkPreviewBitmap(uriString: String?) {
        if (uriString.isNullOrBlank()) {
            watermarkDecodeJob?.cancel()
            val old = watermarkRawBitmap
            watermarkRawBitmap = null
            watermarkLoadedUri = null
            _uiState.update { it.copy(watermarkPreviewRevision = it.watermarkPreviewRevision + 1) }
            if (old != null && !old.isRecycled) old.recycle()
            return
        }
        if (watermarkLoadedUri == uriString && watermarkRawBitmap != null && !watermarkRawBitmap!!.isRecycled) {
            return
        }
        watermarkDecodeJob?.cancel()
        watermarkDecodeJob = viewModelScope.launch {
            val decoded = when (val res = photoEngine.loadPreviewBitmap(uriString, 512)) {
                is PhotoDecodeResult.Success -> res.previewBitmap
                else -> null
            }
            val old = watermarkRawBitmap
            watermarkRawBitmap = decoded
            watermarkLoadedUri = if (decoded != null) uriString else null
            _uiState.update { it.copy(watermarkPreviewRevision = it.watermarkPreviewRevision + 1) }
            if (old != null && old !== decoded && !old.isRecycled) old.recycle()
        }
    }

    // --- Photo Collage Controls ---

    fun setCollagePhotos(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val capped = uris.take(PhotoCreativeDefaults.MAX_COLLAGE_PHOTOS)
        if (capped.size < PhotoCreativeDefaults.MIN_COLLAGE_PHOTOS) {
            _uiState.update { it.copy(errorMessage = "Please select between 2 and 6 photos for a collage.") }
            return
        }
        collageDecodeJob?.cancel()
        collageDecodeJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoadingCollage = true, errorMessage = null, statusMessage = null) }
            val resolvedUris = capped.map { uri ->
                when (val imported = mediaLibraryRepository.importMediaUriSafe(uri, MediaType.PHOTO)) {
                    is MediaImportResult.Success -> imported.asset.effectiveUriString
                    else -> uri.toString()
                }
            }
            val slots = resolvedUris.mapIndexed { index, uriStr ->
                CollageSlot(id = "slot_${System.nanoTime()}_$index", uriString = uriStr)
            }
            val layout = PhotoCreativeDefaults.recommendedLayoutForCount(slots.size)
            val renderer = collageRenderer
            val newBitmaps = mutableMapOf<String, Bitmap>()
            slots.forEach { slot ->
                val bmp = if (renderer != null) {
                    renderer.decodePreviewSlotBitmap(slot.uriString, 512)
                } else {
                    when (val res = photoEngine.loadPreviewBitmap(slot.uriString, 512)) {
                        is PhotoDecodeResult.Success -> res.previewBitmap
                        else -> null
                    }
                }
                if (bmp != null) {
                    newBitmaps[slot.id] = bmp
                }
            }

            val oldBitmaps = collageRawBitmaps.values.toList()
            collageRawBitmaps.clear()
            collageRawBitmaps.putAll(newBitmaps)
            _uiState.update { state ->
                state.copy(
                    collageState = state.collageState.copy(layout = layout, slots = slots),
                    selectedCollageSlotId = slots.firstOrNull()?.id,
                    collagePreviewRevision = state.collagePreviewRevision + 1,
                    isLoadingCollage = false,
                    statusMessage = "Loaded ${slots.size} photos into ${layout.label} collage.",
                )
            }
            oldBitmaps.forEach { if (!it.isRecycled) it.recycle() }
        }
    }

    fun setCollageLayout(layout: CollageLayout) {
        _uiState.update { it.copy(collageState = it.collageState.copy(layout = layout)) }
    }

    fun updateCollageSpacingLive(spacingFraction: Float) {
        val clamped = spacingFraction.coerceIn(0f, PhotoCreativeDefaults.MAX_COLLAGE_SPACING)
        _uiState.update { it.copy(collageState = it.collageState.copy(spacingFraction = clamped)) }
    }

    fun updateCollageCornerRadiusLive(radiusFraction: Float) {
        val clamped = radiusFraction.coerceIn(0f, PhotoCreativeDefaults.MAX_COLLAGE_CORNER_RADIUS)
        _uiState.update { it.copy(collageState = it.collageState.copy(cornerRadiusFraction = clamped)) }
    }

    fun setCollageBackgroundColor(colorArgb: Long) {
        _uiState.update { it.copy(collageState = it.collageState.copy(backgroundColorArgb = colorArgb)) }
    }

    fun toggleCollageWatermark() {
        _uiState.update {
            it.copy(collageState = it.collageState.copy(applyWatermark = !it.collageState.applyWatermark))
        }
    }

    fun selectCollageSlot(slotId: String?) {
        _uiState.update { it.copy(selectedCollageSlotId = slotId) }
    }

    fun panCollageSlotLive(slotId: String, deltaPanX: Float, deltaPanY: Float) {
        _uiState.update { state ->
            val nextSlots = state.collageState.slots.map { slot ->
                if (slot.id == slotId) {
                    slot.copy(
                        panX = (slot.panX + deltaPanX).coerceIn(-1f, 1f),
                        panY = (slot.panY + deltaPanY).coerceIn(-1f, 1f),
                    )
                } else {
                    slot
                }
            }
            state.copy(
                selectedCollageSlotId = slotId,
                collageState = state.collageState.copy(slots = nextSlots),
            )
        }
    }

    fun resetCollageSlotPosition(slotId: String) {
        _uiState.update { state ->
            val nextSlots = state.collageState.slots.map { slot ->
                if (slot.id == slotId) slot.copy(panX = 0f, panY = 0f, zoom = 1f) else slot
            }
            state.copy(collageState = state.collageState.copy(slots = nextSlots))
        }
    }

    fun clearCollage() {
        collageDecodeJob?.cancel()
        val oldBitmaps = collageRawBitmaps.values.toList()
        collageRawBitmaps.clear()
        _uiState.update {
            it.copy(
                collageState = PhotoCollageState(),
                selectedCollageSlotId = null,
                collagePreviewRevision = it.collagePreviewRevision + 1,
                statusMessage = "Cleared collage.",
            )
        }
        oldBitmaps.forEach { if (!it.isRecycled) it.recycle() }
    }

    fun exportCollageToGallery(
        format: PhotoExportFormat = PhotoExportFormat.JPEG,
        quality: Int = 92,
        fileName: String = "dauson_collage_${System.currentTimeMillis() / 1000}",
        outputEdgePx: Int = 1800,
    ) {
        if (_uiState.value.isExportingCollage) return
        val collage = _uiState.value.collageState
        if (!collage.hasEnoughPhotos) {
            _uiState.update { it.copy(errorMessage = "Select at least 2 photos before exporting a collage.") }
            return
        }
        val renderer = collageRenderer
        if (renderer == null) {
            _uiState.update { it.copy(errorMessage = "Collage renderer is unavailable.") }
            return
        }
        val watermark = _uiState.value.editState.watermark
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isExportingCollage = true,
                    errorMessage = null,
                    statusMessage = "Exporting collage...",
                )
            }
            when (val res = renderer.exportCollageToMediaStore(collage, watermark, fileName, format, quality, outputEdgePx)) {
                is PhotoExportResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isExportingCollage = false,
                            statusMessage = "Exported collage ${res.outputDisplayName} (${res.outputWidth}×${res.outputHeight}).",
                        )
                    }
                }
                is PhotoExportResult.InsufficientStorage -> {
                    _uiState.update {
                        it.copy(
                            isExportingCollage = false,
                            errorMessage = "Insufficient storage (${res.availableMb} MB free, ~${res.requiredMb} MB needed).",
                        )
                    }
                }
                is PhotoExportResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isExportingCollage = false,
                            errorMessage = "Collage export failed: ${res.reason}",
                        )
                    }
                }
            }
        }
    }

    // --- Red-Eye Removal Controls ---

    fun setRedEyeRadius(radiusFraction: Float) {
        val clamped = radiusFraction.coerceIn(
            PhotoRetouchDefaults.MIN_RED_EYE_RADIUS,
            PhotoRetouchDefaults.MAX_RED_EYE_RADIUS,
        )
        _uiState.update { it.copy(redEyeRadiusFraction = clamped) }
    }

    fun setRedEyeStrength(strength: Float) {
        val clamped = strength.coerceIn(
            PhotoRetouchDefaults.MIN_RED_EYE_STRENGTH,
            PhotoRetouchDefaults.MAX_RED_EYE_STRENGTH,
        )
        _uiState.update { it.copy(redEyeStrength = clamped) }
    }

    fun addRedEyeCorrection(normalizedX: Float, normalizedY: Float) {
        val ui = _uiState.value
        val current = ui.editState
        val correction = RedEyeCorrection(
            id = "re_${System.nanoTime()}",
            x = normalizedX.coerceIn(0f, 1f),
            y = normalizedY.coerceIn(0f, 1f),
            radiusFraction = ui.redEyeRadiusFraction,
            strength = ui.redEyeStrength,
        )
        commitNewState(current.copy(redEyeCorrections = current.redEyeCorrections + correction))
    }

    fun clearAllRedEyeCorrections() {
        val current = _uiState.value.editState
        if (current.redEyeCorrections.isEmpty()) return
        commitNewState(current.copy(redEyeCorrections = emptyList()))
    }

    // --- Blur Effect Controls ---

    fun setBlurMode(mode: PhotoBlurMode) {
        val current = _uiState.value.editState
        val nextIntensity = if (current.blur.intensity <= 0.005f) 0.45f else current.blur.intensity
        _uiState.update { it.copy(blurIsEraser = false) }
        commitNewState(current.copy(blur = current.blur.copy(mode = mode, intensity = nextIntensity)))
    }

    fun updateBlurIntensityLive(intensity: Float) {
        val current = _uiState.value.editState
        updateDraftState(current.copy(blur = current.blur.copy(intensity = intensity.coerceIn(0f, 1f))))
    }

    fun updateBlurFocusRadiusLive(focusRadius: Float) {
        val current = _uiState.value.editState
        val clamped = focusRadius.coerceIn(
            PhotoRetouchDefaults.MIN_BLUR_FOCUS_RADIUS,
            PhotoRetouchDefaults.MAX_BLUR_FOCUS_RADIUS,
        )
        updateDraftState(current.copy(blur = current.blur.copy(focusRadius = clamped)))
    }

    fun moveBlurFocusLive(normalizedX: Float, normalizedY: Float) {
        val current = _uiState.value.editState
        updateDraftState(
            current.copy(
                blur = current.blur.copy(
                    focusX = normalizedX.coerceIn(0f, 1f),
                    focusY = normalizedY.coerceIn(0f, 1f),
                )
            )
        )
    }

    fun setBlurBrushSize(sizeFraction: Float) {
        val clamped = sizeFraction.coerceIn(
            PhotoRetouchDefaults.MIN_BLUR_BRUSH_SIZE,
            PhotoRetouchDefaults.MAX_BLUR_BRUSH_SIZE,
        )
        _uiState.update { it.copy(blurBrushSizeFraction = clamped) }
    }

    fun setBlurEraser(isEraser: Boolean) {
        _uiState.update { it.copy(blurIsEraser = isEraser) }
    }

    fun commitBlurStroke(stroke: PhotoBlurStroke) {
        if (stroke.points.isEmpty()) return
        val current = _uiState.value.editState
        val nextIntensity = if (!stroke.isEraser && current.blur.intensity <= 0.005f) {
            0.45f
        } else {
            current.blur.intensity
        }
        commitNewState(
            current.copy(
                blur = current.blur.copy(
                    intensity = nextIntensity,
                    strokes = current.blur.strokes + stroke,
                )
            )
        )
    }

    fun clearBlurStrokes() {
        val current = _uiState.value.editState
        if (current.blur.strokes.isEmpty()) return
        commitNewState(current.copy(blur = current.blur.copy(strokes = emptyList())))
    }

    fun resetBlur() {
        val current = _uiState.value.editState
        if (current.blur == PhotoBlurState()) return
        _uiState.update { it.copy(blurIsEraser = false) }
        commitNewState(current.copy(blur = PhotoBlurState()))
    }

    // --- History & Original Comparison ---

    fun commitCurrentDraft() {
        val draft = _uiState.value.editState
        if (draft != history.currentState) {
            history.record(draft)
            syncStateFromHistory(hasUnsaved = true)
            maybeAutosave()
        }
    }

    fun undo() {
        val undone = history.undo() ?: return
        _uiState.update { it.copy(editState = undone, isPreviewingOriginal = false) }
        syncStateFromHistory(hasUnsaved = true)
        scheduleRender()
        maybeAutosave()
    }

    fun redo() {
        val redone = history.redo() ?: return
        _uiState.update { it.copy(editState = redone, isPreviewingOriginal = false) }
        syncStateFromHistory(hasUnsaved = true)
        scheduleRender()
        maybeAutosave()
    }

    fun resetAllAdjustments() {
        val reset = history.resetAdjustments() ?: return
        _uiState.update {
            it.copy(
                editState = reset,
                isPreviewingOriginal = false,
                statusMessage = "Reset all photo adjustments. Undo remains available.",
            )
        }
        syncStateFromHistory(hasUnsaved = true)
        scheduleRender()
        maybeAutosave()
    }

    fun togglePreviewOriginal() {
        if (basePreviewBitmap == null) return
        _uiState.update { it.copy(isPreviewingOriginal = !it.isPreviewingOriginal) }
        scheduleRender()
    }

    fun setPreviewOriginal(previewOriginal: Boolean) {
        if (_uiState.value.isPreviewingOriginal == previewOriginal) return
        _uiState.update { it.copy(isPreviewingOriginal = previewOriginal) }
        scheduleRender()
    }

    // --- Non-Destructive Project Save & Real Export ---

    fun saveProject() {
        val project = _uiState.value.activeProject ?: return
        val state = _uiState.value.editState
        viewModelScope.launch {
            val (outW, outH) = PhotoColorMath.computeTargetOutputDimensions(
                sourceWidth = state.sourceWidth,
                sourceHeight = state.sourceHeight,
                state = state,
            )
            val updatedManifest = project.manifest.copy(
                targetWidth = outW.takeIf { it > 0 } ?: project.manifest.targetWidth,
                targetHeight = outH.takeIf { it > 0 } ?: project.manifest.targetHeight,
                useProxyMedia = _uiState.value.settings.proxyEditingEnabled,
                photoState = state,
            )
            projectRepository.saveProjectManifest(
                projectId = project.id,
                manifest = updatedManifest,
                openedInMode = _uiState.value.settings.editingMode,
                thumbnailUri = state.sourceUri,
                isAutosave = false,
            )
            if (project.status == ProjectStatus.DRAFT) {
                projectRepository.updateProjectStatus(project.id, ProjectStatus.IN_PROGRESS)
            }
            _uiState.update {
                it.copy(
                    hasUnsavedChanges = false,
                    statusMessage = "Saved project '${project.name}' non-destructively.",
                )
            }
        }
    }

    fun exportToGallery(
        format: PhotoExportFormat,
        quality: Int,
        fileName: String,
        maxEdgePx: Int? = null,
    ) {
        if (_uiState.value.isExporting) return
        val currentState = _uiState.value.editState
        viewModelScope.launch {
            val fallbackUri = currentState.sourceAssetId?.let { mediaLibraryRepository.getAssetById(it)?.sourceUri }
            _uiState.update {
                it.copy(
                    isExporting = true,
                    exportProgress = 0.05f,
                    exportStageLabel = "Preparing export...",
                    errorMessage = null,
                    statusMessage = null,
                    lastExportSuccess = null,
                )
            }
            val result = photoEngine.exportToMediaStore(
                state = currentState,
                format = format,
                quality = quality,
                outputFileName = fileName,
                maxEdgePx = maxEdgePx,
                fallbackUriString = fallbackUri,
            ) { progress, label ->
                _uiState.update { it.copy(exportProgress = progress, exportStageLabel = label) }
            }
            handleExportResult(result)
        }
    }

    fun exportToDocumentUri(
        targetUri: Uri,
        displayName: String,
        format: PhotoExportFormat,
        quality: Int,
        maxEdgePx: Int? = null,
    ) {
        if (_uiState.value.isExporting) return
        val currentState = _uiState.value.editState
        viewModelScope.launch {
            val fallbackUri = currentState.sourceAssetId?.let { mediaLibraryRepository.getAssetById(it)?.sourceUri }
            _uiState.update {
                it.copy(
                    isExporting = true,
                    exportProgress = 0.05f,
                    exportStageLabel = "Preparing export...",
                    errorMessage = null,
                    statusMessage = null,
                    lastExportSuccess = null,
                )
            }
            val result = photoEngine.exportToDocumentUri(
                state = currentState,
                targetUri = targetUri,
                displayName = displayName,
                format = format,
                quality = quality,
                maxEdgePx = maxEdgePx,
                fallbackUriString = fallbackUri,
            ) { progress, label ->
                _uiState.update { it.copy(exportProgress = progress, exportStageLabel = label) }
            }
            handleExportResult(result)
        }
    }

    private suspend fun handleExportResult(result: PhotoExportResult) {
        when (result) {
            is PhotoExportResult.Success -> {
                _uiState.value.activeProject?.let { project ->
                    projectRepository.updateProjectStatus(project.id, ProjectStatus.READY)
                }
                _uiState.update {
                    it.copy(
                        isExporting = false,
                        exportProgress = 1f,
                        exportStageLabel = "",
                        lastExportSuccess = result,
                        statusMessage = "Exported ${result.outputDisplayName} (${result.outputWidth}×${result.outputHeight}, ${result.format.label}) successfully.",
                    )
                }
            }
            is PhotoExportResult.InsufficientStorage -> {
                _uiState.update {
                    it.copy(
                        isExporting = false,
                        exportProgress = 0f,
                        exportStageLabel = "",
                        errorMessage = "Insufficient storage (${result.availableMb} MB free, ~${result.requiredMb} MB needed). Clear cache in Settings or free device space.",
                    )
                }
            }
            is PhotoExportResult.Failure -> {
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

    // --- Internal Render & Persistence Helpers ---

    private fun updateDraftState(newDraft: PhotoEditState) {
        val (outW, outH) = PhotoColorMath.computeTargetOutputDimensions(
            sourceWidth = newDraft.sourceWidth,
            sourceHeight = newDraft.sourceHeight,
            state = newDraft,
        )
        _uiState.update {
            it.copy(
                editState = newDraft,
                outputWidth = outW,
                outputHeight = outH,
                isPreviewingOriginal = false,
                hasUnsavedChanges = true,
            )
        }
        scheduleRender()
    }

    private fun commitNewState(newState: PhotoEditState) {
        history.record(newState)
        syncStateFromHistory(hasUnsaved = true)
        _uiState.update { it.copy(isPreviewingOriginal = false) }
        scheduleRender()
        maybeAutosave()
    }

    private fun syncStateFromHistory(hasUnsaved: Boolean) {
        val current = history.currentState
        val (outW, outH) = PhotoColorMath.computeTargetOutputDimensions(
            sourceWidth = current.sourceWidth,
            sourceHeight = current.sourceHeight,
            state = current,
        )
        _uiState.update { state ->
            val validTextId = state.selectedTextId?.takeIf { id -> current.textOverlays.any { it.id == id } }
            val validGraphicId = state.selectedGraphicId?.takeIf { id -> current.graphicOverlays.any { it.id == id } }
            state.copy(
                editState = current,
                selectedTextId = validTextId,
                selectedGraphicId = validGraphicId,
                outputWidth = outW,
                outputHeight = outH,
                canUndo = history.canUndo,
                canRedo = history.canRedo,
                undoCount = history.undoCount,
                redoCount = history.redoCount,
                hasUnsavedChanges = hasUnsaved,
            )
        }
        syncWatermarkPreviewBitmap(current.watermark.imageUri)
    }

    private fun maybeAutosave() {
        if (!_uiState.value.settings.autosaveEnabled) return
        val project = _uiState.value.activeProject ?: return
        val state = _uiState.value.editState
        if (state.sourceUri == null) return
        viewModelScope.launch {
            val (outW, outH) = PhotoColorMath.computeTargetOutputDimensions(
                sourceWidth = state.sourceWidth,
                sourceHeight = state.sourceHeight,
                state = state,
            )
            projectRepository.saveProjectManifest(
                projectId = project.id,
                manifest = project.manifest.copy(
                    targetWidth = outW.takeIf { it > 0 } ?: project.manifest.targetWidth,
                    targetHeight = outH.takeIf { it > 0 } ?: project.manifest.targetHeight,
                    useProxyMedia = _uiState.value.settings.proxyEditingEnabled,
                    photoState = state,
                ),
                openedInMode = _uiState.value.settings.editingMode,
                thumbnailUri = state.sourceUri,
                isAutosave = true,
            )
            _uiState.update { it.copy(hasUnsavedChanges = false) }
        }
    }

    private fun scheduleRender() {
        val base = basePreviewBitmap ?: return
        val snapshot = _uiState.value
        val stateToRender = snapshot.editState
        val previewOriginal = snapshot.isPreviewingOriginal
        val applyCrop = snapshot.activeTab != PhotoToolTab.CROP
        val maxRenderDimension = preferredMaxPreviewDimension()

        if (previewOriginal) {
            renderJob?.cancel()
            _uiState.update {
                it.copy(
                    previewBitmap = base.asImageBitmap(),
                    previewWidth = base.width,
                    previewHeight = base.height,
                )
            }
            return
        }

        val geometryKey = PreviewGeometryKey(
            baseWidth = base.width,
            baseHeight = base.height,
            cropRect = if (applyCrop) stateToRender.cropRect else NormalizedCropRect(),
            rotationQuarterTurns = stateToRender.rotationQuarterTurns,
            straightenDegrees = stateToRender.straightenDegrees,
            flipHorizontal = stateToRender.flipHorizontal,
            flipVertical = stateToRender.flipVertical,
            resizeWidth = if (applyCrop) stateToRender.resizeWidth else null,
            resizeHeight = if (applyCrop) stateToRender.resizeHeight else null,
            applyCrop = applyCrop,
            maxRenderDimension = maxRenderDimension,
        )

        val needsPixelEffects = stateToRender.hasPixelEffects
        val effectsKey = if (needsPixelEffects) {
            PreviewEffectsKey(
                geometryKey = geometryKey,
                highlights = stateToRender.highlights,
                shadows = stateToRender.shadows,
                sharpness = stateToRender.sharpness,
                clarity = stateToRender.clarity,
                filmGrain = stateToRender.filmGrain,
                filmTexture = stateToRender.filmTexture,
                hslAdjustments = stateToRender.hslAdjustments,
                redEyeCorrections = stateToRender.redEyeCorrections,
                blur = stateToRender.blur,
            )
        } else {
            null
        }

        // Reuse cached bitmaps when only GPU-accelerated ColorMatrix or Vignette values changed.
        val cachedRendered = activeRenderedBitmap
        val cachedImageBitmap = activeRenderedImageBitmap
        if (renderedGeometryKey == geometryKey &&
            cachedRendered != null &&
            !cachedRendered.isRecycled &&
            cachedImageBitmap != null
        ) {
            if (!needsPixelEffects) {
                renderJob?.cancel()
                if (snapshot.previewBitmap !== cachedImageBitmap ||
                    snapshot.previewWidth != cachedRendered.width ||
                    snapshot.previewHeight != cachedRendered.height
                ) {
                    _uiState.update {
                        it.copy(
                            previewBitmap = cachedImageBitmap,
                            previewWidth = cachedRendered.width,
                            previewHeight = cachedRendered.height,
                        )
                    }
                }
                return
            }

            val cachedEffectImage = activeEffectImageBitmap
            if (renderedEffectsKey == effectsKey && cachedEffectImage != null) {
                if (snapshot.previewBitmap !== cachedEffectImage ||
                    snapshot.previewWidth != cachedRendered.width ||
                    snapshot.previewHeight != cachedRendered.height
                ) {
                    _uiState.update {
                        it.copy(
                            previewBitmap = cachedEffectImage,
                            previewWidth = cachedRendered.width,
                            previewHeight = cachedRendered.height,
                        )
                    }
                }
                return
            }
        }

        renderJob?.cancel()
        renderJob = viewModelScope.launch {
            val geometryBitmap: Bitmap
            val geometryImageBitmap: ImageBitmap
            val previousRenderedToRetire: Bitmap?
            if (renderedGeometryKey == geometryKey &&
                activeRenderedBitmap != null &&
                !activeRenderedBitmap!!.isRecycled &&
                activeRenderedImageBitmap != null
            ) {
                geometryBitmap = activeRenderedBitmap!!
                geometryImageBitmap = activeRenderedImageBitmap!!
                previousRenderedToRetire = null
            } else {
                val canReuseBase = isIdentityGeometry(stateToRender, applyCrop) &&
                    maxOf(base.width, base.height) <= maxRenderDimension
                val rendered = if (canReuseBase) {
                    base
                } else {
                    photoEngine.renderPreviewBitmap(
                        basePreviewBitmap = base,
                        state = stateToRender,
                        applyCrop = applyCrop,
                        maxRenderDimension = maxRenderDimension,
                        applyColorFilter = false,
                    )
                }
                val imageBitmap = rendered.asImageBitmap()
                val previousRendered = activeRenderedBitmap
                activeRenderedBitmap = rendered
                activeRenderedImageBitmap = imageBitmap
                renderedGeometryKey = geometryKey
                renderedEffectsKey = null
                activeEffectImageBitmap = null
                geometryBitmap = rendered
                geometryImageBitmap = imageBitmap
                if (!needsPixelEffects || effectsKey == null) {
                    _uiState.update {
                        it.copy(
                            previewBitmap = geometryImageBitmap,
                            previewWidth = geometryBitmap.width,
                            previewHeight = geometryBitmap.height,
                        )
                    }
                    retireBitmap(previousRendered)
                    return@launch
                }
                previousRenderedToRetire = previousRendered
            }

            if (!needsPixelEffects || effectsKey == null) {
                _uiState.update {
                    it.copy(
                        previewBitmap = geometryImageBitmap,
                        previewWidth = geometryBitmap.width,
                        previewHeight = geometryBitmap.height,
                    )
                }
                retireBitmap(previousRenderedToRetire)
                return@launch
            }

            // Double-buffer pixel-effect preview bitmap so scrubbing never allocates or flickers.
            val (targetBitmap, targetImageBitmap) = obtainIdleEffectBuffer(
                width = geometryBitmap.width,
                height = geometryBitmap.height,
            )
            photoEngine.renderPixelEffectsInto(
                sourceBitmap = geometryBitmap,
                targetBitmap = targetBitmap,
                state = stateToRender,
            )
            renderedEffectsKey = effectsKey
            activeEffectImageBitmap = targetImageBitmap
            useEffectSlotA = !useEffectSlotA
            _uiState.update {
                it.copy(
                    previewBitmap = targetImageBitmap,
                    previewWidth = targetBitmap.width,
                    previewHeight = targetBitmap.height,
                )
            }
            retireBitmap(previousRenderedToRetire)
        }
    }

    private fun obtainIdleEffectBuffer(width: Int, height: Int): Pair<Bitmap, ImageBitmap> {
        val currentBitmap = if (useEffectSlotA) effectBufferA else effectBufferB
        val currentImage = if (useEffectSlotA) effectImageA else effectImageB
        if (currentBitmap != null &&
            !currentBitmap.isRecycled &&
            currentBitmap.width == width &&
            currentBitmap.height == height &&
            currentImage != null
        ) {
            return currentBitmap to currentImage
        }
        currentBitmap?.let { if (!it.isRecycled) it.recycle() }
        val fresh = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val freshImage = fresh.asImageBitmap()
        if (useEffectSlotA) {
            effectBufferA = fresh
            effectImageA = freshImage
        } else {
            effectBufferB = fresh
            effectImageB = freshImage
        }
        return fresh to freshImage
    }

    private fun preferredMaxPreviewDimension(): Int {
        val settings = _uiState.value.settings
        val tier = _uiState.value.capabilities?.performanceTier ?: PerformanceTier.BALANCED
        return when {
            settings.proxyEditingEnabled || tier == PerformanceTier.ENTRY -> 1080
            tier == PerformanceTier.HIGH -> 1600
            else -> 1440
        }
    }

    private fun isIdentityGeometry(state: PhotoEditState, applyCrop: Boolean): Boolean {
        val normalizedTurns = ((state.rotationQuarterTurns % 4) + 4) % 4
        if (normalizedTurns != 0) return false
        if (abs(state.straightenDegrees) > 0.05f) return false
        if (state.flipHorizontal || state.flipVertical) return false
        if (applyCrop && !state.cropRect.isFullFrame) return false
        if (applyCrop && (state.resizeWidth != null || state.resizeHeight != null)) return false
        return true
    }

    private fun retireBitmap(candidate: Bitmap?) {
        if (candidate == null || candidate.isRecycled) return
        if (candidate === basePreviewBitmap ||
            candidate === activeRenderedBitmap ||
            candidate === effectBufferA ||
            candidate === effectBufferB ||
            candidate === retiredBitmap
        ) {
            return
        }
        val toRecycle = retiredBitmap
        retiredBitmap = candidate
        if (toRecycle != null &&
            !toRecycle.isRecycled &&
            toRecycle !== basePreviewBitmap &&
            toRecycle !== activeRenderedBitmap &&
            toRecycle !== effectBufferA &&
            toRecycle !== effectBufferB
        ) {
            toRecycle.recycle()
        }
    }

    override fun onCleared() {
        super.onCleared()
        renderJob?.cancel()
        watermarkDecodeJob?.cancel()
        collageDecodeJob?.cancel()
        val toRecycle = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Bitmap, Boolean>())
        listOfNotNull(
            retiredBitmap,
            effectBufferA,
            effectBufferB,
            activeRenderedBitmap,
            basePreviewBitmap,
            watermarkRawBitmap,
        ).forEach { toRecycle.add(it) }
        collageRawBitmaps.values.forEach { toRecycle.add(it) }
        collageRawBitmaps.clear()
        toRecycle.forEach { if (!it.isRecycled) it.recycle() }
        retiredBitmap = null
        effectBufferA = null
        effectImageA = null
        effectBufferB = null
        effectImageB = null
        activeEffectImageBitmap = null
        renderedEffectsKey = null
        activeRenderedBitmap = null
        activeRenderedImageBitmap = null
        basePreviewBitmap = null
        watermarkRawBitmap = null
        watermarkLoadedUri = null
        renderedGeometryKey = null
    }
}
