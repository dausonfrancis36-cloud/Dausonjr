package com.example.domain.model

enum class PerformanceTier(
    val label: String,
    val summary: String,
) {
    ENTRY(
        label = "Entry Tier",
        summary = "720p recommended with proxy previews enabled to preserve memory headroom.",
    ),
    BALANCED(
        label = "Balanced 1080p Tier",
        summary = "Optimized for smooth 1080p editing, hardware encoding, and balanced multitrack sessions.",
    ),
    HIGH(
        label = "High Headroom Tier",
        summary = "Suitable for complex multitrack sessions, full-resolution previews, and advanced compositing.",
    ),
}

enum class WarningSeverity {
    INFO,
    CAUTION,
}

data class CapabilityWarning(
    val id: String,
    val title: String,
    val message: String,
    val severity: WarningSeverity,
    val recommendedAlternative: String? = null,
)

data class CodecSupport(
    val mimeType: String,
    val displayName: String,
    val hasHardwareDecoder: Boolean,
    val hasHardwareEncoder: Boolean,
    val maxWidth: Int,
    val maxHeight: Int,
    val maxFrameRate: Int,
)

data class DeviceCapabilities(
    val deviceModel: String,
    val manufacturer: String,
    val hardwareBoard: String,
    val androidVersionLabel: String,
    val apiLevel: Int,
    val totalRamMb: Long,
    val availableRamMb: Long,
    val isLowRamDevice: Boolean,
    val cpuCores: Int,
    val supportedAbis: List<String>,
    val openGlEsVersion: String,
    val availableStorageMb: Long,
    val totalStorageMb: Long,
    val codecSupportList: List<CodecSupport>,
    val performanceTier: PerformanceTier,
    val recommendedPreviewScale: Float,
    val recommendedMaxExportWidth: Int,
    val recommendedMaxExportHeight: Int,
    val recommendedMaxFps: Int,
    val supports1080pHardwareEncode: Boolean,
    val warnings: List<CapabilityWarning>,
    val inspectedAtMillis: Long,
)
