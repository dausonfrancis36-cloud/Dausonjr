package com.example.ui.modes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.capabilities.AndroidDeviceCapabilityDetector
import com.example.data.local.preferences.StudioPreferencesRepository
import com.example.data.local.preferences.StudioSettings
import com.example.data.repository.MediaLibraryRepository
import com.example.data.repository.ProjectRepository
import com.example.domain.model.DeviceCapabilities
import com.example.domain.model.EditingMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ModeSelectionUiState(
    val settings: StudioSettings = StudioSettings(),
    val capabilities: DeviceCapabilities? = null,
    val projectCount: Int = 0,
    val mediaCount: Int = 0,
    val isRefreshingCapabilities: Boolean = false,
    val confirmationMessage: String? = null,
    val errorMessage: String? = null,
)

class ModeSelectionViewModel(
    private val preferencesRepository: StudioPreferencesRepository,
    private val capabilityDetector: AndroidDeviceCapabilityDetector,
    private val projectRepository: ProjectRepository,
    private val mediaLibraryRepository: MediaLibraryRepository,
) : ViewModel() {

    private val capabilitiesFlow = MutableStateFlow<DeviceCapabilities?>(null)
    private val refreshingFlow = MutableStateFlow(false)
    private val confirmationFlow = MutableStateFlow<String?>(null)
    private val errorFlow = MutableStateFlow<String?>(null)

    val uiState: StateFlow<ModeSelectionUiState> = combine(
        preferencesRepository.settingsFlow,
        capabilitiesFlow,
        projectRepository.allProjects,
        mediaLibraryRepository.allAssets,
        refreshingFlow,
        confirmationFlow,
        errorFlow,
    ) { values ->
        val settings = values[0] as StudioSettings
        val caps = values[1] as DeviceCapabilities?
        @Suppress("UNCHECKED_CAST")
        val projects = values[2] as List<*>
        @Suppress("UNCHECKED_CAST")
        val assets = values[3] as List<*>
        val refreshing = values[4] as Boolean
        val confirmation = values[5] as String?
        val error = values[6] as String?

        ModeSelectionUiState(
            settings = settings,
            capabilities = caps,
            projectCount = projects.size,
            mediaCount = assets.size,
            isRefreshingCapabilities = refreshing,
            confirmationMessage = confirmation,
            errorMessage = error,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = ModeSelectionUiState(),
    )

    init {
        refreshDiagnostics()
    }

    fun selectMode(mode: EditingMode) {
        viewModelScope.launch {
            errorFlow.value = null
            val previousMode = uiState.value.settings.editingMode
            val result = preferencesRepository.setEditingMode(mode)
            if (result.isSuccess) {
                val projects = uiState.value.projectCount
                val media = uiState.value.mediaCount
                confirmationFlow.value = if (previousMode == mode) {
                    "${mode.title} mode is active. $projects project(s) and $media media asset(s) remain intact."
                } else {
                    "Switched from ${previousMode.title} to ${mode.title} mode. $projects project(s) and $media media asset(s) preserved."
                }
            } else {
                val reason = result.exceptionOrNull()?.localizedMessage ?: "Preference storage unavailable"
                errorFlow.value = "Failed to save ${mode.title} mode preference: $reason"
            }
        }
    }

    fun setProxyEditing(enabled: Boolean) {
        viewModelScope.launch {
            errorFlow.value = null
            val result = preferencesRepository.setProxyEditingEnabled(enabled)
            if (result.isSuccess) {
                confirmationFlow.value = if (enabled) {
                    "Default Proxy Editing enabled to optimize RAM headroom."
                } else {
                    "Default Proxy Editing disabled."
                }
            } else {
                errorFlow.value = "Could not update Proxy Editing setting."
            }
        }
    }

    fun refreshDiagnostics() {
        viewModelScope.launch {
            refreshingFlow.value = true
            capabilitiesFlow.value = capabilityDetector.inspectCapabilities()
            refreshingFlow.value = false
        }
    }

    fun clearFeedback() {
        confirmationFlow.value = null
        errorFlow.value = null
    }
}
