package com.example.domain.capabilities

import com.example.domain.model.CapabilityWarning
import com.example.domain.model.DeviceCapabilities
import com.example.domain.model.EditingMode
import com.example.domain.model.PerformanceTier
import com.example.domain.model.StudioType
import com.example.domain.model.WarningSeverity

enum class StudioFeature(val id: String) {
    PHOTO_CROP_ROTATE("photo_crop_rotate"),
    PHOTO_BASIC_ADJUSTMENTS("photo_basic_adjustments"),
    PHOTO_TEXT_OVERLAYS("photo_text_overlays"),
    PHOTO_LAYERS_MASKS("photo_layers_masks"),
    PHOTO_CURVES_HSL("photo_curves_hsl"),
    PHOTO_RAW_NONDESTRUCTIVE("photo_raw_nondestructive"),
    VIDEO_TRIM_SPLIT_MERGE("video_trim_split_merge"),
    VIDEO_BASIC_EXPORT("video_basic_export"),
    VIDEO_MULTITRACK_KEYFRAMES("video_multitrack_keyframes"),
    VIDEO_COLOR_AUDIO_MIX("video_color_audio_mix"),
    VIDEO_COMPOSITING_LUT_PROXY("video_compositing_lut_proxy"),
    AUDIO_TRIM_MERGE_FADES("audio_trim_merge_fades"),
    AUDIO_MULTITRACK_EQ_FX("audio_multitrack_eq_fx"),
    AUDIO_AUTOMATION_CHAINS("audio_automation_chains"),
}

data class StudioToolDescriptor(
    val feature: StudioFeature,
    val title: String,
    val description: String,
    val studioType: StudioType,
    val requiredMode: EditingMode,
    val targetPhaseLabel: String,
    val isAvailableNow: Boolean = false,
) {
    val id: String get() = feature.id
}

data class FeatureAccessState(
    val feature: StudioFeature,
    val descriptor: StudioToolDescriptor,
    val unlockedByMode: Boolean,
    val implementedInCurrentBuild: Boolean,
) {
    val isUsableNow: Boolean
        get() = unlockedByMode && implementedInCurrentBuild
}

/**
 * Centralized, reusable feature-access system across Standard, Professional, and Advanced modes.
 * Evaluates cumulative tool access and hardware suitability without blocking manual user mode choice.
 */
object FeatureGate {

