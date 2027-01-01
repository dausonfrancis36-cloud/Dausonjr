package com.example.domain.model

import kotlinx.serialization.Serializable

/**
 * Versioned serialized project document stored independently from source media files.
 * [schemaVersion] enables non-breaking future migrations as Photo, Video, and Audio engines expand.
 */
@Serializable
data class ProjectManifest(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val projectId: String,
    val studioType: StudioType,
    val createdInMode: EditingMode = EditingMode.STANDARD,
    val targetWidth: Int = 1920,
    val targetHeight: Int = 1080,
    val targetFps: Int = 30,
    val audioSampleRateHz: Int = 48_000,
    val linkedAssetIds: List<String> = emptyList(),
    val videoTrackCount: Int = if (studioType == StudioType.VIDEO || studioType == StudioType.UNIFIED) 1 else 0,
    val audioTrackCount: Int = if (studioType == StudioType.PHOTO) 0 else 1,
    val photoLayerCount: Int = if (studioType == StudioType.PHOTO || studioType == StudioType.UNIFIED) 1 else 0,
    val useProxyMedia: Boolean = false,
    val notes: String = "",
    val photoState: PhotoEditState? = null,
    val videoTimelineState: com.example.domain.video.VideoTimelineState? = null,
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
    }
}

@Serializable
enum class ProjectStatus(val label: String) {
    DRAFT("Draft"),
    IN_PROGRESS("In Progress"),
    READY("Ready"),
    ARCHIVED("Archived");

    companion object {
        fun fromStorageKey(value: String?): ProjectStatus =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: DRAFT
    }
}

data class StudioProject(
    val id: String,
    val name: String,
    val studioType: StudioType,
    val lastOpenedMode: EditingMode,
    val status: ProjectStatus = ProjectStatus.DRAFT,
    val manifest: ProjectManifest,
    val thumbnailUri: String?,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    val lastAutosavedAtMillis: Long,
    val isRecoveredDraft: Boolean = false,
)
