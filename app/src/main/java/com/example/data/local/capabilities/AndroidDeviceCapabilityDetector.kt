package com.example.data.local.capabilities

import android.app.ActivityManager
import android.content.Context
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import android.os.StatFs
import com.example.domain.model.CapabilityWarning
import com.example.domain.model.CodecSupport
import com.example.domain.model.DeviceCapabilities
import com.example.domain.model.PerformanceTier
import com.example.domain.model.WarningSeverity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Queries real Android hardware, memory, storage, OpenGL ES, and MediaCodec capabilities
 * so Dauson Studio can adapt preview scaling and warn before demanding workloads.
 */
class AndroidDeviceCapabilityDetector(
    private val context: Context,
) {
    private val trackedMimeTypes = listOf(
        "video/avc" to "H.264 / AVC",
        "video/hevc" to "H.265 / HEVC",
        "video/x-vnd.on2.vp9" to "VP9",
        "video/av01" to "AV1",
        "audio/mp4a-latm" to "AAC",
        "audio/flac" to "FLAC",
        "audio/opus" to "Opus",
    )

    suspend fun inspectCapabilities(): DeviceCapabilities = withContext(Dispatchers.Default) {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        activityManager?.getMemoryInfo(memInfo)

        val totalRamMb = (memInfo.totalMem / (1024L * 1024L)).coerceAtLeast(0L)
        val availableRamMb = (memInfo.availMem / (1024L * 1024L)).coerceAtLeast(0L)
        val isLowRamDevice = activityManager?.isLowRamDevice ?: false
        val openGlEsVersion = activityManager?.deviceConfigurationInfo?.glEsVersion ?: "2.0"

        val statFs = runCatching { StatFs(context.filesDir.absolutePath) }.getOrNull()
        val availableStorageMb = statFs?.let { (it.availableBytes / (1024L * 1024L)) } ?: 0L
        val totalStorageMb = statFs?.let { (it.totalBytes / (1024L * 1024L)) } ?: 0L

        val codecSupportList = inspectCodecs()
        val avcCodec = codecSupportList.firstOrNull { it.mimeType == "video/avc" }
        val hevcCodec = codecSupportList.firstOrNull { it.mimeType == "video/hevc" }
        val supports1080pHardwareEncode =
            (avcCodec?.hasHardwareEncoder == true && avcCodec.maxWidth >= 1920 && avcCodec.maxHeight >= 1080) ||
                (hevcCodec?.hasHardwareEncoder == true && hevcCodec.maxWidth >= 1920 && hevcCodec.maxHeight >= 1080)

        val cpuCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)

        val performanceTier = when {
            isLowRamDevice || totalRamMb in 1..3800 || !supports1080pHardwareEncode -> PerformanceTier.ENTRY
            totalRamMb >= 7500 && cpuCores >= 8 && supports1080pHardwareEncode -> PerformanceTier.HIGH
            else -> PerformanceTier.BALANCED
        }

        val recommendedPreviewScale = when (performanceTier) {
            PerformanceTier.ENTRY -> 0.5f
            PerformanceTier.BALANCED -> 0.75f
            PerformanceTier.HIGH -> 1.0f
        }

        val (maxW, maxH, maxFps) = when (performanceTier) {
            PerformanceTier.ENTRY -> Triple(1280, 720, 30)
            PerformanceTier.BALANCED -> Triple(1920, 1080, 60)
            PerformanceTier.HIGH -> Triple(3840, 2160, 60)
        }

        val warnings = buildList {
            if (isLowRamDevice || totalRamMb in 1..3800) {
                add(
                    CapabilityWarning(
                        id = "low_ram",
                        title = "Constrained Memory Detected ($totalRamMb MB)",
                        message = "Preview resolution is scaled to 50% and heavy multitrack timelines should use proxy clips.",
                        severity = WarningSeverity.CAUTION,
                        recommendedAlternative = "Alternative: Enable Default Proxy Editing and prefer 720p exports on memory-constrained hardware.",
                    )
                )
            }
            if (!supports1080pHardwareEncode) {
                add(
                    CapabilityWarning(
                        id = "no_1080p_hw_enc",
                        title = "1080p Hardware Encoder Unavailable",
                        message = "Software fallback or 720p export may be required on this device profile.",
                        severity = WarningSeverity.CAUTION,
                        recommendedAlternative = "Alternative: Target 720p @ 30fps projects when exporting video on this device.",
                    )
                )
            }
            if (availableStorageMb in 1..1500) {
                add(
                    CapabilityWarning(
                        id = "low_storage",
                        title = "Low Local Storage ($availableStorageMb MB free)",
                        message = "Video rendering and proxy caches require additional free space. Clear unused cache in Settings.",
                        severity = WarningSeverity.CAUTION,
                        recommendedAlternative = "Alternative: Free local space or run Clear Cache in Settings before creating proxy clips.",
                    )
                )
            }
            if (performanceTier == PerformanceTier.BALANCED && isEmpty()) {
                add(
                    CapabilityWarning(
                        id = "balanced_1080p_target",
                        title = "1080p Hardware Pipeline Ready",
                        message = "Device meets the balanced 1080p target profile. Enable Proxy Editing before heavy 4K or deep multitrack sessions.",
                        severity = WarningSeverity.INFO,
                        recommendedAlternative = "Recommended: Keep 1080p timeline targets and toggle Proxy Editing for multi-layer or 4K footage.",
                    )
                )
            }
        }

        DeviceCapabilities(
            deviceModel = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}",
            manufacturer = Build.MANUFACTURER,
            hardwareBoard = Build.HARDWARE,
            androidVersionLabel = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            apiLevel = Build.VERSION.SDK_INT,
            totalRamMb = totalRamMb,
            availableRamMb = availableRamMb,
            isLowRamDevice = isLowRamDevice,
            cpuCores = cpuCores,
            supportedAbis = Build.SUPPORTED_ABIS.toList(),
            openGlEsVersion = openGlEsVersion,
            availableStorageMb = availableStorageMb,
            totalStorageMb = totalStorageMb,
            codecSupportList = codecSupportList,
            performanceTier = performanceTier,
            recommendedPreviewScale = recommendedPreviewScale,
            recommendedMaxExportWidth = maxW,
            recommendedMaxExportHeight = maxH,
            recommendedMaxFps = maxFps,
            supports1080pHardwareEncode = supports1080pHardwareEncode,
            warnings = warnings,
            inspectedAtMillis = System.currentTimeMillis(),
        )
    }

    private fun inspectCodecs(): List<CodecSupport> {
        val codecInfos = runCatching {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.toList()
        }.getOrDefault(emptyList())

        return trackedMimeTypes.map { (mime, displayName) ->
            var hasHwDecoder = false
            var hasHwEncoder = false
            var maxWidth = 0
            var maxHeight = 0
            var maxFps = 0

            for (info in codecInfos) {
                if (mime !in info.supportedTypes) continue
                val isHardware = isHardwareCodec(info)
                val caps = runCatching { info.getCapabilitiesForType(mime) }.getOrNull()
                val videoCaps = caps?.videoCapabilities
                if (videoCaps != null) {
                    maxWidth = maxOf(maxWidth, videoCaps.supportedWidths.upper)
                    maxHeight = maxOf(maxHeight, videoCaps.supportedHeights.upper)
                    maxFps = maxOf(maxFps, videoCaps.supportedFrameRates.upper.toInt())
                }
                if (isHardware) {
                    if (info.isEncoder) hasHwEncoder = true else hasHwDecoder = true
                }
            }

            CodecSupport(
                mimeType = mime,
                displayName = displayName,
                hasHardwareDecoder = hasHwDecoder,
                hasHardwareEncoder = hasHwEncoder,
                maxWidth = maxWidth,
                maxHeight = maxHeight,
                maxFrameRate = maxFps,
            )
        }
    }

    private fun isHardwareCodec(info: MediaCodecInfo): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return info.isHardwareAccelerated && !info.isSoftwareOnly
        }
        val lower = info.name.lowercase()
        return !lower.startsWith("omx.google.") &&
            !lower.startsWith("c2.android.") &&
            !lower.contains("sw")
    }
}