    val allStudioTools: List<StudioToolDescriptor> = listOf(
        // PHOTO STUDIO — STANDARD
        StudioToolDescriptor(
            feature = StudioFeature.PHOTO_CROP_ROTATE,
            title = "Crop, Rotate & Resize",
            description = "Aspect presets, freeform crop, 90°/straighten rotation, flip, and resize.",
            studioType = StudioType.PHOTO,
            requiredMode = EditingMode.STANDARD,
            targetPhaseLabel = "Phase 3 · Photo MVP",
            isAvailableNow = true,
        ),
        StudioToolDescriptor(
            feature = StudioFeature.PHOTO_BASIC_ADJUSTMENTS,
            title = "Color Adjustments & Filters",
            description = "Brightness, contrast, saturation, warmth, tint, and creative filter presets.",
            studioType = StudioType.PHOTO,
            requiredMode = EditingMode.STANDARD,
            targetPhaseLabel = "Phase 3 · Photo MVP",
            isAvailableNow = true,
        ),
        StudioToolDescriptor(
            feature = StudioFeature.PHOTO_TEXT_OVERLAYS,
            title = "Text & Basic Overlays",
            description = "Clean typographic callouts and simple graphic stamps.",
            studioType = StudioType.PHOTO,
            requiredMode = EditingMode.STANDARD,
            targetPhaseLabel = "Phase 4 · Photo Expansion",
            isAvailableNow = false,
        ),

        // PHOTO STUDIO — PROFESSIONAL
        StudioToolDescriptor(
            feature = StudioFeature.PHOTO_LAYERS_MASKS,
            title = "Layers, Masks & Blend Modes",
            description = "Multi-layer stack with alpha masks and blend compositing.",
            studioType = StudioType.PHOTO,
            requiredMode = EditingMode.PROFESSIONAL,
            targetPhaseLabel = "Phase 4 · Pro Photo",
        ),
        StudioToolDescriptor(
            feature = StudioFeature.PHOTO_CURVES_HSL,
            title = "Curves, HSL & Retouching",
            description = "RGB/Luma tone curves, selective hue/sat/lum, and spot retouch.",
            studioType = StudioType.PHOTO,
            requiredMode = EditingMode.PROFESSIONAL,
            targetPhaseLabel = "Phase 4 · Pro Photo",
        ),

        // PHOTO STUDIO — ADVANCED
        StudioToolDescriptor(
            feature = StudioFeature.PHOTO_RAW_NONDESTRUCTIVE,
            title = "Non-Destructive Graph & RAW Workflow",
            description = "Full adjustment stack history, advanced masking, and DNG/RAW color management.",
            studioType = StudioType.PHOTO,
            requiredMode = EditingMode.ADVANCED,
            targetPhaseLabel = "Phase 8 · Advanced",
        ),

        // VIDEO STUDIO — STANDARD
        StudioToolDescriptor(
            feature = StudioFeature.VIDEO_TRIM_SPLIT_MERGE,
            title = "Trim, Split, Merge & Timeline",
            description = "Single-track precision timeline cuts, text overlays, and offline music.",
            studioType = StudioType.VIDEO,
            requiredMode = EditingMode.STANDARD,
            targetPhaseLabel = "Phase 5 · Video MVP",
            isAvailableNow = false,
        ),
        StudioToolDescriptor(
            feature = StudioFeature.VIDEO_BASIC_EXPORT,
            title = "Filters, Audio Mix & Hardware Export",
            description = "Essential color adjustments, audio fades, and verified 720p/1080p MP4 export.",
            studioType = StudioType.VIDEO,
            requiredMode = EditingMode.STANDARD,
            targetPhaseLabel = "Phase 5 · Video MVP",
            isAvailableNow = false,
        ),

        // VIDEO STUDIO — PROFESSIONAL
        StudioToolDescriptor(
            feature = StudioFeature.VIDEO_MULTITRACK_KEYFRAMES,
            title = "Multitrack Timeline & Keyframes",
            description = "Dynamic video/audio tracks, speed ramping, chroma key, and keyframes.",
            studioType = StudioType.VIDEO,
            requiredMode = EditingMode.PROFESSIONAL,
            targetPhaseLabel = "Phase 6 · Pro Video",
        ),
        StudioToolDescriptor(
            feature = StudioFeature.VIDEO_COLOR_AUDIO_MIX,
            title = "Color Grading & Audio Mixing",
            description = "Scopes-assisted grading, advanced transitions, and multi-bus audio levels.",
            studioType = StudioType.VIDEO,
            requiredMode = EditingMode.PROFESSIONAL,
            targetPhaseLabel = "Phase 6 · Pro Video",
        ),

        // VIDEO STUDIO — ADVANCED
        StudioToolDescriptor(
            feature = StudioFeature.VIDEO_COMPOSITING_LUT_PROXY,
            title = "Motion Tracking, LUTs & Proxy Pipeline",
            description = "Nested sequences, advanced masks, 3D LUT grading, proxy media, and custom render controls.",
            studioType = StudioType.VIDEO,
            requiredMode = EditingMode.ADVANCED,
            targetPhaseLabel = "Phase 8 · Advanced",
        ),

        // AUDIO STUDIO — STANDARD
        StudioToolDescriptor(
            feature = StudioFeature.AUDIO_TRIM_MERGE_FADES,
            title = "Trim, Split, Merge & Fades",
            description = "Essential audio clip cuts, volume gain, fade-in/out, and WAV/AAC export.",
            studioType = StudioType.AUDIO,
            requiredMode = EditingMode.STANDARD,
            targetPhaseLabel = "Phase 7 · Audio Engine",
        ),

        // AUDIO STUDIO — PROFESSIONAL
        StudioToolDescriptor(
            feature = StudioFeature.AUDIO_MULTITRACK_EQ_FX,
            title = "Multitrack Waveform, EQ & Dynamics",
            description = "Parametric equalizer, noise reduction, compressor, reverb, and mixdown.",
            studioType = StudioType.AUDIO,
            requiredMode = EditingMode.PROFESSIONAL,
            targetPhaseLabel = "Phase 7 · Audio Engine",
        ),

        // AUDIO STUDIO — ADVANCED
        StudioToolDescriptor(
            feature = StudioFeature.AUDIO_AUTOMATION_CHAINS,
            title = "Automation Lanes & Pro FX Chains",
            description = "Keyframed volume/pan automation, routing buses, and multi-stage mastering chains.",
            studioType = StudioType.AUDIO,
            requiredMode = EditingMode.ADVANCED,
            targetPhaseLabel = "Phase 8 · Advanced",
        ),
    )

