package com.example.ui.library

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.repository.MediaLibraryRepository
import com.example.domain.model.MediaAsset
import com.example.domain.model.MediaType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class MediaLibraryUiState(
    val assets: List<MediaAsset> = emptyList(),
    val selectedFilter: MediaType? = null,
    val statusMessage: String? = null,
    val isVerifying: Boolean = false,
)

class MediaLibraryViewModel(
    private val mediaLibraryRepository: MediaLibraryRepository,
) : ViewModel() {

    private val filterFlow = MutableStateFlow<MediaType?>(null)
    private val statusFlow = MutableStateFlow<String?>(null)
    private val verifyingFlow = MutableStateFlow(false)

    val uiState: StateFlow<MediaLibraryUiState> = combine(
        mediaLibraryRepository.allAssets,
        filterFlow,
        statusFlow,
        verifyingFlow,
    ) { assets, filter, status, verifying ->
        val filtered = if (filter == null) assets else assets.filter { it.mediaType == filter }
        MediaLibraryUiState(
            assets = filtered,
            selectedFilter = filter,
            statusMessage = status,
            isVerifying = verifying,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = MediaLibraryUiState(),
    )

    fun setFilter(filter: MediaType?) {
        filterFlow.value = filter
    }

    fun importMedia(uri: Uri, mediaType: MediaType) {
        viewModelScope.launch {
            val asset = mediaLibraryRepository.importMediaUri(uri, mediaType)
            statusFlow.value = "Imported ${mediaType.label}: ${asset.displayName}"
        }
    }

    fun relinkMedia(assetId: String, newUri: Uri) {
        viewModelScope.launch {
            mediaLibraryRepository.relinkAsset(assetId, newUri)
            statusFlow.value = "Media link restored."
        }
    }

    fun verifyAllLinks() {
        viewModelScope.launch {
            verifyingFlow.value = true
            val missing = mediaLibraryRepository.verifyAssetAvailability()
            verifyingFlow.value = false
            statusFlow.value = if (missing == 0) {
                "All shared media links verified."
            } else {
                "$missing media asset(s) need relinking."
            }
        }
    }

    fun deleteAsset(assetId: String) {
        viewModelScope.launch {
            mediaLibraryRepository.deleteAsset(assetId)
            statusFlow.value = "Removed from Shared Media Library (original file untouched)."
        }
    }

    fun clearStatusMessage() {
        statusFlow.value = null
    }
}
