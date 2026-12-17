package com.example.domain.capabilities

import com.example.domain.model.CapabilityWarning
import com.example.domain.model.DeviceCapabilities
import com.example.domain.model.EditingMode
import com.example.domain.model.PerformanceTier
import com.example.domain.model.StudioType
import com.example.domain.model.WarningSeverity

data class StudioToolDescriptor(
    val id: String,
    val title: String,
    val description: String,
    val studioType: StudioType,
    val requiredMode: EditingMode,
    val targetPhaseLabel: String,
    val isAvailableNow: Boolean = false,
)

/**
 * Defines the cumulative feature matrix across Standard, Professional, and Advanced modes
 * and evaluates hardware suitability without blocking manual user mode selection.
 */
object FeatureGate {

    val allStudioTools: List<StudioToolDescriptor> = listOf(
        // PHOTO STUDIO — STANDARD
        StudioToolDescriptor(
            id = "photo_crop_rotate",
            title = "Crop, Rotate & Resize",
            description = "Aspect presets, freeform crop, 90°/fine rotation, and export sizing.",
            studioType = StudioType.PHOTO,
            requiredMode = EditingMode.STANDARD,
            targetPhaseLabel = "Phase 2 · Photo MVP",
        ),
        StudioToolDescriptor(
            id = "photo_basic_adjustments",
            title = "Brightness, Contrast & Saturation",
            description = "Core tonal sliders and basic creative filter presets.",
            studioType = StudioType.PHOTO,
            requiredMode = EditingMode.STANDARD,
            targetPhaseLabel = "Phase 2 · Photo MVP",
        ),
        StudioToolDescriptor(
            id = "photo_text_overlays",
            title = "Text & Basic Overlays",
            description = "Clean typographic callouts and simple graphic stamps.",
            studioType = StudioType.PHOTO,
            requiredMode = EditingMode.STANDARD,
            targetPhaseLabel = "Phase 2 · Photo MVP",
        ),

        // PHOTO STUDIO — PROFESSIONAL
        StudioToolDescriptor(
            id = "photo_layers_masks",
            title = "Layers, Masks & Blend Modes",
            description = "Multi-layer stack with alpha masks and blend compositing.",
            studioType = StudioType.PHOTO,
            requiredMode = EditingMode.PROFESSIONAL,
            targetPhaseLabel = "Phase 3 · Pro Photo",
        ),
        StudioToolDescriptor(
            id = "photo_curves_hsl",
            title = "Curves, HSL & Retouching",
            description = "RGB/Luma tone curves, selective hue/sat/lum, and spot retouch.",
            studioType = StudioType.PHOTO,
            requiredMode = EditingMode.PROFESSIONAL,
            targetPhaseLabel = "Phase 3 · Pro Photo",
        ),

        // PHOTO STUDIO — ADVANCED
        StudioToolDescriptor(
            id = "photo_raw_nondestructive",
            title = "Non-Destructive Graph & RAW Workflow",
            description = "Full adjustment stack history, advanced masking, and DNG/RAW color management.",
            studioType = StudioType.PHOTO,
            requiredMode = EditingMode.ADVANCED,
            targetPhaseLabel = "Phase 7 · Advanced",
        ),

        // VIDEO STUDIO — STANDARD
        StudioToolDescriptor(
            id = "video_trim_split_merge",
            title = "Trim, Cut, Split & Merge",
            description = "Single-track precision timeline cuts, transitions, text, and music.",
            studioType = StudioType.VIDEO,
            requiredMode = EditingMode.STANDARD,
            targetPhaseLabel = "Phase 4 · Video MVP",
        ),
        StudioToolDescriptor(
            id = "video_basic_export",
            title = "Filters & 1080p Hardware Export",
            description = "Essential color adjustments and hardware-accelerated MP4 export.",
            studioType = StudioType.VIDEO,
            requiredMode = EditingMode.STANDARD,
            targetPhaseLabel = "Phase 4 · Video MVP",
        ),

        // VIDEO STUDIO — PROFESSIONAL
        StudioToolDescriptor(
            id = "video_multitrack_keyframes",
            title = "Multitrack Timeline & Keyframes",
            description = "Dynamic unlimited video/audio tracks, speed ramping, chroma key, and keyframes.",
            studioType = StudioType.VIDEO,
            requiredMode = EditingMode.PROFESSIONAL,
            targetPhaseLabel = "Phase 5 · Pro Video",
        ),
        StudioToolDescriptor(
            id = "video_color_audio_mix",
            title = "Color Grading & Audio Mixing",
            description = "Scopes-assisted grading, advanced transitions, and multi-bus audio levels.",
            studioType = StudioType.VIDEO,
            requiredMode = EditingMode.PROFESSIONAL,
            targetPhaseLabel = "Phase 5 · Pro Video",
        ),

        // VIDEO STUDIO — ADVANCED
        StudioToolDescriptor(
            id = "video_compositing_lut_proxy",
            title = "Motion Tracking, LUTs & Proxy Pipeline",
            description = "Nested sequences, advanced masks, 3D LUT grading, proxy media, and custom render controls.",
            studioType = StudioType.VIDEO,
            requiredMode = EditingMode.ADVANCED,
            targetPhaseLabel = "Phase 7 · Advanced",
        ),

        // AUDIO STUDIO — STANDARD
        StudioToolDescriptor(
            id = "audio_trim_merge_fades",
            title = "Trim, Split, Merge & Fades",
            description = "Essential audio clip cuts, volume gain, fade-in/out, and WAV/AAC export.",
            studioType = StudioType.AUDIO,
            requiredMode = EditingMode.STANDARD,
            targetPhaseLabel = "Phase 6 · Audio Engine",
        ),

        // AUDIO STUDIO — PROFESSIONAL
        StudioToolDescriptor(
            id = "audio_multitrack_eq_fx",
            title = "Multitrack Waveform, EQ & Dynamics",
            description = "Parametric equalizer, noise reduction, compressor, reverb, and mixdown.",
            studioType = StudioType.AUDIO,
            requiredMode = EditingMode.PROFESSIONAL,
            targetPhaseLabel = "Phase 6 · Audio Engine",
        ),

        // AUDIO STUDIO — ADVANCED
        StudioToolDescriptor(
            id = "audio_automation_chains",
            title = "Automation Lanes & Pro FX Chains",
            description = "Keyframed volume/pan automation, routing buses, and multi-stage mastering chains.",
            studioType = StudioType.AUDIO,
            requiredMode = EditingMode.ADVANCED,
            targetPhaseLabel = "Phase 7 · Advanced",
        ),
    )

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

        if (mode == EditingMode.ADVANCED && capabilities.performanceTier != PerformanceTier.HIGH) {
            warnings.add(
                CapabilityWarning(
                    id = "mode_advanced_headroom",
                    title = "Advanced Mode Headroom Advisory",
                    message = "Your device (${capabilities.totalRamMb} MB RAM, ${capabilities.performanceTier.label}) supports Advanced workflows best at 1080p with Proxy Editing enabled.",
                    severity = WarningSeverity.CAUTION,
                )
            )
        } else if (mode == EditingMode.PROFESSIONAL && capabilities.performanceTier == PerformanceTier.ENTRY) {
            warnings.add(
                CapabilityWarning(
                    id = "mode_pro_entry_device",
                    title = "Entry Device Memory Guard",
                    message = "Professional multitrack timelines and layers will automatically cap preview scale to preserve stability.",
                    severity = WarningSeverity.CAUTION,
                )
            )
        }
        return warnings.distinctBy { it.id }
    }
}
