package com.example

import com.example.domain.capabilities.FeatureGate
import com.example.domain.model.CodecSupport
import com.example.domain.model.DeviceCapabilities
import com.example.domain.model.EditingMode
import com.example.domain.model.PerformanceTier
import com.example.domain.model.StudioType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeatureGateTest {

    @Test
    fun `editing modes are strictly cumulative across all studios`() {
        for (studio in listOf(StudioType.PHOTO, StudioType.VIDEO, StudioType.AUDIO)) {
            val standardTools = FeatureGate.toolsForStudio(studio, EditingMode.STANDARD).map { it.id }.toSet()
            val proTools = FeatureGate.toolsForStudio(studio, EditingMode.PROFESSIONAL).map { it.id }.toSet()
            val advancedTools = FeatureGate.toolsForStudio(studio, EditingMode.ADVANCED).map { it.id }.toSet()

            assertTrue("Standard tools must be retained in Professional for $studio", proTools.containsAll(standardTools))
            assertTrue("Professional tools must be retained in Advanced for $studio", advancedTools.containsAll(proTools))
            assertTrue("Professional must unlock more tools than Standard for $studio", proTools.size > standardTools.size)
            assertTrue("Advanced must unlock more tools than Professional for $studio", advancedTools.size > proTools.size)
        }
    }

    @Test
    fun `editing mode includes check behaves monotonically`() {
        assertTrue(EditingMode.STANDARD.includes(EditingMode.STANDARD))
        assertFalse(EditingMode.STANDARD.includes(EditingMode.PROFESSIONAL))
        assertFalse(EditingMode.STANDARD.includes(EditingMode.ADVANCED))

        assertTrue(EditingMode.PROFESSIONAL.includes(EditingMode.STANDARD))
        assertTrue(EditingMode.PROFESSIONAL.includes(EditingMode.PROFESSIONAL))
        assertFalse(EditingMode.PROFESSIONAL.includes(EditingMode.ADVANCED))

        assertTrue(EditingMode.ADVANCED.includes(EditingMode.STANDARD))
        assertTrue(EditingMode.ADVANCED.includes(EditingMode.PROFESSIONAL))
        assertTrue(EditingMode.ADVANCED.includes(EditingMode.ADVANCED))
    }

    @Test
    fun `balanced 6gb device receives advisory in advanced mode`() {
        val pixel6aLike = DeviceCapabilities(
            deviceModel = "Google Pixel 6a",
            manufacturer = "Google",
            hardwareBoard = "bluejay",
            androidVersionLabel = "Android 15 (API 35)",
            apiLevel = 35,
            totalRamMb = 5800L,
            availableRamMb = 2400L,
            isLowRamDevice = false,
            cpuCores = 8,
            supportedAbis = listOf("arm64-v8a"),
            openGlEsVersion = "3.2",
            availableStorageMb = 64_000L,
            totalStorageMb = 118_000L,
            codecSupportList = listOf(
                CodecSupport("video/avc", "H.264 / AVC", true, true, 3840, 2160, 60)
            ),
            performanceTier = PerformanceTier.BALANCED,
            recommendedPreviewScale = 0.75f,
            recommendedMaxExportWidth = 1920,
            recommendedMaxExportHeight = 1080,
            recommendedMaxFps = 60,
            supports1080pHardwareEncode = true,
            warnings = emptyList(),
            inspectedAtMillis = 1L,
        )

        val warnings = FeatureGate.evaluateModeCompatibilityWarnings(EditingMode.ADVANCED, pixel6aLike)
        assertEquals(1, warnings.size)
        assertEquals("mode_advanced_headroom", warnings.first().id)
    }
}
