package com.example.ui.studio

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.capabilities.AndroidDeviceCapabilityDetector
import com.example.data.local.preferences.StudioPreferencesRepository
import com.example.data.local.preferences.StudioSettings
import com.example.data.repository.MediaImportResult
import com.example.data.repository.MediaLibraryRepository
import com.example.data.repository.ProjectRepository
import com.example.domain.model.DeviceCapabilities
import com.example.domain.model.EditingMode
import com.example.domain.model.MediaAsset
import com.example.domain.model.MediaType
import com.example.domain.model.StudioProject
import com.example.domain.model.StudioType
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class StudioWorkspaceUiState(
    val activeStudio: StudioType = StudioType.VIDEO,
    val activeProject: StudioProject? = null,
    val studioProjects: List<StudioProject> = emptyList(),
    val linkedAssets: List<MediaAsset> = emptyList(),
    val libraryAssets: List<MediaAsset> = emptyList(),
    val settings: StudioSettings = StudioSettings(),
    val capabilities: DeviceCapabilities? = null,
    val statusMessage: String? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class StudioWorkspaceViewModel(
    private val projectRepository: ProjectRepository,
    private val mediaLibraryRepository: MediaLibraryRepository,
    private val preferencesRepository: StudioPreferencesRepository,
    private val capabilityDetector: AndroidDeviceCapabilityDetector,
    initialProjectId: String?,
    initialStudioType: StudioType,
) : ViewModel() {

    private val activeStudioFlow = MutableStateFlow(initialStudioType)
    private val selectedProjectIdFlow = MutableStateFlow(initialProjectId)
    private val capabilitiesFlow = MutableStateFlow<DeviceCapabilities?>(null)
    private val statusMessageFlow = MutableStateFlow<String?>(null)

    private val activeProjectFlow = selectedProjectIdFlow.flatMapLatest { projectId ->
        if (projectId == null) flowOf(null) else projectRepository.observeProject(projectId)
    }

    private val linkedAssetsFlow = selectedProjectIdFlow.flatMapLatest { projectId ->
        if (projectId == null) flowOf(emptyList()) else projectRepository.observeLinkedAssets(projectId)
    }

    val uiState: StateFlow<StudioWorkspaceUiState> = combine(
        activeStudioFlow,
        activeProjectFlow,
        projectRepository.allProjects,
        linkedAssetsFlow,
        mediaLibraryRepository.allAssets,
        preferencesRepository.settingsFlow,
        capabilitiesFlow,
        statusMessageFlow,
    ) { values ->
        val studio = values[0] as StudioType
        val activeProject = values[1] as StudioProject?
        @Suppress("UNCHECKED_CAST")
        val allProjects = values[2] as List<StudioProject>
        @Suppress("UNCHECKED_CAST")
        val linked = values[3] as List<MediaAsset>
        @Suppress("UNCHECKED_CAST")
        val library = values[4] as List<MediaAsset>
        val settings = values[5] as StudioSettings
        val caps = values[6] as DeviceCapabilities?
        val status = values[7] as String?

        val effectiveStudio = activeProject?.studioType ?: studio
        val filteredProjects = allProjects.filter {
            it.studioType == effectiveStudio || it.studioType == StudioType.UNIFIED
        }

        StudioWorkspaceUiState(
            activeStudio = effectiveStudio,
            activeProject = activeProject,
            studioProjects = filteredProjects,
            linkedAssets = linked,
            libraryAssets = library,
            settings = settings,
            capabilities = caps,
            statusMessage = status,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = StudioWorkspaceUiState(activeStudio = initialStudioType),
    )

    init {
        viewModelScope.launch {
            capabilitiesFlow.value = capabilityDetector.inspectCapabilities()
        }
    }

    fun switchStudio(studioType: StudioType) {
        activeStudioFlow.value = studioType
        if (uiState.value.activeProject?.studioType != studioType) {
            selectedProjectIdFlow.value = null
        }
    }

    fun openProject(projectId: String) {
        selectedProjectIdFlow.value = projectId
    }

    fun closeActiveProject() {
        selectedProjectIdFlow.value = null
    }

    fun selectEditingMode(mode: EditingMode) {
        viewModelScope.launch {
            val result = preferencesRepository.setEditingMode(mode)
            statusMessageFlow.value = if (result.isSuccess) {
                "Switched to ${mode.title} mode. Project and linked media preserved."
            } else {
                "Failed to save ${mode.title} mode preference."
            }
        }
    }

    fun createProjectAndOpen(
        name: String,
        studioType: StudioType,
        width: Int,
        height: Int,
        fps: Int,
        useProxy: Boolean,
    ) {
        viewModelScope.launch {
            val created = projectRepository.createProject(
                name = name,
                studioType = studioType,
                currentMode = uiState.value.settings.editingMode,
                targetWidth = width,
                targetHeight = height,
                targetFps = fps,
                useProxyMedia = useProxy,
            )
            activeStudioFlow.value = created.studioType
            selectedProjectIdFlow.value = created.id
            statusMessageFlow.value = "Project '${created.name}' initialized (Schema v${created.manifest.schemaVersion})."
        }
    }

    fun importAndLinkMedia(uri: Uri, mediaType: MediaType) {
        val projectId = selectedProjectIdFlow.value ?: return
        viewModelScope.launch {
            when (val result = mediaLibraryRepository.importMediaUriSafe(uri, mediaType)) {
                is MediaImportResult.Success -> {
                    projectRepository.linkAssetToProject(projectId, result.asset)
                    statusMessageFlow.value = "Imported & linked '${result.asset.displayName}'."
                }
                is MediaImportResult.UnsupportedType -> {
                    statusMessageFlow.value = "Unsupported ${mediaType.label.lowercase()} format (${result.detectedMime})."
                }
                is MediaImportResult.Error -> {
                    statusMessageFlow.value = "Import failed: ${result.message}"
                }
            }
        }
    }

    fun linkExistingAsset(asset: MediaAsset) {
        val projectId = selectedProjectIdFlow.value ?: return
        viewModelScope.launch {
            projectRepository.linkAssetToProject(projectId, asset)
            statusMessageFlow.value = "Linked '${asset.displayName}' to project."
        }
    }

    fun unlinkAsset(assetId: String) {
        val projectId = selectedProjectIdFlow.value ?: return
        viewModelScope.launch {
            projectRepository.unlinkAssetFromProject(projectId, assetId)
            statusMessageFlow.value = "Asset removed from project bin."
        }
    }

    fun saveProjectSnapshot() {
        val project = uiState.value.activeProject ?: return
        viewModelScope.launch {
            projectRepository.saveProjectManifest(
                projectId = project.id,
                manifest = project.manifest,
                openedInMode = uiState.value.settings.editingMode,
                isAutosave = true,
            )
            statusMessageFlow.value = "Project manifest autosaved locally (v${project.manifest.schemaVersion})."
        }
    }

    fun clearStatusMessage() {
        statusMessageFlow.value = null
    }
}