    private val toolsByFeature: Map<StudioFeature, StudioToolDescriptor> =
        allStudioTools.associateBy { it.feature }

    fun hasModeAccess(feature: StudioFeature, currentMode: EditingMode): Boolean {
        val descriptor = toolsByFeature[feature] ?: return false
        return currentMode.includes(descriptor.requiredMode)
    }

    fun getFeatureAccess(feature: StudioFeature, currentMode: EditingMode): FeatureAccessState {
        val descriptor = toolsByFeature.getValue(feature)
        return FeatureAccessState(
            feature = feature,
            descriptor = descriptor,
            unlockedByMode = currentMode.includes(descriptor.requiredMode),
            implementedInCurrentBuild = descriptor.isAvailableNow,
        )
    }

    fun accessMatrixForStudio(
        studioType: StudioType,
        currentMode: EditingMode,
    ): List<FeatureAccessState> {
        val filtered = if (studioType == StudioType.UNIFIED) {
            allStudioTools
        } else {
            allStudioTools.filter { it.studioType == studioType }
        }
        return filtered.map { descriptor ->
            FeatureAccessState(
                feature = descriptor.feature,
                descriptor = descriptor,
                unlockedByMode = currentMode.includes(descriptor.requiredMode),
                implementedInCurrentBuild = descriptor.isAvailableNow,
            )
        }
    }

    fun toolsForStudio(
        studioType: StudioType,
        currentMode: EditingMode,
    ): List<StudioToolDescriptor> {
        val studioFiltered = if (studioType == StudioType.UNIFIED) {
            allStudioTools
        } else {
            allStudioTools.filter { it.studioType == studioType }
        }
        return studioFiltered.filter { currentMode.includes(it.requiredMode) }
    }

    fun lockedToolsForStudio(
        studioType: StudioType,
        currentMode: EditingMode,
    ): List<StudioToolDescriptor> {
        val studioFiltered = if (studioType == StudioType.UNIFIED) {
            allStudioTools
        } else {
            allStudioTools.filter { it.studioType == studioType }
        }
        return studioFiltered.filter { !currentMode.includes(it.requiredMode) }
    }

    fun evaluateModeCompatibilityWarnings(
        mode: EditingMode,
        capabilities: DeviceCapabilities?,
    ): List<CapabilityWarning> {
        if (capabilities == null) return emptyList()
        val warnings = mutableListOf<CapabilityWarning>()
        warnings.addAll(capabilities.warnings)

        if (mode == EditingMode.ADVANCED && capabilities.performanceTier == PerformanceTier.ENTRY) {
            warnings.add(
                CapabilityWarning(
                    id = "mode_advanced_entry_device",
                    title = "Advanced Mode on Entry Hardware (${capabilities.totalRamMb} MB RAM)",
                    message = "You can still use Advanced mode, though complex RAW stacks and multi-layer 1080p timelines may run slower or require extra memory headroom.",
                    severity = WarningSeverity.CAUTION,
                    recommendedAlternative = "Alternative: Enable Proxy Editing and keep exports at 720p, or switch to Standard/Professional mode for lighter sessions.",
                )
            )
        } else if (mode == EditingMode.ADVANCED && capabilities.performanceTier != PerformanceTier.HIGH) {
            warnings.add(
                CapabilityWarning(
                    id = "mode_advanced_headroom",
                    title = "Advanced Mode Headroom Advisory",
                    message = "Your device (${capabilities.totalRamMb} MB RAM, ${capabilities.performanceTier.label}) handles Advanced workflows smoothly at 1080p when proxy previews are active.",
                    severity = WarningSeverity.CAUTION,
                    recommendedAlternative = "Alternative: Turn on Default Proxy Editing in Settings (75% preview scale) before loading multi-layer or 4K clips.",
                )
            )
        } else if (mode == EditingMode.PROFESSIONAL && capabilities.performanceTier == PerformanceTier.ENTRY) {
            warnings.add(
                CapabilityWarning(
                    id = "mode_pro_entry_device",
                    title = "Entry Device Memory Guard",
                    message = "Professional multitrack timelines and layers are permitted, with automatic preview downscaling to preserve stability.",
                    severity = WarningSeverity.CAUTION,
                    recommendedAlternative = "Alternative: Use Proxy Editing or limit concurrent video tracks; Standard mode remains fastest on low-RAM devices.",
                )
            )
        }
        return warnings.distinctBy { it.id }
    }
}
