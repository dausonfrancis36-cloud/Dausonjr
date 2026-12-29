package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.capabilities.AndroidDeviceCapabilityDetector
import com.example.data.local.db.DausonDatabase
import com.example.data.local.preferences.StudioPreferencesRepository
import com.example.data.local.storage.LocalStorageManager
import com.example.data.photo.PhotoExportResult
import com.example.data.photo.PhotoProcessingEngine
import com.example.data.repository.MediaLibraryRepository
import com.example.data.repository.ProjectRepository
import com.example.domain.model.HslColorChannel
import com.example.domain.model.NormalizedCropRect
import com.example.domain.model.PhotoEditState
import com.example.domain.model.PhotoExportFormat
import com.example.domain.model.PhotoFilterPreset
import com.example.domain.photo.PhotoColorMath
import com.example.domain.photo.PhotoPixelEffects
import com.example.ui.photo.PhotoEditorScreen
import com.example.ui.photo.PhotoEditorUiState
import com.example.ui.photo.PhotoEditorViewModel
import com.example.ui.photo.PhotoToolTab
import com.example.ui.theme.DausonStudioTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowStatFs
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class PhotoLivePreviewRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun createTestViewModel(context: Context): Pair<PhotoEditorViewModel, DausonDatabase> {
        val db = Room.inMemoryDatabaseBuilder(context, DausonDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val storage = LocalStorageManager(context)
        val projectRepo = ProjectRepository(db.projectDao(), storage)
        val mediaRepo = MediaLibraryRepository(context, db.mediaAssetDao(), storage)
        val prefsRepo = StudioPreferencesRepository(context)
        val caps = AndroidDeviceCapabilityDetector(context)
        val engine = PhotoProcessingEngine(context)
        val vm = PhotoEditorViewModel(
            projectRepository = projectRepo,
            mediaLibraryRepository = mediaRepo,
            preferencesRepository = prefsRepo,
            capabilityDetector = caps,
            photoEngine = engine,
            initialProjectId = null,
        )
        return vm to db
    }

    @Test
    fun `portrait phone layout keeps photo preview large and visible across all tool tabs`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val (vm, db) = createTestViewModel(context)
        try {
            val sample = Bitmap.createBitmap(800, 600, Bitmap.Config.ARGB_8888).apply {
                eraseColor(Color.rgb(80, 140, 200))
            }
            val loadedState = PhotoEditorUiState(
                editState = PhotoEditState(
                    sourceUri = "file:///tmp/sample.jpg",
                    sourceDisplayName = "sample.jpg",
                    sourceWidth = 800,
                    sourceHeight = 600,
                ),
                previewBitmap = sample.asImageBitmap(),
                previewWidth = 800,
                previewHeight = 600,
                outputWidth = 800,
                outputHeight = 600,
            )

            composeRule.setContent {
                val liveState = vm.uiState.collectAsStateWithLifecycle().value
                DausonStudioTheme(darkTheme = true) {
                    PhotoEditorScreen(
                        state = loadedState.copy(
                            activeTab = liveState.activeTab,
                            editState = liveState.editState.copy(
                                sourceUri = loadedState.editState.sourceUri,
                                sourceDisplayName = loadedState.editState.sourceDisplayName,
                                sourceWidth = 800,
                                sourceHeight = 600,
                            ),
                        ),
                        viewModel = vm,
                        onNavigateBack = {},
                        onOpenModeSelection = {},
                    )
                }
            }

            // Default ADJUST tab (tallest scrollable panel) MUST keep preview large & visible.
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("photo_preview_image").assertIsDisplayed()
            val adjustBounds = composeRule.onNodeWithTag("photo_preview_image").getUnclippedBoundsInRoot()
            assertTrue("Expected visible width > 200dp on ADJUST, got ${adjustBounds.width}", adjustBounds.width.value > 200f)
            assertTrue("Expected visible height > 200dp on ADJUST, got ${adjustBounds.height}", adjustBounds.height.value > 200f)

            // Switch to CROP tab -> preview stays visible and crop overlay appears.
            composeRule.onNodeWithTag("photo_tab_crop").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("photo_preview_image").assertIsDisplayed()
            composeRule.onNodeWithTag("photo_crop_overlay").assertIsDisplayed()
            val cropBounds = composeRule.onNodeWithTag("photo_preview_image").getUnclippedBoundsInRoot()
            assertTrue("Expected visible height > 200dp on CROP, got ${cropBounds.height}", cropBounds.height.value > 200f)

            // Switch to FILTERS tab -> preview stays visible.
            composeRule.onNodeWithTag("photo_tab_filters").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("photo_preview_image").assertIsDisplayed()

            // Switch to RESIZE tab (scroll horizontal tab bar) -> preview stays visible.
            vm.selectTab(PhotoToolTab.RESIZE)
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("photo_preview_image").assertIsDisplayed()

            // Switch back to ADJUST -> preview still large & visible.
            vm.selectTab(PhotoToolTab.ADJUST)
            composeRule.waitForIdle()
            val returnBounds = composeRule.onNodeWithTag("photo_preview_image").getUnclippedBoundsInRoot()
            assertTrue("Expected visible height > 200dp returning to ADJUST, got ${returnBounds.height}", returnBounds.height.value > 200f)
        } finally {
            db.close()
        }
    }

    @Test
    fun `export matches preview pixel-effect and ColorMatrix order and preserves original file`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = PhotoProcessingEngine(context)

        val srcFile = File(context.cacheDir, "live_preview_src_${System.nanoTime()}.png")
        val outFile = File(context.cacheDir, "live_preview_out_${System.nanoTime()}.png")
        ShadowStatFs.registerStats(context.filesDir.absolutePath, 100_000, 50_000, 50_000)
        try {
            // Vivid red square so HSL Red Luminance behaves differently depending on B&W order.
            val srcBitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
                eraseColor(Color.rgb(220, 40, 40))
            }
            srcFile.outputStream().use { out ->
                srcBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            val originalBytes = srcFile.readBytes()

            val editState = PhotoEditState(
                sourceUri = Uri.fromFile(srcFile).toString(),
                sourceDisplayName = srcFile.name,
                sourceWidth = 64,
                sourceHeight = 64,
                cropRect = NormalizedCropRect(0f, 0f, 0.5f, 1f),
                rotationQuarterTurns = 1,
                hslAdjustments = mapOf(
                    HslColorChannel.RED to com.example.domain.model.HslChannelAdjustment(luminance = -0.6f),
                ),
                filter = PhotoFilterPreset.BLACK_AND_WHITE,
                filterStrength = 1f,
            )

            // 1. Export through the real PhotoProcessingEngine path.
            val exportResult = engine.exportToLocalFile(
                state = editState,
                outputFile = outFile,
                format = PhotoExportFormat.PNG,
                quality = 100,
            )
            assertTrue("Expected export success, got $exportResult", exportResult is PhotoExportResult.Success)
            val exported = BitmapFactory.decodeFile(outFile.absolutePath)
            val exportedPixel = exported.getPixel(16, 16)

            // 2. Preview path: geometry -> pixel effects (colorMatrix=null) -> GPU ColorMatrix.
            val previewNoColor = engine.renderPreviewBitmap(
                basePreviewBitmap = srcBitmap,
                state = editState,
                applyCrop = true,
                maxRenderDimension = 1440,
                applyColorFilter = false,
            )
            val previewPixel = previewNoColor.getPixel(16, 16)
            val m = PhotoColorMath.buildColorMatrix(editState)
            val pr = (Color.red(previewPixel) * m[0] + Color.green(previewPixel) * m[1] + Color.blue(previewPixel) * m[2] + m[4]).coerceIn(0f, 255f)
            val pg = (Color.red(previewPixel) * m[5] + Color.green(previewPixel) * m[6] + Color.blue(previewPixel) * m[7] + m[9]).coerceIn(0f, 255f)
            val pb = (Color.red(previewPixel) * m[10] + Color.green(previewPixel) * m[11] + Color.blue(previewPixel) * m[12] + m[14]).coerceIn(0f, 255f)

            // Export and Preview must match closely (within 2 quantization steps).
            assertEquals(pr, Color.red(exportedPixel).toFloat(), 2f)
            assertEquals(pg, Color.green(exportedPixel).toFloat(), 2f)
            assertEquals(pb, Color.blue(exportedPixel).toFloat(), 2f)

            // Rotate 90° (64x64 -> 64x64), then crop left half (0..0.5) -> 32x64 output, original untouched.
            assertEquals(32, exported.width)
            assertEquals(64, exported.height)
            assertEquals(exported.width, previewNoColor.width)
            assertEquals(exported.height, previewNoColor.height)
            assertTrue(srcFile.readBytes().contentEquals(originalBytes))

            // Verify pixel effects + B&W actually altered the color from original red.
            assertNotEquals(Color.rgb(220, 40, 40), exportedPixel)

            // Verify neutral state returns identity preview pixel with no unexpected alteration.
            val plain = intArrayOf(Color.rgb(220, 40, 40))
            PhotoPixelEffects.applyEffectsToPixels(plain, 1, 1, PhotoEditState())
            assertEquals(Color.rgb(220, 40, 40), plain[0])
        } finally {
            srcFile.delete()
            outFile.delete()
        }
    }

    @Test
    fun `photo editor view model switching tabs preserves adjustments and updates crop and resize`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val (vm, db) = createTestViewModel(context)
        try {
            vm.updateBrightnessLive(0.3f)
            vm.updateContrastLive(1.25f)
            vm.updateWarmthLive(0.2f)
            vm.updateTintLive(-0.1f)
            vm.updateSaturationLive(1.3f)
            vm.updateVibranceLive(0.25f)
            vm.updateHighlightsLive(-0.4f)
            vm.updateShadowsLive(0.5f)
            vm.updateSharpnessLive(0.6f)
            vm.updateClarityLive(0.3f)
            vm.updateVignetteIntensityLive(0.4f)
            vm.updateFilmGrainLive(0.5f)
            vm.updateHslHueLive(HslColorChannel.BLUE, 0.25f)
            vm.selectFilter(PhotoFilterPreset.CINEMATIC)
            vm.commitCurrentDraft()

            vm.selectTab(PhotoToolTab.CROP)
            vm.rotateRight90()
            vm.selectTab(PhotoToolTab.FILTERS)
            vm.selectTab(PhotoToolTab.RESIZE)
            vm.selectTab(PhotoToolTab.ADJUST)

            val afterSwitch = vm.uiState.value.editState
            assertEquals(0.3f, afterSwitch.brightness, 0.001f)
            assertEquals(1.25f, afterSwitch.contrast, 0.001f)
            assertEquals(0.2f, afterSwitch.warmth, 0.001f)
            assertEquals(-0.1f, afterSwitch.tint, 0.001f)
            assertEquals(1.3f, afterSwitch.saturation, 0.001f)
            assertEquals(0.25f, afterSwitch.vibrance, 0.001f)
            assertEquals(-0.4f, afterSwitch.highlights, 0.001f)
            assertEquals(0.5f, afterSwitch.shadows, 0.001f)
            assertEquals(0.6f, afterSwitch.sharpness, 0.001f)
            assertEquals(0.3f, afterSwitch.clarity, 0.001f)
            assertEquals(0.4f, afterSwitch.vignetteIntensity, 0.001f)
            assertEquals(0.5f, afterSwitch.filmGrain, 0.001f)
            assertEquals(0.25f, afterSwitch.hslAdjustments[HslColorChannel.BLUE]?.hue ?: 0f, 0.001f)
            assertEquals(PhotoFilterPreset.CINEMATIC, afterSwitch.filter)
            assertEquals(1, afterSwitch.rotationQuarterTurns)

            vm.resetAllAdjustments()
            val afterReset = vm.uiState.value.editState
            assertEquals(0f, afterReset.brightness, 0.001f)
            assertEquals(1f, afterReset.contrast, 0.001f)
            assertEquals(0, afterReset.rotationQuarterTurns)
            assertEquals(PhotoFilterPreset.NONE, afterReset.filter)
            assertTrue(afterReset.hslAdjustments.isEmpty())
        } finally {
            db.close()
        }
    }
}
