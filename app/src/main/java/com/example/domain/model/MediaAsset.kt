package com.example.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class MediaType(val label: String) {
    PHOTO("Photo"),
    VIDEO("Video"),
    AUDIO("Audio");

    companion object {
        fun fromStorageKey(value: String?): MediaType =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: PHOTO
    }
}

@Serializable
enum class AssetAvailability {
    READY,
    MISSING_ORIGINAL,
}

data class MediaAsset(
    val id: String,
    val displayName: String,
    val sourceUri: String,
    val localManagedPath: String?,
    val mediaType: MediaType,
    val mimeType: String,
    val fileSizeBytes: Long,
    val width: Int = 0,
    val height: Int = 0,
    val durationMs: Long = 0L,
    val sampleRateHz: Int = 0,
    val availability: AssetAvailability = AssetAvailability.READY,
    val importedAtMillis: Long,
) {
    val resolutionLabel: String
        get() = if (width > 0 && height > 0) "${width}x${height}" else ""

    val effectiveUriString: String
        get() = localManagedPath ?: sourceUri
}
