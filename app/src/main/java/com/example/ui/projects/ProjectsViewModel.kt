package com.example.ui.projects

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.capabilities.AndroidDeviceCapabilityDetector
import com.example.data.local.preferences.StudioPreferencesRepository
import com.example.data.local.preferences.StudioSettings
import com.example.data.repository.ProjectRepository
import com.example.domain.model.DeviceCapabilities
import com.example.domain.model.ProjectStatus
import com.example.domain.model.StudioProject
import com.example.domain.model.StudioType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ProjectsUiState(
    val projects: List<StudioProject> = emptyList(),
    val selectedStudioFilter: StudioType? = null,
    val selectedStatusFilter: ProjectStatus? = null,
    val settings: StudioSettings = StudioSettings(),
    val capabilities: DeviceCapabilities? = null,
)

class ProjectsViewModel(
    private val projectRepository: ProjectRepository,
    preferencesRepository: StudioPreferencesRepository,
    private val capabilityDetector: AndroidDeviceCapabilityDetector,
) : ViewModel() {

    private val studioFilterFlow = MutableStateFlow<StudioType?>(null)
    private val statusFilterFlow = MutableStateFlow<ProjectStatus?>(null)
    private val capabilitiesFlow = MutableStateFlow<DeviceCapabilities?>(null)

    val uiState: StateFlow<ProjectsUiState> = combine(
        projectRepository.allProjects,
        studioFilterFlow,
        statusFilterFlow,
        preferencesRepository.settingsFlow,
        capabilitiesFlow,
    ) { allProjects, studioFilter, statusFilter, settings, caps ->
        val filtered = allProjects.filter { project ->
            val matchesStudio = studioFilter == null || project.studioType == studioFilter
            val matchesStatus = statusFilter == null || project.status == statusFilter
            matchesStudio && matchesStatus
        }
        ProjectsUiState(
            projects = filtered,
            selectedStudioFilter = studioFilter,
            selectedStatusFilter = statusFilter,
            settings = settings,
            capabilities = caps,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = ProjectsUiState(),
    )

    init {
        viewModelScope.launch {
            capabilitiesFlow.value = capabilityDetector.inspectCapabilities()
        }
    }

    fun setStudioFilter(studioType: StudioType?) {
        studioFilterFlow.value = studioType
    }

    fun setStatusFilter(status: ProjectStatus?) {
        statusFilterFlow.value = status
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

    fun updateStatus(projectId: String, status: ProjectStatus) {
        viewModelScope.launch {
            projectRepository.updateProjectStatus(projectId, status)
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
