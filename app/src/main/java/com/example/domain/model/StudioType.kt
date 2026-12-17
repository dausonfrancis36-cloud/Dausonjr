package com.example.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class StudioType(
    val label: String,
    val shortTag: String,
    val description: String,
) {
    PHOTO(
        label = "Photo Studio",
        shortTag = "PHOTO",
        description = "Non-destructive image canvas, color grading, layers, and export.",
    ),
    VIDEO(
        label = "Video Studio",
        shortTag = "VIDEO",
        description = "Multi-track timeline, transitions, keyframes, and hardware render.",
    ),
    AUDIO(
        label = "Audio Studio",
        shortTag = "AUDIO",
        description = "Waveform workspace, multi-track mixing, EQ, and dynamics.",
    ),
    UNIFIED(
        label = "Unified Project",
        shortTag = "SUITE",
        description = "Cross-studio project combining photo, video, and audio assets.",
    );

    companion object {
        fun fromStorageKey(value: String?): StudioType =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: VIDEO
    }
}
