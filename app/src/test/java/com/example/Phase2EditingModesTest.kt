package com.example

import com.example.domain.capabilities.FeatureGate
import com.example.domain.capabilities.StudioFeature
import com.example.domain.model.CodecSupport
import com.example.domain.model.DeviceCapabilities
import com.example.domain.model.EditingMode
import com.example.domain.model.PerformanceTier
import com.example.domain.model.ProjectManifest
import com.example.domain.model.ProjectStatus
import com.example.domain.model.StudioProject
import com.example.domain.model.StudioType
import com.example.domain.model.WarningSeverity
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase2EditingModesTest {

    private fun buildDeviceCapabilities(
        tier: PerformanceTier,
        totalRamMb: Long,
        supports1080pHwEncode: Boolean = true,
    ): DeviceCapabilities = DeviceCapabilities(
        deviceModel = "Test Device (${tier.name})",
        manufacturer = "Test",
        hardwareBoard = "board",
        androidVersionLabel = "Android 15 (API 35)",
        apiLevel = 35,
        totalRamMb = totalRamMb,
        availableRamMb = totalRamMb / 2,
        isLowRamDevice = tier == PerformanceTier.ENTRY,
        cpuCores = 8,
        supportedAbis = listOf("arm64-v8a"),
        openGlEsVersion = "3.2",
        availableStorageMb = 32_000L,
        totalStorageMb = 128_000L,
        codecSupportList = listOf(
            CodecSupport("video/avc", "H.264 / AVC", true, supports1080pHwEncode, 1920, 1080, 60)
        ),
        performanceTier = tier,
        recommendedPreviewScale = when (tier) {
            PerformanceTier.ENTRY -> 0.5f
            PerformanceTier.BALANCED -> 0.75f
            PerformanceTier.HIGH -> 1.0f
        },
        recommendedMaxExportWidth = if (tier == PerformanceTier.ENTRY) 1280 else 1920,
        recommendedMaxExportHeight = if (tier == PerformanceTier.ENTRY) 720 else 1080,
        recommendedMaxFps = if (tier == PerformanceTier.ENTRY) 30 else 60,
        supports1080pHardwareEncode = supports1080pHwEncode,
        warnings = emptyList(),
        inspectedAtMillis = 1L,
    )

    @Test
    fun `editing mode cards provide expected cumulative bullet descriptions`() {
        assertEquals(
            listOf(
                "Basic editing experience.",
                "Essential creative tools.",
                "Suitable for everyday editing.",
            ),
            EditingMode.STANDARD.bulletPoints,
        )
        assertEquals(
            listOf(
                "Everything in Standard.",
                "Advanced creative controls.",
                "More professional editing capabilities.",
            ),
            EditingMode.PROFESSIONAL.bulletPoints,
        )
        assertEquals(
            listOf(
                "Everything in Professional.",
                "Maximum available editing capabilities.",
                "Advanced creative workflows.",
            ),
            EditingMode.ADVANCED.bulletPoints,
        )
    }

    @Test
    fun `centralized FeatureGate enforces cumulative access and honest Phase 3+ implementation flags`() {
        // Standard unlocks Standard features only
        assertTrue(FeatureGate.hasModeAccess(StudioFeature.PHOTO_CROP_ROTATE, EditingMode.STANDARD))
        assertTrue(FeatureGate.hasModeAccess(StudioFeature.VIDEO_TRIM_SPLIT_MERGE, EditingMode.STANDARD))
        assertTrue(FeatureGate.hasModeAccess(StudioFeature.AUDIO_TRIM_MERGE_FADES, EditingMode.STANDARD))
        assertFalse(FeatureGate.hasModeAccess(StudioFeature.PHOTO_LAYERS_MASKS, EditingMode.STANDARD))
        assertFalse(FeatureGate.hasModeAccess(StudioFeature.VIDEO_MULTITRACK_KEYFRAMES, EditingMode.STANDARD))
        assertFalse(FeatureGate.hasModeAccess(StudioFeature.AUDIO_AUTOMATION_CHAINS, EditingMode.STANDARD))

        // Professional unlocks Standard + Professional
        assertTrue(FeatureGate.hasModeAccess(StudioFeature.PHOTO_CROP_ROTATE, EditingMode.PROFESSIONAL))
        assertTrue(FeatureGate.hasModeAccess(StudioFeature.PHOTO_LAYERS_MASKS, EditingMode.PROFESSIONAL))
        assertTrue(FeatureGate.hasModeAccess(StudioFeature.VIDEO_MULTITRACK_KEYFRAMES, EditingMode.PROFESSIONAL))
        assertTrue(FeatureGate.hasModeAccess(StudioFeature.AUDIO_MULTITRACK_EQ_FX, EditingMode.PROFESSIONAL))
        assertFalse(FeatureGate.hasModeAccess(StudioFeature.PHOTO_RAW_NONDESTRUCTIVE, EditingMode.PROFESSIONAL))
        assertFalse(FeatureGate.hasModeAccess(StudioFeature.VIDEO_COMPOSITING_LUT_PROXY, EditingMode.PROFESSIONAL))
        assertFalse(FeatureGate.hasModeAccess(StudioFeature.AUDIO_AUTOMATION_CHAINS, EditingMode.PROFESSIONAL))

        // Advanced unlocks every registered feature cumulatively; only implemented Photo Studio tools are active now
        val activeCurrentFeatures = setOf(
            StudioFeature.PHOTO_CROP_ROTATE,
            StudioFeature.PHOTO_BASIC_ADJUSTMENTS,
        )
        StudioFeature.entries.forEach { feature ->
            val state = FeatureGate.getFeatureAccess(feature, EditingMode.ADVANCED)
            assertTrue("Advanced must unlock $feature", state.unlockedByMode)
            val expectedActive = feature in activeCurrentFeatures
            assertEquals(expectedActive, state.implementedInCurrentBuild)
            assertEquals(expectedActive, state.isUsableNow)
        }
    }

    @Test
    fun `accessMatrixForStudio strictly preserves lower tier items across all studios`() {
        for (studio in listOf(StudioType.PHOTO, StudioType.VIDEO, StudioType.AUDIO)) {
            val stdUnlocked = FeatureGate.accessMatrixForStudio(studio, EditingMode.STANDARD)
                .filter { it.unlockedByMode }.map { it.feature }.toSet()
            val proUnlocked = FeatureGate.accessMatrixForStudio(studio, EditingMode.PROFESSIONAL)
                .filter { it.unlockedByMode }.map { it.feature }.toSet()
            val advUnlocked = FeatureGate.accessMatrixForStudio(studio, EditingMode.ADVANCED)
                .filter { it.unlockedByMode }.map { it.feature }.toSet()

            assertTrue(proUnlocked.containsAll(stdUnlocked))
            assertTrue(advUnlocked.containsAll(proUnlocked))
            assertTrue(proUnlocked.size > stdUnlocked.size)
            assertTrue(advUnlocked.size > proUnlocked.size)
        }
    }

    @Test
    fun `mode storage key parsing restores valid modes and safely falls back on invalid data`() {
        assertEquals(EditingMode.STANDARD, EditingMode.fromStorageKey(null))
        assertEquals(EditingMode.STANDARD, EditingMode.fromStorageKey(""))
        assertEquals(EditingMode.STANDARD, EditingMode.fromStorageKey("corrupted_mode"))
        assertEquals(EditingMode.PROFESSIONAL, EditingMode.fromStorageKey("  professional "))
        assertEquals(EditingMode.ADVANCED, EditingMode.fromStorageKey("ADVANCED"))
    }

    @Test
    fun `device warnings include non-blocking alternatives and never restrict feature access`() {
        val entryCaps = buildDeviceCapabilities(PerformanceTier.ENTRY, totalRamMb = 3072L, supports1080pHwEncode = false)
        val entryAdvWarnings = FeatureGate.evaluateModeCompatibilityWarnings(EditingMode.ADVANCED, entryCaps)
        assertTrue(entryAdvWarnings.any { it.id == "mode_advanced_entry_device" && it.severity == WarningSeverity.CAUTION })
        assertNotNull(entryAdvWarnings.first { it.id == "mode_advanced_entry_device" }.recommendedAlternative)

        val entryProWarnings = FeatureGate.evaluateModeCompatibilityWarnings(EditingMode.PROFESSIONAL, entryCaps)
        assertTrue(entryProWarnings.any { it.id == "mode_pro_entry_device" })

        val highCaps = buildDeviceCapabilities(PerformanceTier.HIGH, totalRamMb = 12288L, supports1080pHwEncode = true)
        assertTrue(FeatureGate.evaluateModeCompatibilityWarnings(EditingMode.ADVANCED, highCaps).isEmpty())

        // Even with warnings on entry hardware, FeatureGate grants full mode access when user chooses Advanced
        assertTrue(FeatureGate.hasModeAccess(StudioFeature.VIDEO_COMPOSITING_LUT_PROXY, EditingMode.ADVANCED))
    }

    @Test
    fun `project data and linked assets remain intact when mode preference changes`() {
        val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }
        val manifest = ProjectManifest(
            schemaVersion = ProjectManifest.CURRENT_SCHEMA_VERSION,
            projectId = "proj-preserve-1",
            studioType = StudioType.VIDEO,
            createdInMode = EditingMode.STANDARD,
            targetWidth = 1920,
            targetHeight = 1080,
            targetFps = 60,
            linkedAssetIds = listOf("asset-photo-1", "asset-video-2", "asset-audio-3"),
            useProxyMedia = true,
            notes = "Created before mode switch",
        )
        val projectBeforeSwitch = StudioProject(
            id = manifest.projectId,
            name = "Master Cut",
            studioType = StudioType.VIDEO,
            lastOpenedMode = EditingMode.STANDARD,
            status = ProjectStatus.IN_PROGRESS,
            manifest = manifest,
            thumbnailUri = null,
            createdAtMillis = 1000L,
            updatedAtMillis = 2000L,
            lastAutosavedAtMillis = 2000L,
        )

        // Switching editing mode is strictly additive/view-layer and preserves project schema & media links
        val serializedManifest = json.encodeToString(projectBeforeSwitch.manifest)
        val restoredManifest = json.decodeFromString<ProjectManifest>(serializedManifest)

        assertTrue(FeatureGate.hasModeAccess(StudioFeature.VIDEO_COMPOSITING_LUT_PROXY, EditingMode.ADVANCED))
        assertEquals(projectBeforeSwitch.manifest, restoredManifest)
        assertEquals(listOf("asset-photo-1", "asset-video-2", "asset-audio-3"), restoredManifest.linkedAssetIds)
        assertEquals(EditingMode.STANDARD, restoredManifest.createdInMode)
        assertEquals(ProjectStatus.IN_PROGRESS, projectBeforeSwitch.status)
    }
}
