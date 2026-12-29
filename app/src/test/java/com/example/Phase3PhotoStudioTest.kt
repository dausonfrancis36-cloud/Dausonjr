package com.example

import com.example.data.photo.PhotoProcessingEngine
import com.example.data.repository.MediaLibraryRepository
import com.example.domain.capabilities.FeatureGate
import com.example.domain.capabilities.StudioFeature
import com.example.domain.model.CropAspectPreset
import com.example.domain.model.EditingMode
import com.example.domain.model.MediaType
import com.example.domain.model.NormalizedCropRect
import com.example.domain.model.PhotoEditState
import com.example.domain.model.PhotoExportFormat
import com.example.domain.model.PhotoFilterPreset
import com.example.domain.model.ProjectManifest
import com.example.domain.model.StudioType
import com.example.domain.photo.PhotoColorMath
import com.example.domain.photo.PhotoEditHistory
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase3PhotoStudioTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Test
    fun `photo import MIME validation accepts JPEG PNG WebP and rejects invalid formats`() {
        assertTrue(MediaLibraryRepository.isSupportedMimeType("image/jpeg", MediaType.PHOTO))
        assertTrue(MediaLibraryRepository.isSupportedMimeType("image/jpg", MediaType.PHOTO))
        assertTrue(MediaLibraryRepository.isSupportedMimeType("image/png", MediaType.PHOTO))
        assertTrue(MediaLibraryRepository.isSupportedMimeType("image/webp", MediaType.PHOTO))
        assertTrue(MediaLibraryRepository.isSupportedMimeType("image/*", MediaType.PHOTO))
        assertTrue(MediaLibraryRepository.isSupportedMimeType(null, MediaType.PHOTO))
        assertFalse(MediaLibraryRepository.isSupportedMimeType("image/gif", MediaType.PHOTO))
        assertFalse(MediaLibraryRepository.isSupportedMimeType("image/svg+xml", MediaType.PHOTO))
        assertFalse(MediaLibraryRepository.isSupportedMimeType("application/pdf", MediaType.PHOTO))
        assertFalse(MediaLibraryRepository.isSupportedMimeType("video/mp4", MediaType.PHOTO))
        assertFalse(MediaLibraryRepository.isSupportedMimeType("audio/mpeg", MediaType.PHOTO))
    }

    @Test
    fun `export filename sanitization strips extensions and unsafe characters cleanly`() {
        assertEquals("vacation", PhotoProcessingEngine.sanitizeExportBaseName("vacation.jpg"))
        assertEquals("portrait", PhotoProcessingEngine.sanitizeExportBaseName("portrait.WEBP"))
        assertEquals("my_shot_01", PhotoProcessingEngine.sanitizeExportBaseName("my/shot:01.png"))
        assertTrue(PhotoProcessingEngine.sanitizeExportBaseName("   ").startsWith("dauson_photo_"))
    }

    @Test
    fun `export resolution cap scales proportionally without upscaling smaller images`() {
        // 4000x3000 capped at 2048px -> 2048x1536
        assertEquals(2048 to 1536, PhotoColorMath.fitWithinMaxDimensions(4000, 3000, 2048))
        // 1920x1080 capped at 1080px -> 1080x608
        assertEquals(1080 to 608, PhotoColorMath.fitWithinMaxDimensions(1920, 1080, 1080))
        // Small 800x600 stays 800x600
        assertEquals(800 to 600, PhotoColorMath.fitWithinMaxDimensions(800, 600, 2048))
        // Null cap preserves original canvas dimensions
        assertEquals(4000 to 3000, PhotoColorMath.fitWithinMaxDimensions(4000, 3000, null))
    }

    @Test
    fun `inSampleSize protects memory on large 12MP and 48MP images`() {
        val sample12Mp = PhotoColorMath.calculateInSampleSize(4000, 3000, 1440)
        assertTrue(sample12Mp >= 2)

        val sample48Mp = PhotoColorMath.calculateInSampleSize(8000, 6000, 1080)
        assertTrue(sample48Mp >= 4)

        assertEquals(1, PhotoColorMath.calculateInSampleSize(800, 600, 1440))
    }

    @Test
    fun `crop aspect presets and clamping maintain valid normalized coordinates`() {
        val squareFromLandscape = PhotoColorMath.applyAspectPresetCrop(
            preset = CropAspectPreset.SQUARE_1_1,
            orientedWidth = 1600,
            orientedHeight = 800,
        )
        assertEquals(0.25f, squareFromLandscape.left, 0.001f)
        assertEquals(0.75f, squareFromLandscape.right, 0.001f)
        assertEquals(0f, squareFromLandscape.top, 0.001f)
        assertEquals(1f, squareFromLandscape.bottom, 0.001f)

        val clamped = PhotoColorMath.clampCropRect(left = -0.2f, top = 0.99f, right = 1.5f, bottom = 1.2f)
        assertTrue(clamped.left >= 0f)
        assertTrue(clamped.right <= 1f)
        assertTrue(clamped.right - clamped.left >= 0.0625f)
        assertTrue(clamped.bottom - clamped.top >= 0.0625f)
    }

    @Test
    fun `rotation crop and resize compute accurate non-destructive output dimensions`() {
        val base = PhotoEditState(
            sourceUri = "content://media/photo/1",
            sourceWidth = 4000,
            sourceHeight = 3000,
            rotationQuarterTurns = 1, // 90 deg -> 3000x4000
            cropRect = NormalizedCropRect(left = 0f, top = 0f, right = 0.5f, bottom = 0.5f), // 1500x2000
        )
        val (croppedW, croppedH) = PhotoColorMath.computeTargetOutputDimensions(4000, 3000, base)
        assertEquals(1500, croppedW)
        assertEquals(2000, croppedH)

        val resized = base.copy(resizeWidth = 750, resizeHeight = null)
        val (outW, outH) = PhotoColorMath.computeTargetOutputDimensions(4000, 3000, resized)
        assertEquals(750, outW)
        assertEquals(1000, outH)
    }

    @Test
    fun `color matrix reflects brightness contrast saturation warmth tint and filter strength`() {
        val defaultMatrix = PhotoColorMath.buildColorMatrix(PhotoEditState())
        assertEquals(1f, defaultMatrix[0], 0.0001f)
        assertEquals(0f, defaultMatrix[4], 0.0001f)

        val brightened = PhotoColorMath.buildColorMatrix(PhotoEditState(brightness = 0.5f))
        assertTrue("Positive brightness must raise RGB offsets", brightened[4] > 0f && brightened[9] > 0f && brightened[14] > 0f)

        val contrasted = PhotoColorMath.buildColorMatrix(PhotoEditState(contrast = 1.5f))
        assertEquals(1.5f, contrasted[0], 0.001f)
        assertTrue(contrasted[4] < 0f) // 128*(1-1.5) = -64

        val desaturated = PhotoColorMath.buildColorMatrix(PhotoEditState(saturation = 0f))
        assertEquals(0.213f, desaturated[0], 0.001f)
        assertEquals(0.715f, desaturated[1], 0.001f)
        assertEquals(0.072f, desaturated[2], 0.001f)

        val warmed = PhotoColorMath.buildColorMatrix(PhotoEditState(warmth = 0.8f))
        assertTrue("Positive warmth boosts red gain and lowers blue gain", warmed[0] > 1f && warmed[12] < 1f)

        val tinted = PhotoColorMath.buildColorMatrix(PhotoEditState(tint = 0.8f))
        assertTrue("Positive magenta tint lowers green gain", tinted[6] < 1f)

        val monoHalf = PhotoColorMath.buildColorMatrix(
            PhotoEditState(filter = PhotoFilterPreset.MONO, filterStrength = 0f)
        )
        assertEquals(1f, monoHalf[0], 0.001f)
    }

    @Test
    fun `brightness and contrast combine accurately and reset independently with undo redo`() {
        val combined = PhotoColorMath.buildColorMatrix(
            PhotoEditState(brightness = 0.25f, contrast = 1.5f)
        )
        val expectedTranslate = 128f * (1f - 1.5f) + 0.25f * 160f // -64 + 40 = -24
        assertEquals(1.5f, combined[0], 0.001f)
        assertEquals(1.5f, combined[6], 0.001f)
        assertEquals(1.5f, combined[12], 0.001f)
        assertEquals(expectedTranslate, combined[4], 0.001f)
        assertEquals(expectedTranslate, combined[9], 0.001f)
        assertEquals(expectedTranslate, combined[14], 0.001f)

        val negativeBoth = PhotoColorMath.buildColorMatrix(
            PhotoEditState(brightness = -0.5f, contrast = 0.5f)
        )
        val expectedNegTranslate = 128f * (1f - 0.5f) + (-0.5f) * 160f // 64 - 80 = -16
        assertEquals(0.5f, negativeBoth[0], 0.001f)
        assertEquals(expectedNegTranslate, negativeBoth[4], 0.001f)

        val initial = PhotoEditState(sourceUri = "content://media/photo/2")
        val history = PhotoEditHistory(initialState = initial)
        val adjusted = initial.copy(brightness = 0.4f, contrast = 1.6f)
        history.record(adjusted)

        // Reset brightness only -> contrast must be preserved
        val brightnessReset = adjusted.copy(brightness = 0f)
        history.record(brightnessReset)
        assertEquals(0f, history.currentState.brightness, 0.001f)
        assertEquals(1.6f, history.currentState.contrast, 0.001f)

        // Reset contrast only -> brightness stays 0f
        val contrastReset = brightnessReset.copy(contrast = 1f)
        history.record(contrastReset)
        assertEquals(0f, history.currentState.brightness, 0.001f)
        assertEquals(1f, history.currentState.contrast, 0.001f)

        // Undo contrast reset and brightness reset individually
        assertEquals(brightnessReset, history.undo())
        assertEquals(adjusted, history.undo())
        assertEquals(brightnessReset, history.redo())
    }

    @Test
    fun `crop presets include original and 4_5 with locked corner drag and vertical flip`() {
        val original = PhotoColorMath.applyAspectPresetCrop(CropAspectPreset.ORIGINAL, 1600, 1200)
        assertTrue(original.isFullFrame)
        assertEquals(CropAspectPreset.ORIGINAL, original.aspectPreset)

        val fourFive = PhotoColorMath.applyAspectPresetCrop(CropAspectPreset.RATIO_4_5, 1000, 1000)
        assertEquals(0.8f, fourFive.widthFraction / fourFive.heightFraction, 0.005f)

        val lockedSquare = PhotoColorMath.resizeCropRectForCornerDrag(
            rect = NormalizedCropRect(0f, 0f, 1f, 1f, CropAspectPreset.SQUARE_1_1),
            dx = -0.3f,
            dy = -0.1f,
            dragLeft = false,
            dragTop = false,
            orientedWidth = 1000,
            orientedHeight = 1000,
        )
        assertEquals(lockedSquare.widthFraction, lockedSquare.heightFraction, 0.005f)
        assertTrue(lockedSquare.right < 1f && lockedSquare.bottom < 1f)

        val freeDrag = PhotoColorMath.resizeCropRectForCornerDrag(
            rect = NormalizedCropRect(0f, 0f, 1f, 1f, CropAspectPreset.FREE),
            dx = -0.4f,
            dy = -0.1f,
            dragLeft = false,
            dragTop = false,
            orientedWidth = 1000,
            orientedHeight = 1000,
        )
        assertEquals(0.6f, freeDrag.right, 0.005f)
        assertEquals(0.9f, freeDrag.bottom, 0.005f)

        val flipped = PhotoEditState(flipVertical = true)
        assertTrue(flipped.hasVisualAdjustments)
        val encoded = json.encodeToString(flipped)
        assertEquals(flipped, json.decodeFromString<PhotoEditState>(encoded))
    }

    @Test
    fun `resize validation prevents invalid or excessive memory dimensions`() {
        assertNotNull(PhotoColorMath.validateResizeDimensions(null, null))
        assertNotNull(PhotoColorMath.validateResizeDimensions(8, 800))
        assertNotNull(PhotoColorMath.validateResizeDimensions(800, 5000))
        assertNull(PhotoColorMath.validateResizeDimensions(1920, 1080))
        assertNull(PhotoColorMath.validateResizeDimensions(4096, 4096))

        val ram1080p = PhotoColorMath.estimateArgbMemoryMb(1920, 1080)
        assertTrue(ram1080p > 7f && ram1080p < 9f)
    }

    @Test
    fun `vibrance preserves neutral gray balance and color grading resets cleanly`() {
        val vibMatrix = PhotoColorMath.vibranceMatrix(0.8f)
        // Each RGB row must sum to 1.0 so neutral gray/white stays neutral
        assertEquals(1f, vibMatrix[0] + vibMatrix[1] + vibMatrix[2], 0.001f)
        assertEquals(1f, vibMatrix[5] + vibMatrix[6] + vibMatrix[7], 0.001f)
        assertEquals(1f, vibMatrix[10] + vibMatrix[11] + vibMatrix[12], 0.001f)
        // Blue and green chroma gains exceed red chroma gain to reduce skin-tone oversaturation
        val redChromaGain = (vibMatrix[0] - 0.213f) / (1f - 0.213f)
        val greenChromaGain = (vibMatrix[6] - 0.715f) / (1f - 0.715f)
        val blueChromaGain = (vibMatrix[12] - 0.072f) / (1f - 0.072f)
        assertTrue(blueChromaGain > redChromaGain)
        assertTrue(greenChromaGain > redChromaGain)

        val defaultWithZeroVib = PhotoColorMath.buildColorMatrix(PhotoEditState(vibrance = 0f))
        assertEquals(1f, defaultWithZeroVib[0], 0.001f)

        val graded = PhotoEditState(
            brightness = 0.2f,
            contrast = 1.3f,
            warmth = 0.5f,
            tint = -0.3f,
            saturation = 1.4f,
            vibrance = 0.6f,
        )
        assertTrue(graded.hasColorGradingAdjustments)
        val afterResetAllColor = graded.copy(warmth = 0f, tint = 0f, saturation = 1f, vibrance = 0f)
        assertFalse(afterResetAllColor.hasColorGradingAdjustments)
        assertEquals(0.2f, afterResetAllColor.brightness, 0.001f)
        assertEquals(1.3f, afterResetAllColor.contrast, 0.001f)
    }

    @Test
    fun `highlights and shadows recover bright and dark pixels accurately`() {
        val recoverHighlightsLut = com.example.domain.photo.PhotoPixelEffects.buildToneDeltaLut(
            highlights = -1f,
            shadows = 0f,
        )
        assertTrue("Negative highlights must darken bright pixels", recoverHighlightsLut[220] < -15f)
        assertTrue("Highlights adjustment should barely affect deep shadows", kotlin.math.abs(recoverHighlightsLut[15]) < 3f)

        val liftShadowsLut = com.example.domain.photo.PhotoPixelEffects.buildToneDeltaLut(
            highlights = 0f,
            shadows = 1f,
        )
        assertTrue("Positive shadows must brighten dark pixels", liftShadowsLut[35] > 15f)
        assertTrue("Shadows adjustment should barely affect bright highlights", kotlin.math.abs(liftShadowsLut[240]) < 3f)

        val w = 4
        val h = 1
        val darkGray = (0xFF shl 24) or (40 shl 16) or (40 shl 8) or 40
        val brightGray = (0xFF shl 24) or (215 shl 16) or (215 shl 8) or 215
        val pixels = intArrayOf(darkGray, darkGray, brightGray, brightGray)
        com.example.domain.photo.PhotoPixelEffects.applyEffectsToPixels(
            pixels = pixels,
            width = w,
            height = h,
            state = PhotoEditState(highlights = -0.8f, shadows = 0.8f),
        )
        val newDarkR = (pixels[0] ushr 16) and 0xFF
        val newBrightR = (pixels[2] ushr 16) and 0xFF
        assertTrue("Shadows should lift dark gray ($newDarkR > 40)", newDarkR > 40)
        assertTrue("Highlights should recover bright gray ($newBrightR < 215)", newBrightR < 215)
    }

    @Test
    fun `sharpness enhances edges and clarity boosts local midtone contrast without altering neutral images`() {
        val w = 16
        val h = 16
        val original = IntArray(w * h) { idx ->
            val x = idx % w
            val v = if (x < 8) 90 else 160
            (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }

        // Default state leaves pixels identical
        val unchanged = original.copyOf()
        com.example.domain.photo.PhotoPixelEffects.applyEffectsToPixels(unchanged, w, h, PhotoEditState())
        assertTrue(original.contentEquals(unchanged))

        // Sharpness boosts edge contrast along x = 7 vs x = 8
        val sharpened = original.copyOf()
        com.example.domain.photo.PhotoPixelEffects.applyEffectsToPixels(sharpened, w, h, PhotoEditState(sharpness = 0.8f))
        val sharpDiff = ((sharpened[4 * w + 8] ushr 16) and 0xFF) - ((sharpened[4 * w + 7] ushr 16) and 0xFF)
        assertTrue("Sharpness should widen edge step ($sharpDiff > 70)", sharpDiff > 70)

        // Clarity boosts local midtone contrast across the boundary
        val clarified = original.copyOf()
        com.example.domain.photo.PhotoPixelEffects.applyEffectsToPixels(clarified, w, h, PhotoEditState(clarity = 0.8f))
        val clarityDiff = ((clarified[4 * w + 8] ushr 16) and 0xFF) - ((clarified[4 * w + 7] ushr 16) and 0xFF)
        assertTrue("Clarity should widen midtone local contrast ($clarityDiff > 70)", clarityDiff > 70)
    }

    @Test
    fun `vignette geometry stays valid and new fields round trip with backward compatibility`() {
        assertNull(
            com.example.domain.photo.PhotoPixelEffects.computeVignetteParams(1000f, 800f, 0f, 0.5f, 0.6f)
        )
        val darkVignette = com.example.domain.photo.PhotoPixelEffects.computeVignetteParams(
            width = 1000f,
            height = 800f,
            intensity = 0.7f,
            size = 0.4f,
            softness = 0.6f,
        )
        assertNotNull(darkVignette)
        assertTrue(darkVignette!!.isDark)
        assertTrue(darkVignette.innerStop in 0f..darkVignette.outerStop)
        assertTrue(darkVignette.outerStop <= 1f)
        assertTrue(darkVignette.alpha > 0.5f)

        val lightVignette = com.example.domain.photo.PhotoPixelEffects.computeVignetteParams(
            width = 1000f,
            height = 800f,
            intensity = -0.5f,
            size = 0.5f,
            softness = 0.5f,
        )
        assertNotNull(lightVignette)
        assertFalse(lightVignette!!.isDark)

        val edited = PhotoEditState(
            highlights = -0.3f,
            shadows = 0.45f,
            sharpness = 0.55f,
            clarity = 0.35f,
            vignetteIntensity = 0.6f,
            vignetteSize = 0.45f,
            vignetteSoftness = 0.75f,
        )
        assertTrue(edited.hasVisualAdjustments)
        assertTrue(edited.hasPixelEffects)
        assertTrue(edited.hasActiveVignette)

        val decoded = json.decodeFromString<PhotoEditState>(json.encodeToString(edited))
        assertEquals(edited, decoded)

        // Old JSON missing new fields still decodes cleanly with neutral defaults
        val legacyState = json.decodeFromString<PhotoEditState>("""{"brightness":0.2,"contrast":1.1}""")
        assertEquals(0f, legacyState.highlights, 0.001f)
        assertEquals(0f, legacyState.shadows, 0.001f)
        assertEquals(0f, legacyState.sharpness, 0.001f)
        assertEquals(0f, legacyState.clarity, 0.001f)
        assertEquals(0f, legacyState.vignetteIntensity, 0.001f)
        assertEquals(0.5f, legacyState.vignetteSize, 0.001f)
        assertEquals(0.6f, legacyState.vignetteSoftness, 0.001f)
        assertEquals(0f, legacyState.filmGrain, 0.001f)
        assertEquals(0f, legacyState.filmTexture, 0.001f)
        assertTrue(legacyState.hslAdjustments.isEmpty())
    }

    @Test
    fun `film grain and texture apply deterministic pixel texture and round trip cleanly`() {
        val w = 16
        val h = 16
        val neutralGray = (0xFF shl 24) or (128 shl 16) or (128 shl 8) or 128
        val original = IntArray(w * h) { neutralGray }

        val grainA = original.copyOf()
        val grainB = original.copyOf()
        val grainState = PhotoEditState(filmGrain = 0.7f, filmTexture = 0.4f)
        assertTrue(grainState.hasFilmEffects)
        assertTrue(grainState.hasPixelEffects)

        com.example.domain.photo.PhotoPixelEffects.applyEffectsToPixels(grainA, w, h, grainState)
        com.example.domain.photo.PhotoPixelEffects.applyEffectsToPixels(grainB, w, h, grainState)

        // Deterministic output must match identically between preview & export
        assertTrue(grainA.contentEquals(grainB))
        // Pixels must actually vary rather than remaining flat gray
        assertFalse(original.contentEquals(grainA))
        assertTrue(grainA.toSet().size > 10)
    }

    @Test
    fun `hsl color mixer adjusts target channel selectively while preserving neutral grays`() {
        val channels = com.example.domain.model.HslColorChannel.entries
        assertEquals(8, channels.size)

        val pureRed = (0xFF shl 24) or (220 shl 16) or (40 shl 8) or 40
        val pureBlue = (0xFF shl 24) or (40 shl 16) or (80 shl 8) or 220
        val neutralGray = (0xFF shl 24) or (128 shl 16) or (128 shl 8) or 128
        val pixels = intArrayOf(pureRed, pureBlue, neutralGray)

        val state = PhotoEditState(
            hslAdjustments = mapOf(
                com.example.domain.model.HslColorChannel.RED to com.example.domain.model.HslChannelAdjustment(
                    saturation = -1f, // fully desaturate red only
                ),
            ),
        )
        assertTrue(state.hasHslAdjustments)
        assertTrue(state.hasPixelEffects)

        com.example.domain.photo.PhotoPixelEffects.applyEffectsToPixels(pixels, 3, 1, state)

        val redOutR = (pixels[0] ushr 16) and 0xFF
        val redOutG = (pixels[0] ushr 8) and 0xFF
        val redOutB = pixels[0] and 0xFF
        // Red pixel should now be nearly desaturated gray (R ≈ G ≈ B)
        assertTrue("Red should be desaturated ($redOutR, $redOutG, $redOutB)", kotlin.math.abs(redOutR - redOutG) <= 2)

        // Blue pixel and neutral gray must stay unchanged
        assertEquals(pureBlue, pixels[1])
        assertEquals(neutralGray, pixels[2])

        // JSON serialization round-trips HSL map cleanly
        val decoded = json.decodeFromString<PhotoEditState>(json.encodeToString(state))
        assertEquals(state, decoded)
    }

    @Test
    fun `offline filter presets apply distinct matrices and blend accurately to original`() {
        val requiredPresets = listOf(
            PhotoFilterPreset.NATURAL,
            PhotoFilterPreset.WARM,
            PhotoFilterPreset.COOL,
            PhotoFilterPreset.VINTAGE,
            PhotoFilterPreset.BLACK_AND_WHITE,
            PhotoFilterPreset.CINEMATIC,
            PhotoFilterPreset.PORTRAIT,
        )
        val identity = PhotoColorMath.identityMatrix()
        requiredPresets.forEach { preset ->
            val matrix = PhotoColorMath.presetMatrix(preset)
            assertEquals(20, matrix.size)
            assertFalse("Preset $preset must visibly differ from identity", matrix.contentEquals(identity))

            // 0% intensity returns exact identity (original appearance)
            val zeroBlend = PhotoColorMath.buildColorMatrix(PhotoEditState(filter = preset, filterStrength = 0f))
            assertEquals(1f, zeroBlend[0], 0.001f)
            assertEquals(0f, zeroBlend[4], 0.001f)
        }

        // B&W must equalize RGB luminance rows
        val bw = PhotoColorMath.presetMatrix(PhotoFilterPreset.BLACK_AND_WHITE)
        assertEquals(bw[0], bw[5], 0.001f)
        assertEquals(bw[1], bw[6], 0.001f)
        assertEquals(bw[2], bw[12], 0.001f)

        // Warm increases red gain relative to blue; Cool increases blue gain relative to red
        val warm = PhotoColorMath.presetMatrix(PhotoFilterPreset.WARM)
        val cool = PhotoColorMath.presetMatrix(PhotoFilterPreset.COOL)
        assertTrue(warm[0] > warm[12])
        assertTrue(cool[12] > cool[0])
    }

    @Test
    fun `editing history supports reliable undo redo reset and clears redo on new edit`() {
        val initial = PhotoEditState(
            sourceAssetId = "asset-99",
            sourceUri = "file:///data/user/0/com.aistudio/files/dauson_media_links/asset-99.jpg",
            sourceDisplayName = "sunset.jpg",
            sourceWidth = 1920,
            sourceHeight = 1080,
        )
        val history = PhotoEditHistory(initialState = initial)
        assertFalse(history.canUndo)
        assertFalse(history.canRedo)

        val step1 = initial.copy(brightness = 0.25f)
        val step2 = step1.copy(filter = PhotoFilterPreset.VIVID)
        history.record(step1)
        history.record(step2)
        assertEquals(2, history.undoCount)

        val afterUndo1 = history.undo()
        assertEquals(step1, afterUndo1)
        assertTrue(history.canRedo)

        val afterRedo = history.redo()
        assertEquals(step2, afterRedo)

        // Undo once and record new edit -> redo stack must clear
        history.undo()
        val branched = step1.copy(saturation = 1.4f)
        history.record(branched)
        assertFalse(history.canRedo)
        assertEquals(branched, history.currentState)

        // Reset adjustments keeps original source and can itself be undone
        val reset = history.resetAdjustments()
        assertNotNull(reset)
        assertEquals(0f, reset!!.brightness, 0.001f)
        assertEquals(1f, reset.saturation, 0.001f)
        assertEquals(initial.sourceUri, reset.sourceUri)
        assertEquals(branched, history.undo())
    }

    @Test
    fun `project manifest saves reopens and preserves adjustments across source relink`() {
        val photoState = PhotoEditState(
            sourceAssetId = "photo-1",
            sourceUri = "file:///app/dauson_media_links/photo-1.webp",
            sourceDisplayName = "portrait.webp",
            sourceWidth = 2400,
            sourceHeight = 3200,
            cropRect = NormalizedCropRect(0.1f, 0.1f, 0.9f, 0.9f, CropAspectPreset.RATIO_3_4),
            rotationQuarterTurns = 3,
            straightenDegrees = -4.5f,
            flipHorizontal = true,
            resizeWidth = 1200,
            resizeHeight = 1600,
            brightness = 0.15f,
            contrast = 1.2f,
            saturation = 1.15f,
            warmth = 0.2f,
            tint = -0.1f,
            filter = PhotoFilterPreset.WARM_FILM,
            filterStrength = 0.8f,
        )
        val manifest = ProjectManifest(
            schemaVersion = ProjectManifest.CURRENT_SCHEMA_VERSION,
            projectId = "proj-photo-1",
            studioType = StudioType.PHOTO,
            createdInMode = EditingMode.STANDARD,
            targetWidth = 1200,
            targetHeight = 1600,
            targetFps = 0,
            linkedAssetIds = listOf("photo-1"),
            photoState = photoState,
        )

        val encoded = json.encodeToString(manifest)
        val reopened = json.decodeFromString<ProjectManifest>(encoded)

        assertEquals(manifest, reopened)
        assertEquals(photoState, reopened.photoState)

        // Relinking a missing source updates URI/metadata without altering non-destructive adjustments
        val relinked = reopened.photoState!!.copy(
            sourceUri = "file:///app/dauson_media_links/photo-1-relinked.webp",
        )
        assertEquals(0.15f, relinked.brightness, 0.001f)
        assertEquals(PhotoFilterPreset.WARM_FILM, relinked.filter)
        assertEquals(3, relinked.rotationQuarterTurns)
        assertTrue(relinked.flipHorizontal)

        // Legacy Phase 1/2 manifest without photoState still decodes cleanly
        val legacyJson = """{"schemaVersion":1,"projectId":"old-1","studioType":"PHOTO"}"""
        val legacy = json.decodeFromString<ProjectManifest>(legacyJson)
        assertNull(legacy.photoState)
    }

    @Test
    fun `feature gate integrates photo MVP tools and keeps unimplemented tools gated`() {
        assertTrue(FeatureGate.getFeatureAccess(StudioFeature.PHOTO_CROP_ROTATE, EditingMode.STANDARD).isUsableNow)
        assertTrue(FeatureGate.getFeatureAccess(StudioFeature.PHOTO_BASIC_ADJUSTMENTS, EditingMode.STANDARD).isUsableNow)
        assertTrue(FeatureGate.getFeatureAccess(StudioFeature.PHOTO_CROP_ROTATE, EditingMode.PROFESSIONAL).isUsableNow)
        assertTrue(FeatureGate.getFeatureAccess(StudioFeature.PHOTO_BASIC_ADJUSTMENTS, EditingMode.ADVANCED).isUsableNow)

        // Unimplemented Photo tools must not report isUsableNow = true
        assertFalse(FeatureGate.getFeatureAccess(StudioFeature.PHOTO_TEXT_OVERLAYS, EditingMode.ADVANCED).isUsableNow)
        assertFalse(FeatureGate.getFeatureAccess(StudioFeature.PHOTO_LAYERS_MASKS, EditingMode.ADVANCED).isUsableNow)
        assertFalse(FeatureGate.getFeatureAccess(StudioFeature.PHOTO_CURVES_HSL, EditingMode.ADVANCED).isUsableNow)
        assertFalse(FeatureGate.getFeatureAccess(StudioFeature.PHOTO_RAW_NONDESTRUCTIVE, EditingMode.ADVANCED).isUsableNow)

        // Export formats cover JPEG, PNG, and WebP
        assertEquals(
            setOf("image/jpeg", "image/png", "image/webp"),
            PhotoExportFormat.entries.map { it.mimeType }.toSet(),
        )
    }
}
