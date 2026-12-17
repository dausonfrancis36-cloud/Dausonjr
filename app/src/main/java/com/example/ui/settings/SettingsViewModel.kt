package com.example.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.capabilities.AndroidDeviceCapabilityDetector
import com.example.data.local.preferences.StudioPreferencesRepository
import com.example.data.local.preferences.StudioSettings
import com.example.data.local.storage.LocalStorageManager
import com.example.data.local.storage.StorageStats
import com.example.domain.model.DeviceCapabilities
import com.example.domain.model.EditingMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SettingsUiState(
    val settings: StudioSettings = StudioSettings(),
    val capabilities: DeviceCapabilities? = null,
    val storageStats: StorageStats = StorageStats(0L, 0L, 0L),
    val isRefreshing: Boolean = false,
    val statusMessage: String? = null,
)

class SettingsViewModel(
    private val preferencesRepository: StudioPreferencesRepository,
    private val capabilityDetector: AndroidDeviceCapabilityDetector,
    private val storageManager: LocalStorageManager,
) : ViewModel() {

    private val capabilitiesFlow = MutableStateFlow<DeviceCapabilities?>(null)
    private val storageFlow = MutableStateFlow(StorageStats(0L, 0L, 0L))
    private val refreshingFlow = MutableStateFlow(false)
    private val statusFlow = MutableStateFlow<String?>(null)

    val uiState: StateFlow<SettingsUiState> = combine(
        preferencesRepository.settingsFlow,
        capabilitiesFlow,
        storageFlow,
        refreshingFlow,
        statusFlow,
    ) { settings, caps, storage, refreshing, status ->
        SettingsUiState(
            settings = settings,
            capabilities = caps,
            storageStats = storage,
            isRefreshing = refreshing,
            statusMessage = status,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = SettingsUiState(),
    )

    init {
        refreshDiagnostics()
    }

    fun refreshDiagnostics() {
        viewModelScope.launch {
            refreshingFlow.value = true
            capabilitiesFlow.value = capabilityDetector.inspectCapabilities()
            storageFlow.value = storageManager.computeStorageStats()
            refreshingFlow.value = false
        }
    }

    fun setEditingMode(mode: EditingMode) {
        viewModelScope.launch {
            preferencesRepository.setEditingMode(mode)
            statusFlow.value = "Editing mode changed to ${mode.title}. Existing projects preserved."
        }
    }

    fun setDarkTheme(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setDarkThemeEnabled(enabled)
        }
    }

    fun setProxyEditing(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setProxyEditingEnabled(enabled)
        }
    }

    fun setAutosave(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setAutosaveEnabled(enabled)
        }
    }

    fun clearCaches() {
        viewModelScope.launch {
            storageFlow.value = storageManager.clearCaches()
            statusFlow.value = "Cleared proxy & temporary caches."
        }
    }

    fun clearStatusMessage() {
        statusFlow.value = null
    }
}
