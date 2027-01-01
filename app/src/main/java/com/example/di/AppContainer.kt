package com.example.di

import android.content.Context
import com.example.data.local.capabilities.AndroidDeviceCapabilityDetector
import com.example.data.local.db.DausonDatabase
import com.example.data.local.preferences.StudioPreferencesRepository
import com.example.data.local.storage.LocalStorageManager
import com.example.data.photo.PhotoCollageRenderer
import com.example.data.photo.PhotoProcessingEngine
import com.example.data.repository.MediaLibraryRepository
import com.example.data.repository.ProjectRepository
import com.example.data.video.VideoTrimEngine

/**
 * Lightweight manual dependency container scoped to the Application lifecycle.
 */
class AppContainer(context: Context) {
    val applicationContext: Context = context.applicationContext
    private val appContext = applicationContext

    val database: DausonDatabase by lazy { DausonDatabase.create(appContext) }
    val storageManager: LocalStorageManager by lazy { LocalStorageManager(appContext) }
    val capabilityDetector: AndroidDeviceCapabilityDetector by lazy {
        AndroidDeviceCapabilityDetector(appContext)
    }
    val preferencesRepository: StudioPreferencesRepository by lazy {
        StudioPreferencesRepository(appContext)
    }
    val projectRepository: ProjectRepository by lazy {
        ProjectRepository(
            projectDao = database.projectDao(),
            storageManager = storageManager,
        )
    }
    val mediaLibraryRepository: MediaLibraryRepository by lazy {
        MediaLibraryRepository(
            context = appContext,
            mediaAssetDao = database.mediaAssetDao(),
            storageManager = storageManager,
        )
    }
    val photoProcessingEngine: PhotoProcessingEngine by lazy {
        PhotoProcessingEngine(appContext)
    }
    val photoCollageRenderer: PhotoCollageRenderer by lazy {
        PhotoCollageRenderer(appContext, photoProcessingEngine)
    }
    val videoTrimEngine: VideoTrimEngine by lazy {
        VideoTrimEngine(appContext)
    }
    val videoMergeEngine: com.example.data.video.VideoMergeEngine by lazy {
        com.example.data.video.VideoMergeEngine(appContext)
    }
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    val videoRenderExportEngine: com.example.data.video.VideoRenderExportEngine by lazy {
        com.example.data.video.VideoRenderExportEngine(
            context = appContext,
            losslessTrimEngine = videoTrimEngine,
            losslessMergeEngine = videoMergeEngine,
        )
    }
    val videoThumbnailStripLoader: com.example.data.video.VideoThumbnailStripLoader by lazy {
        com.example.data.video.VideoThumbnailStripLoader(appContext)
    }
}
