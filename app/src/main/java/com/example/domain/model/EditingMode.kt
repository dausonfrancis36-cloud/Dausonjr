package com.example.domain.model

import kotlinx.serialization.Serializable

/**
 * Cumulative editing complexity tiers manually selectable by the user.
 * Higher tiers strictly preserve all tools from lower tiers.
 */
@Serializable
enum class EditingMode(
    val level: Int,
    val title: String,
    val subtitle: String,
    val summary: String,
    val bulletPoints: List<String>,
) {
    STANDARD(
        level = 1,
        title = "Standard",
        subtitle = "Essential Creative Suite",
        summary = "Core crop, basic filters, trim/split/merge, audio fades, and 1080p export essentials.",
        bulletPoints = listOf(
            "Basic editing experience.",
            "Essential creative tools.",
            "Suitable for everyday editing.",
        ),
    ),
    PROFESSIONAL(
        level = 2,
        title = "Professional",
        subtitle = "Multitrack & Precision Grading",
        summary = "All Standard tools plus layers, masks, curves, HSL, multitrack timelines, keyframes, EQ, and compression.",
        bulletPoints = listOf(
            "Everything in Standard.",
            "Advanced creative controls.",
            "More professional editing capabilities.",
        ),
    ),
    ADVANCED(
        level = 3,
        title = "Advanced",
        subtitle = "Full Mastering & Compositing",
        summary = "All Standard & Professional tools plus non-destructive RAW workflows, LUTs, motion tracking, proxy editing, and effects chains.",
        bulletPoints = listOf(
            "Everything in Professional.",
            "Maximum available editing capabilities.",
            "Advanced creative workflows.",
        ),
    );

    /**
     * Returns true when this mode grants access to features requiring [requiredMode].
     */
    fun includes(requiredMode: EditingMode): Boolean = this.level >= requiredMode.level

    companion object {
        fun fromStorageKey(value: String?): EditingMode =
            entries.firstOrNull { it.name.equals(value?.trim(), ignoreCase = true) } ?: STANDARD
    }
}
