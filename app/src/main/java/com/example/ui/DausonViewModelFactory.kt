package com.example.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.example.di.AppContainer
import com.example.domain.model.StudioType
import com.example.ui.home.HomeViewModel
import com.example.ui.library.MediaLibraryViewModel
import com.example.ui.modes.ModeSelectionViewModel
import com.example.ui.photo.PhotoEditorViewModel
import com.example.ui.projects.ProjectsViewModel
import com.example.ui.settings.SettingsViewModel
import com.example.ui.studio.StudioWorkspaceViewModel
import com.example.ui.video.VideoTrimViewModel

class DausonViewModelFactory(
    private val container: AppContainer,
    private val initialProjectId: String? = null,
    private val initialStudioType: StudioType = StudioType.VIDEO,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = when {
        modelClass.isAssignableFrom(HomeViewModel::class.java) -> HomeViewModel(
            projectRepository = container.projectRepository,
            mediaLibraryRepository = container.mediaLibraryRepository,
            preferencesRepository = container.preferencesRepository,
            capabilityDetector = container.capabilityDetector,
        ) as T
        modelClass.isAssignableFrom(StudioWorkspaceViewModel::class.java) -> StudioWorkspaceViewModel(
            projectRepository = container.projectRepository,
            mediaLibraryRepository = container.mediaLibraryRepository,
            preferencesRepository = container.preferencesRepository,
            capabilityDetector = container.capabilityDetector,
            initialProjectId = initialProjectId,
            initialStudioType = initialStudioType,
        ) as T
        modelClass.isAssignableFrom(MediaLibraryViewModel::class.java) -> MediaLibraryViewModel(
            mediaLibraryRepository = container.mediaLibraryRepository,
        ) as T
        modelClass.isAssignableFrom(ProjectsViewModel::class.java) -> ProjectsViewModel(
            projectRepository = container.projectRepository,
            preferencesRepository = container.preferencesRepository,
            capabilityDetector = container.capabilityDetector,
        ) as T
        modelClass.isAssignableFrom(SettingsViewModel::class.java) -> SettingsViewModel(
            preferencesRepository = container.preferencesRepository,
            capabilityDetector = container.capabilityDetector,
            storageManager = container.storageManager,
        ) as T
        modelClass.isAssignableFrom(ModeSelectionViewModel::class.java) -> ModeSelectionViewModel(
            preferencesRepository = container.preferencesRepository,
            capabilityDetector = container.capabilityDetector,
            projectRepository = container.projectRepository,
            mediaLibraryRepository = container.mediaLibraryRepository,
        ) as T
        modelClass.isAssignableFrom(PhotoEditorViewModel::class.java) -> PhotoEditorViewModel(
            projectRepository = container.projectRepository,
            mediaLibraryRepository = container.mediaLibraryRepository,
            preferencesRepository = container.preferencesRepository,
            capabilityDetector = container.capabilityDetector,
            photoEngine = container.photoProcessingEngine,
            initialProjectId = initialProjectId,
            collageRenderer = container.photoCollageRenderer,
        ) as T
        modelClass.isAssignableFrom(VideoTrimViewModel::class.java) -> VideoTrimViewModel(
            context = container.applicationContext,
            projectRepository = container.projectRepository,
            mediaLibraryRepository = container.mediaLibraryRepository,
            preferencesRepository = container.preferencesRepository,
            videoTrimEngine = container.videoTrimEngine,
            initialProjectId = initialProjectId,
            capabilityDetector = container.capabilityDetector,
            thumbnailStripLoader = container.videoThumbnailStripLoader,
            videoMergeEngine = container.videoMergeEngine,
            videoRenderExportEngine = container.videoRenderExportEngine,
        ) as T
        else -> throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}
