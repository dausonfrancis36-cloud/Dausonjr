package com.example.ui.photo

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.BorderOuter
import androidx.compose.material.icons.rounded.BrandingWatermark
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.PhotoSizeSelectLarge
import androidx.compose.material.icons.rounded.RemoveRedEye
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.example.domain.capabilities.FeatureGate
import com.example.domain.capabilities.StudioFeature
import com.example.domain.model.PhotoExportFormat
import com.example.ui.components.StudioBadge
import com.example.ui.components.modeAccentColor
import com.example.ui.theme.LocalStudioColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PhotoEditorScreen(
    state: PhotoEditorUiState,
    viewModel: PhotoEditorViewModel,
    onNavigateBack: () -> Unit,
    onOpenModeSelection: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler { onNavigateBack() }

    var showExportDialog by remember { mutableStateOf(false) }
    var pendingSafFormat by remember { mutableStateOf(PhotoExportFormat.JPEG) }
    var pendingSafQuality by remember { mutableIntStateOf(92) }
    var pendingSafName by remember { mutableStateOf("dauson_photo_edited") }
    var pendingSafMaxEdge by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(state.lastExportSuccess) {
        if (state.lastExportSuccess != null) {
            showExportDialog = false
            viewModel.clearLastExportSuccess()
        }
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri ->
            if (uri != null) viewModel.importPhotoFromPicker(uri) else viewModel.onImportCancelled()
        },
    )

    val safDocumentPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri ->
            if (uri != null) viewModel.importPhotoFromPicker(uri) else viewModel.onImportCancelled()
        },
    )

    val relinkPhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri ->
            if (uri != null) viewModel.relinkMissingSource(uri) else viewModel.onImportCancelled()
        },
    )

    val relinkSafPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri ->
            if (uri != null) viewModel.relinkMissingSource(uri) else viewModel.onImportCancelled()
        },
    )

    val watermarkLogoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri ->
            if (uri != null) viewModel.importWatermarkImage(uri) else viewModel.onImportCancelled()
        },
    )

    val collagePhotosPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(6),
        onResult = { uris ->
            if (uris.isNotEmpty()) viewModel.setCollagePhotos(uris) else viewModel.onImportCancelled()
        },
    )

    val exportSaveAsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("image/*"),
        onResult = { uri ->
            if (uri != null) {
                val displayName = "${pendingSafName}.${pendingSafFormat.extension}"
                viewModel.exportToDocumentUri(
                    targetUri = uri,
                    displayName = displayName,
                    format = pendingSafFormat,
                    quality = pendingSafQuality,
                    maxEdgePx = pendingSafMaxEdge,
                )
            } else {
                viewModel.onImportCancelled()
            }
        },
    )

    val studioColors = LocalStudioColors.current
    val currentMode = state.settings.editingMode
    val modeAccent = modeAccentColor(currentMode)
    val hasPhoto = state.previewBitmap != null
    val hasActiveStage = hasPhoto || state.activeTab == PhotoToolTab.COLLAGE

    val cropUnlocked = FeatureGate.hasModeAccess(StudioFeature.PHOTO_CROP_ROTATE, currentMode)
    val adjustUnlocked = FeatureGate.hasModeAccess(StudioFeature.PHOTO_BASIC_ADJUSTMENTS, currentMode)
    val upcomingPhotoCount = state.featureAccessList.count { it.unlockedByMode && !it.implementedInCurrentBuild }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Top Editor Bar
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
                    modifier = Modifier.testTag("photo_back_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = state.activeProject?.name ?: stringResource(R.string.photo_editor_title),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            onClick = onOpenModeSelection,
                            shape = MaterialTheme.shapes.extraSmall,
                            color = modeAccent.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, modeAccent.copy(alpha = 0.4f)),
                            modifier = Modifier.testTag("photo_mode_badge"),
                        ) {
                            Text(
                                text = currentMode.title.uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                color = modeAccent,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                        if (state.hasUnsavedChanges) {
                            Text(
                                text = "Unsaved edits",
                                style = MaterialTheme.typography.labelSmall,
                                color = studioColors.warningAccent,
                            )
                        }
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = viewModel::undo,
                    enabled = hasPhoto && state.canUndo,
                    modifier = Modifier.testTag("photo_undo_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Undo,
                        contentDescription = stringResource(R.string.photo_undo),
                    )
                }
                IconButton(
                    onClick = viewModel::redo,
                    enabled = hasPhoto && state.canRedo,
                    modifier = Modifier.testTag("photo_redo_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Redo,
                        contentDescription = stringResource(R.string.photo_redo),
                    )
                }
                IconButton(
                    onClick = viewModel::resetAllAdjustments,
                    enabled = hasPhoto && state.editState.hasVisualAdjustments,
                    modifier = Modifier.testTag("photo_reset_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RestartAlt,
                        contentDescription = stringResource(R.string.photo_reset),
                    )
                }
                IconButton(
                    onClick = viewModel::saveProject,
                    enabled = hasPhoto && state.activeProject != null,
                    modifier = Modifier.testTag("photo_save_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Save,
                        contentDescription = stringResource(R.string.photo_save),
                    )
                }
                Button(
                    onClick = { showExportDialog = true },
                    enabled = hasPhoto && !state.isExporting,
                    modifier = Modifier.testTag("photo_export_button"),
                ) {
                    Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(4.dp))
                    Text(stringResource(R.string.photo_export))
                }
            }
        }

        // Error or Confirmation Status Banner
        state.errorMessage?.let { err ->
            Surface(
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("photo_error_banner"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = viewModel::clearFeedback) { Text("Dismiss") }
                }
            }
        }

        state.statusMessage?.let { msg ->
            Surface(
                color = studioColors.photoContainer.copy(alpha = 0.65f),
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(1.dp, studioColors.photoAccent.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("photo_status_banner"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = studioColors.photoAccent)
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = viewModel::clearFeedback) { Text("OK") }
                }
            }
        }

        // Responsive Workspace Body
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            val isWideWorkspace = maxWidth >= 780.dp

            val launchPicker = {
                photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
            val launchSaf = {
                safDocumentPicker.launch(arrayOf("image/jpeg", "image/png", "image/webp", "image/*"))
            }
            val launchRelinkPicker = {
                relinkPhotoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
            val launchRelinkSaf = {
                relinkSafPicker.launch(arrayOf("image/jpeg", "image/png", "image/webp", "image/*"))
            }
            val launchWatermarkLogo = {
                watermarkLogoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
            val launchCollagePicker = {
                collagePhotosPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
            val watermarkRawBitmap = viewModel.getWatermarkRawBitmap()
            val collageSlotBitmaps = viewModel.getCollageSlotRawBitmaps()
            val collageRenderer = viewModel.getCollageRenderer()

            if (isWideWorkspace) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    PhotoPreviewStage(
                        state = state,
                        onPickPhotoPicker = launchPicker,
                        onPickSafDocument = launchSaf,
                        onRelinkPicker = launchRelinkPicker,
                        onRelinkSaf = launchRelinkSaf,
                        onSelectLibraryPhoto = viewModel::loadExistingLibraryPhoto,
                        onToggleCompareOriginal = viewModel::togglePreviewOriginal,
                        onUpdateCropLive = viewModel::updateCropLive,
                        onSelectText = viewModel::selectTextOverlay,
                        onSelectGraphic = viewModel::selectGraphicOverlay,
                        onMoveTextLive = viewModel::moveTextOverlayLive,
                        onMoveGraphicLive = viewModel::moveGraphicOverlayLive,
                        watermarkRawBitmap = watermarkRawBitmap,
                        collageRenderer = collageRenderer,
                        collageSlotBitmaps = collageSlotBitmaps,
                        onCommitBrushStroke = viewModel::commitBrushStroke,
                        onMoveWatermarkLive = viewModel::moveWatermarkLive,
                        onPickCollagePhotos = launchCollagePicker,
                        onSelectCollageSlot = viewModel::selectCollageSlot,
                        onPanCollageSlotLive = viewModel::panCollageSlotLive,
                        onAddRedEye = viewModel::addRedEyeCorrection,
                        onMoveBlurFocusLive = viewModel::moveBlurFocusLive,
                        onCommitBlurStroke = viewModel::commitBlurStroke,
                        onCommitDraft = viewModel::commitCurrentDraft,
                        modifier = Modifier
                            .weight(1.35f)
                            .fillMaxHeight(),
                    )

                    PhotoInspectorContainer(
                        state = state,
                        hasPhoto = hasPhoto,
                        cropUnlocked = cropUnlocked,
                        adjustUnlocked = adjustUnlocked,
                        upcomingPhotoCount = upcomingPhotoCount,
                        viewModel = viewModel,
                        onPickPhotoPicker = launchPicker,
                        onPickWatermarkLogo = launchWatermarkLogo,
                        onPickCollagePhotos = launchCollagePicker,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    PhotoPreviewStage(
                        state = state,
                        onPickPhotoPicker = launchPicker,
                        onPickSafDocument = launchSaf,
                        onRelinkPicker = launchRelinkPicker,
                        onRelinkSaf = launchRelinkSaf,
                        onSelectLibraryPhoto = viewModel::loadExistingLibraryPhoto,
                        onToggleCompareOriginal = viewModel::togglePreviewOriginal,
                        onUpdateCropLive = viewModel::updateCropLive,
                        onSelectText = viewModel::selectTextOverlay,
                        onSelectGraphic = viewModel::selectGraphicOverlay,
                        onMoveTextLive = viewModel::moveTextOverlayLive,
                        onMoveGraphicLive = viewModel::moveGraphicOverlayLive,
                        watermarkRawBitmap = watermarkRawBitmap,
                        collageRenderer = collageRenderer,
                        collageSlotBitmaps = collageSlotBitmaps,
                        onCommitBrushStroke = viewModel::commitBrushStroke,
                        onMoveWatermarkLive = viewModel::moveWatermarkLive,
                        onPickCollagePhotos = launchCollagePicker,
                        onSelectCollageSlot = viewModel::selectCollageSlot,
                        onPanCollageSlotLive = viewModel::panCollageSlotLive,
                        onAddRedEye = viewModel::addRedEyeCorrection,
                        onMoveBlurFocusLive = viewModel::moveBlurFocusLive,
                        onCommitBlurStroke = viewModel::commitBlurStroke,
                        onCommitDraft = viewModel::commitCurrentDraft,
                        modifier = Modifier
                            .weight(if (hasActiveStage) 1.2f else 1f)
                            .fillMaxWidth(),
                    )

                    PhotoInspectorContainer(
                        state = state,
                        hasPhoto = hasPhoto,
                        cropUnlocked = cropUnlocked,
                        adjustUnlocked = adjustUnlocked,
                        upcomingPhotoCount = upcomingPhotoCount,
                        viewModel = viewModel,
                        onPickPhotoPicker = launchPicker,
                        onPickWatermarkLogo = launchWatermarkLogo,
                        onPickCollagePhotos = launchCollagePicker,
                        modifier = if (hasActiveStage) {
                            Modifier
                                .weight(1f)
                                .fillMaxWidth()
                        } else {
                            Modifier.fillMaxWidth()
                        },
                    )
                }
            }
        }
    }

    if (showExportDialog) {
        PhotoExportDialog(
            defaultFileName = state.editState.sourceDisplayName.ifBlank {
                state.activeProject?.name ?: "dauson_photo"
            },
            outputWidth = state.outputWidth.takeIf { it > 0 } ?: state.previewWidth,
            outputHeight = state.outputHeight.takeIf { it > 0 } ?: state.previewHeight,
            isExporting = state.isExporting,
            exportProgress = state.exportProgress,
            exportStageLabel = state.exportStageLabel,
            onDismiss = { showExportDialog = false },
            onExportToGallery = { format, quality, fileName, maxEdgePx ->
                viewModel.exportToGallery(format, quality, fileName, maxEdgePx)
            },
            onLaunchSaveAsPicker = { format, quality, fileName, maxEdgePx ->
                pendingSafFormat = format
                pendingSafQuality = quality
                pendingSafName = fileName.trim().ifBlank { "dauson_photo_edited" }
                pendingSafMaxEdge = maxEdgePx
                exportSaveAsLauncher.launch("${pendingSafName}.${format.extension}")
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PhotoInspectorContainer(
    state: PhotoEditorUiState,
    hasPhoto: Boolean,
    cropUnlocked: Boolean,
    adjustUnlocked: Boolean,
    upcomingPhotoCount: Int,
    viewModel: PhotoEditorViewModel,
    onPickPhotoPicker: () -> Unit,
    onPickWatermarkLogo: () -> Unit,
    onPickCollagePhotos: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    items(PhotoToolTab.entries, key = { it.name }) { tab ->
                        val icon = when (tab) {
                            PhotoToolTab.CROP -> Icons.Rounded.Crop
                            PhotoToolTab.ADJUST -> Icons.Rounded.Tune
                            PhotoToolTab.FILTERS -> Icons.Rounded.AutoFixHigh
                            PhotoToolTab.RED_EYE -> Icons.Rounded.RemoveRedEye
                            PhotoToolTab.BLUR -> Icons.Rounded.BlurOn
                            PhotoToolTab.TEXT -> Icons.Rounded.TextFields
                            PhotoToolTab.FRAME -> Icons.Rounded.BorderOuter
                            PhotoToolTab.STICKERS -> Icons.Rounded.AutoAwesome
                            PhotoToolTab.DRAW -> Icons.Rounded.Brush
                            PhotoToolTab.WATERMARK -> Icons.Rounded.BrandingWatermark
                            PhotoToolTab.COLLAGE -> Icons.Rounded.GridView
                            PhotoToolTab.RESIZE -> Icons.Rounded.PhotoSizeSelectLarge
                        }
                        FilterChip(
                            selected = state.activeTab == tab,
                            onClick = { viewModel.selectTab(tab) },
                            leadingIcon = {
                                Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            label = { Text(tab.label, maxLines = 1) },
                            modifier = Modifier.testTag("photo_tab_${tab.name.lowercase()}"),
                        )
                    }
                }
                IconButton(
                    onClick = onPickPhotoPicker,
                    modifier = Modifier.testTag("photo_inspector_import_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AddPhotoAlternate,
                        contentDescription = stringResource(R.string.action_import_photo),
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            val allowScrollPanel = hasPhoto || state.activeTab == PhotoToolTab.COLLAGE
            Column(
                modifier = if (allowScrollPanel) {
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                } else {
                    Modifier.fillMaxWidth()
                },
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
            if (state.activeTab == PhotoToolTab.COLLAGE) {
                CollagePanel(
                    collage = state.collageState,
                    selectedSlotId = state.selectedCollageSlotId,
                    isLoadingCollage = state.isLoadingCollage,
                    isExportingCollage = state.isExportingCollage,
                    hasActiveWatermark = state.editState.watermark.isActive,
                    onPickPhotos = onPickCollagePhotos,
                    onSelectLayout = viewModel::setCollageLayout,
                    onSpacingChange = viewModel::updateCollageSpacingLive,
                    onCornerRadiusChange = viewModel::updateCollageCornerRadiusLive,
                    onBackgroundColorChange = viewModel::setCollageBackgroundColor,
                    onToggleWatermark = viewModel::toggleCollageWatermark,
                    onResetSlotPosition = viewModel::resetCollageSlotPosition,
                    onClearCollage = viewModel::clearCollage,
                    onExportCollage = { viewModel.exportCollageToGallery() },
                )
            } else if (!hasPhoto) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Load a JPEG, PNG, or WebP photo to unlock controls.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onPickPhotoPicker) { Text("Import") }
                }
            } else {
                when (state.activeTab) {
                    PhotoToolTab.CROP -> if (cropUnlocked) {
                        CropAndTransformPanel(
                            editState = state.editState,
                            onSelectAspect = viewModel::selectCropAspectPreset,
                            onRotateLeft = viewModel::rotateLeft90,
                            onRotateRight = viewModel::rotateRight90,
                            onFlipHorizontal = viewModel::toggleFlipHorizontal,
                            onFlipVertical = viewModel::toggleFlipVertical,
                            onStraightenLive = viewModel::updateStraightenLive,
                            onCommitDraft = viewModel::commitCurrentDraft,
                            onResetCrop = viewModel::resetCrop,
                        )
                    }

                    PhotoToolTab.ADJUST -> if (adjustUnlocked) {
                        ColorAdjustmentsPanel(
                            editState = state.editState,
                            onBrightnessLive = viewModel::updateBrightnessLive,
                            onResetBrightness = viewModel::resetBrightness,
                            onContrastLive = viewModel::updateContrastLive,
                            onResetContrast = viewModel::resetContrast,
                            onSaturationLive = viewModel::updateSaturationLive,
                            onResetSaturation = viewModel::resetSaturation,
                            onVibranceLive = viewModel::updateVibranceLive,
                            onResetVibrance = viewModel::resetVibrance,
                            onWarmthLive = viewModel::updateWarmthLive,
                            onResetWarmth = viewModel::resetWarmth,
                            onTintLive = viewModel::updateTintLive,
                            onResetTint = viewModel::resetTint,
                            onResetColorGrading = viewModel::resetColorGrading,
                            onHighlightsLive = viewModel::updateHighlightsLive,
                            onResetHighlights = viewModel::resetHighlights,
                            onShadowsLive = viewModel::updateShadowsLive,
                            onResetShadows = viewModel::resetShadows,
                            onResetHighlightsShadows = viewModel::resetHighlightsShadows,
                            onSharpnessLive = viewModel::updateSharpnessLive,
                            onResetSharpness = viewModel::resetSharpness,
                            onClarityLive = viewModel::updateClarityLive,
                            onResetClarity = viewModel::resetClarity,
                            onResetSharpnessClarity = viewModel::resetSharpnessClarity,
                            onVignetteIntensityLive = viewModel::updateVignetteIntensityLive,
                            onResetVignetteIntensity = viewModel::resetVignetteIntensity,
                            onVignetteSizeLive = viewModel::updateVignetteSizeLive,
                            onResetVignetteSize = viewModel::resetVignetteSize,
                            onVignetteSoftnessLive = viewModel::updateVignetteSoftnessLive,
                            onResetVignetteSoftness = viewModel::resetVignetteSoftness,
                            onResetVignette = viewModel::resetVignette,
                            onFilmGrainLive = viewModel::updateFilmGrainLive,
                            onResetFilmGrain = viewModel::resetFilmGrain,
                            onFilmTextureLive = viewModel::updateFilmTextureLive,
                            onResetFilmTexture = viewModel::resetFilmTexture,
                            onResetGrainAndFilm = viewModel::resetGrainAndFilm,
                            selectedHslChannel = state.selectedHslChannel,
                            onSelectHslChannel = viewModel::selectHslChannel,
                            onHslHueLive = viewModel::updateHslHueLive,
                            onHslSaturationLive = viewModel::updateHslSaturationLive,
                            onHslLuminanceLive = viewModel::updateHslLuminanceLive,
                            onResetHslHue = viewModel::resetHslHue,
                            onResetHslSaturation = viewModel::resetHslSaturation,
                            onResetHslLuminance = viewModel::resetHslLuminance,
                            onResetHslChannel = viewModel::resetHslChannel,
                            onResetAllHsl = viewModel::resetAllHsl,
                            onCommitDraft = viewModel::commitCurrentDraft,
                        )
                    }

                    PhotoToolTab.FILTERS -> if (adjustUnlocked) {
                        FiltersPanel(
                            editState = state.editState,
                            onSelectFilter = viewModel::selectFilter,
                            onResetFilter = viewModel::resetFilter,
                            onStrengthLive = viewModel::updateFilterStrengthLive,
                            onCommitDraft = viewModel::commitCurrentDraft,
                        )
                    }

                    PhotoToolTab.RED_EYE -> if (adjustUnlocked) {
                        RedEyePanel(
                            correctionCount = state.editState.redEyeCorrections.size,
                            radiusFraction = state.redEyeRadiusFraction,
                            strength = state.redEyeStrength,
                            canUndo = state.canUndo,
                            canRedo = state.canRedo,
                            onRadiusChange = viewModel::setRedEyeRadius,
                            onStrengthChange = viewModel::setRedEyeStrength,
                            onUndo = viewModel::undo,
                            onRedo = viewModel::redo,
                            onClearAll = viewModel::clearAllRedEyeCorrections,
                        )
                    }

                    PhotoToolTab.BLUR -> if (adjustUnlocked) {
                        BlurEffectPanel(
                            blur = state.editState.blur,
                            brushSizeFraction = state.blurBrushSizeFraction,
                            isEraser = state.blurIsEraser,
                            canUndo = state.canUndo,
                            canRedo = state.canRedo,
                            onSelectMode = viewModel::setBlurMode,
                            onIntensityLive = viewModel::updateBlurIntensityLive,
                            onFocusRadiusLive = viewModel::updateBlurFocusRadiusLive,
                            onBrushSizeChange = viewModel::setBlurBrushSize,
                            onSetEraser = viewModel::setBlurEraser,
                            onUndo = viewModel::undo,
                            onRedo = viewModel::redo,
                            onClearStrokes = viewModel::clearBlurStrokes,
                            onResetBlur = viewModel::resetBlur,
                            onCommitDraft = viewModel::commitCurrentDraft,
                        )
                    }

                    PhotoToolTab.TEXT -> if (adjustUnlocked) {
                        TextOverlayPanel(
                            textOverlays = state.editState.textOverlays,
                            selectedTextId = state.selectedTextId,
                            onAddText = { viewModel.addTextOverlay() },
                            onSelectText = viewModel::selectTextOverlay,
                            onTextContentChange = viewModel::updateSelectedTextContent,
                            onFontChange = viewModel::updateSelectedTextFont,
                            onSizeLive = viewModel::updateSelectedTextSizeLive,
                            onColorChange = viewModel::updateSelectedTextColor,
                            onAlignmentChange = viewModel::updateSelectedTextAlignment,
                            onToggleBold = viewModel::toggleSelectedTextBold,
                            onToggleItalic = viewModel::toggleSelectedTextItalic,
                            onRotationLive = viewModel::updateSelectedTextRotationLive,
                            onToggleBackground = viewModel::toggleSelectedTextBackground,
                            onBackgroundColorChange = viewModel::updateSelectedTextBackgroundColor,
                            onToggleShadow = viewModel::toggleSelectedTextShadow,
                            onDeleteText = viewModel::deleteTextOverlay,
                            onCommitDraft = viewModel::commitCurrentDraft,
                        )
                    }

                    PhotoToolTab.FRAME -> if (adjustUnlocked) {
                        BordersAndFramesPanel(
                            border = state.editState.border,
                            onSelectPreset = viewModel::applyFramePreset,
                            onThicknessLive = viewModel::updateBorderThicknessLive,
                            onColorChange = viewModel::updateBorderColor,
                            onCornerRadiusLive = viewModel::updateBorderCornerRadiusLive,
                            onResetBorder = viewModel::resetBorder,
                            onCommitDraft = viewModel::commitCurrentDraft,
                        )
                    }

                    PhotoToolTab.STICKERS -> if (adjustUnlocked) {
                        StickersAndShapesPanel(
                            graphicOverlays = state.editState.graphicOverlays,
                            selectedGraphicId = state.selectedGraphicId,
                            onAddSticker = viewModel::addStickerOverlay,
                            onAddShape = viewModel::addShapeOverlay,
                            onSelectGraphic = viewModel::selectGraphicOverlay,
                            onSizeLive = viewModel::updateSelectedGraphicSizeLive,
                            onRotationLive = viewModel::updateSelectedGraphicRotationLive,
                            onColorChange = viewModel::updateSelectedGraphicColor,
                            onToggleFilled = viewModel::toggleSelectedGraphicFilled,
                            onDeleteGraphic = viewModel::deleteGraphicOverlay,
                            onCommitDraft = viewModel::commitCurrentDraft,
                        )
                    }

                    PhotoToolTab.DRAW -> if (adjustUnlocked) {
                        DrawingBrushPanel(
                            brushColorArgb = state.brushColorArgb,
                            brushSizeFraction = state.brushSizeFraction,
                            brushOpacity = state.brushOpacity,
                            brushIsEraser = state.brushIsEraser,
                            strokeCount = state.editState.drawingStrokes.size,
                            canUndo = state.canUndo,
                            canRedo = state.canRedo,
                            onSelectColor = viewModel::setBrushColor,
                            onSizeChange = viewModel::setBrushSize,
                            onOpacityChange = viewModel::setBrushOpacity,
                            onSetEraser = viewModel::setBrushEraser,
                            onUndo = viewModel::undo,
                            onRedo = viewModel::redo,
                            onClearAll = viewModel::clearAllBrushStrokes,
                        )
                    }

                    PhotoToolTab.WATERMARK -> if (adjustUnlocked) {
                        WatermarkPanel(
                            watermark = state.editState.watermark,
                            hasSavedPreset = state.hasSavedWatermarkPreset,
                            onSetType = viewModel::setWatermarkType,
                            onTextChange = viewModel::updateWatermarkTextLive,
                            onImportLogo = onPickWatermarkLogo,
                            onSetPosition = viewModel::setWatermarkPosition,
                            onSizeLive = viewModel::updateWatermarkSizeLive,
                            onRotationLive = viewModel::updateWatermarkRotationLive,
                            onOpacityLive = viewModel::updateWatermarkOpacityLive,
                            onMarginLive = viewModel::updateWatermarkMarginLive,
                            onColorChange = viewModel::setWatermarkColor,
                            onFontChange = viewModel::setWatermarkFont,
                            onAlignmentChange = viewModel::setWatermarkAlignment,
                            onSavePreferred = viewModel::savePreferredWatermark,
                            onApplySaved = viewModel::loadPreferredWatermark,
                            onRemove = viewModel::removeWatermark,
                            onCommitDraft = viewModel::commitCurrentDraft,
                        )
                    }

                    PhotoToolTab.COLLAGE -> Unit

                    PhotoToolTab.RESIZE -> if (cropUnlocked) {
                        ResizePanel(
                            editState = state.editState,
                            outputWidth = state.outputWidth.takeIf { it > 0 } ?: state.previewWidth,
                            outputHeight = state.outputHeight.takeIf { it > 0 } ?: state.previewHeight,
                            onApplyScalePercent = viewModel::applyResizeScalePercent,
                            onApplyMaxEdge = viewModel::applyResizeMaxEdge,
                            onApplyCustom = viewModel::applyCustomResize,
                            onResetResize = viewModel::resetResize,
                        )
                    }
                }
            }

            if (upcomingPhotoCount > 0) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "$upcomingPhotoCount additional ${state.settings.editingMode.title} module(s) reserved for future phases",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    StudioBadge(
                        text = "PHASE 3 MVP",
                        accentColor = LocalStudioColors.current.photoAccent,
                        containerColor = LocalStudioColors.current.photoContainer,
                    )
                }
            }
            }
        }
    }
}
