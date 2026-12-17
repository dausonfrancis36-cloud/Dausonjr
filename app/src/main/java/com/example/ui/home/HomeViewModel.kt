package com.example.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.capabilities.AndroidDeviceCapabilityDetector
import com.example.data.local.preferences.StudioPreferencesRepository
import com.example.data.local.preferences.StudioSettings
import com.example.data.repository.MediaLibraryRepository
import com.example.data.repository.ProjectRepository
import com.example.domain.model.DeviceCapabilities
import com.example.domain.model.EditingMode
import com.example.domain.model.MediaAsset
import com.example.domain.model.StudioProject
import com.example.domain.model.StudioType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HomeUiState(
    val projects: List<StudioProject> = emptyList(),
    val mediaCount: Int = 0,
    val settings: StudioSettings = StudioSettings(),
    val capabilities: DeviceCapabilities? = null,
    val isScanningDevice: Boolean = true,
)

class HomeViewModel(
    private val projectRepository: ProjectRepository,
    private val mediaLibraryRepository: MediaLibraryRepository,
    private val preferencesRepository: StudioPreferencesRepository,
    private val capabilityDetector: AndroidDeviceCapabilityDetector,
) : ViewModel() {

    private val capabilitiesState = MutableStateFlow<DeviceCapabilities?>(null)
    private val scanningState = MutableStateFlow(true)

    val uiState: StateFlow<HomeUiState> = combine(
        projectRepository.allProjects,
        mediaLibraryRepository.allAssets,
        preferencesRepository.settingsFlow,
        capabilitiesState,
        scanningState,
    ) { projects: List<StudioProject>, assets: List<MediaAsset>, settings: StudioSettings, caps: DeviceCapabilities?, scanning: Boolean ->
        HomeUiState(
            projects = projects,
            mediaCount = assets.size,
            settings = settings,
            capabilities = caps,
            isScanningDevice = scanning,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = HomeUiState(),
    )

    init {
        refreshDeviceCapabilities()
    }

    fun refreshDeviceCapabilities() {
        viewModelScope.launch {
            scanningState.value = true
            capabilitiesState.value = capabilityDetector.inspectCapabilities()
            scanningState.value = false
        }
    }

    fun selectEditingMode(mode: EditingMode) {
        viewModelScope.launch {
            preferencesRepository.setEditingMode(mode)
        }
    }

    fun createProject(
        name: String,
        studioType: StudioType,
        width: Int,
        height: Int,
        fps: Int,
        useProxy: Boolean,
        onCreated: (StudioProject) -> Unit,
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
            onCreated(created)
        }
    }

    fun renameProject(projectId: String, newName: String) {
        viewModelScope.launch {
            projectRepository.renameProject(projectId, newName)
        }
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch {
            projectRepository.deleteProject(projectId)
        }
    }
}
