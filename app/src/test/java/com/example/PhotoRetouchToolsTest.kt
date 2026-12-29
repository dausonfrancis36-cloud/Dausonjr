package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.capabilities.AndroidDeviceCapabilityDetector
import com.example.data.local.db.DausonDatabase
import com.example.data.local.preferences.StudioPreferencesRepository
import com.example.data.local.storage.LocalStorageManager
import com.example.data.photo.PhotoCollageRenderer
import com.example.data.photo.PhotoExportResult
import com.example.data.photo.PhotoProcessingEngine
import com.example.data.repository.MediaLibraryRepository
import com.example.data.repository.ProjectRepository
import com.example.domain.model.NormalizedStrokePoint
import com.example.domain.model.PhotoBlurMode
import com.example.domain.model.PhotoBlurState
import com.example.domain.model.PhotoBlurStroke
import com.example.domain.model.PhotoEditState
import com.example.domain.model.PhotoExportFormat
import com.example.domain.model.RedEyeCorrection
import com.example.domain.photo.PhotoRetouchEffects
import com.example.ui.photo.PhotoEditorScreen
import com.example.ui.photo.PhotoEditorViewModel
import com.example.ui.photo.PhotoToolTab
import com.example.ui.theme.DausonStudioTheme
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowStatFs
import java.io.File
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhotoRetouchToolsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private fun createTestViewModel(context: Context): Pair<PhotoEditorViewModel, DausonDatabase> {
        val db = Room.inMemoryDatabaseBuilder(context, DausonDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val storage = LocalStorageManager(context)
        val engine = PhotoProcessingEngine(context)
        val vm = PhotoEditorViewModel(
            projectRepository = ProjectRepository(db.projectDao(), storage),
            mediaLibraryRepository = MediaLibraryRepository(context, db.mediaAssetDao(), storage),
            preferencesRepository = StudioPreferencesRepository(context),
            capabilityDetector = AndroidDeviceCapabilityDetector(context),
            photoEngine = engine,
            initialProjectId = null,
            collageRenderer = PhotoCollageRenderer(context, engine),
        )
        return vm to db
    }

    private fun createCheckerboardPng(file: File, width: Int = 200, height: Int = 200, cell: Int = 10) {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            for (y in 0 until height) {
                for (x in 0 until width) {
                    val isWhite = ((x / cell) + (y / cell)) % 2 == 0
                    bmp.setPixel(x, y, if (isWhite) Color.WHITE else Color.BLACK)
                }
            }
            file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } finally {
            bmp.recycle()
        }
    }

    private fun meanLumaContrast(bmp: Bitmap, startX: Int, startY: Int, size: Int): Double {
        var total = 0.0
        var count = 0
        for (y in startY until (startY + size - 1).coerceAtMost(bmp.height - 1)) {
            for (x in startX until (startX + size - 1).coerceAtMost(bmp.width - 1)) {
                val c = bmp.getPixel(x, y)
                val r = bmp.getPixel(x + 1, y)
                val d = bmp.getPixel(x, y + 1)
                total += abs(Color.red(c) - Color.red(r)) + abs(Color.red(c) - Color.red(d))
                count += 2
            }
        }
        return if (count > 0) total / count else 0.0
    }

    @Test
    fun `red eye removal corrects flash red preserves catchlights and surrounding colors and exports cleanly`() = runBlocking {
        val width = 100
        val height = 100
        val pixels = IntArray(width * height) { Color.rgb(60, 110, 180) } // blue background/iris

        // Paint red pupil centered at (50, 50)
        val redEyeColor = Color.rgb(220, 25, 25)
        for (y in 44..56) {
            for (x in 44..56) {
                pixels[y * width + x] = redEyeColor
            }
        }
        // Paint bright specular white catchlight at (48, 48)
        pixels[48 * width + 48] = Color.rgb(252, 248, 248)
        // Surrounding skin tone outside red-eye region
        val skinColor = Color.rgb(205, 160, 130)
        pixels[10 * width + 10] = skinColor

        PhotoRetouchEffects.applyRedEyeToPixels(
            pixels = pixels,
            width = width,
            height = height,
            corrections = listOf(
                RedEyeCorrection(id = "r1", x = 0.5f, y = 0.5f, radiusFraction = 0.14f, strength = 0.95f),
            ),
        )

        val fixedPupil = pixels[52 * width + 52]
        assertTrue("Expected red channel to drop sharply, got ${Color.red(fixedPupil)}", Color.red(fixedPupil) < 80)
        // Catchlight must stay bright
        val catchlight = pixels[48 * width + 48]
        assertTrue("Expected specular catchlight preserved, got ${Color.red(catchlight)}", Color.red(catchlight) > 235)
        // Surrounding blue & skin untouched
        assertEquals(Color.rgb(60, 110, 180), pixels[20 * width + 20])
        assertEquals(skinColor, pixels[10 * width + 10])

        // Full export verification preserving source file
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = PhotoProcessingEngine(context)
        ShadowStatFs.registerStats(context.filesDir.absolutePath, 100_000, 50_000, 50_000)
        val srcFile = File(context.cacheDir, "re_src_${System.nanoTime()}.png")
        val outFile = File(context.cacheDir, "re_out_${System.nanoTime()}.png")
        try {
            val srcBmp = Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888).apply {
                eraseColor(Color.rgb(70, 120, 190))
                for (y in 72..88) {
                    for (x in 72..88) {
                        setPixel(x, y, Color.rgb(230, 20, 20))
                    }
                }
            }
            srcFile.outputStream().use { srcBmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            srcBmp.recycle()
            val originalBytes = srcFile.readBytes()

            val state = PhotoEditState(
                sourceUri = Uri.fromFile(srcFile).toString(),
                sourceDisplayName = srcFile.name,
                sourceWidth = 160,
                sourceHeight = 160,
                redEyeCorrections = listOf(
                    RedEyeCorrection(id = "e1", x = 0.5f, y = 0.5f, radiusFraction = 0.12f, strength = 1f),
                ),
            )
            val res = engine.exportToLocalFile(state, outFile, PhotoExportFormat.PNG, 100)
            assertTrue("Expected red-eye export success, got $res", res is PhotoExportResult.Success)
            val exported = BitmapFactory.decodeFile(outFile.absolutePath)
            assertTrue("Expected center red reduced after export", Color.red(exported.getPixel(80, 80)) < 75)
            assertEquals(Color.rgb(70, 120, 190), exported.getPixel(15, 15))
            exported.recycle()
            assertTrue(srcFile.readBytes().contentEquals(originalBytes))
        } finally {
            srcFile.delete()
            outFile.delete()
        }
    }

    @Test
    fun `background blur keeps focus sharp and selective blur brush with eraser retains effect in export`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = PhotoProcessingEngine(context)
        ShadowStatFs.registerStats(context.filesDir.absolutePath, 100_000, 50_000, 50_000)

        val srcFile = File(context.cacheDir, "blur_src_${System.nanoTime()}.png")
        val bgOut = File(context.cacheDir, "blur_bg_out_${System.nanoTime()}.png")
        val selOut = File(context.cacheDir, "blur_sel_out_${System.nanoTime()}.png")
        try {
            createCheckerboardPng(srcFile, 200, 200, cell = 10)

            // 1. Background blur: center stays sharp, corner blurs strongly
            val bgState = PhotoEditState(
                sourceUri = Uri.fromFile(srcFile).toString(),
                sourceDisplayName = srcFile.name,
                sourceWidth = 200,
                sourceHeight = 200,
                blur = PhotoBlurState(
                    intensity = 0.9f,
                    mode = PhotoBlurMode.BACKGROUND,
                    focusX = 0.5f,
                    focusY = 0.5f,
                    focusRadius = 0.20f,
                ),
            )
            val bgRes = engine.exportToLocalFile(bgState, bgOut, PhotoExportFormat.PNG, 100)
            assertTrue("Expected background blur export success, got $bgRes", bgRes is PhotoExportResult.Success)
            val bgBmp = BitmapFactory.decodeFile(bgOut.absolutePath)
            val centerContrast = meanLumaContrast(bgBmp, 85, 85, 30)
            val cornerContrast = meanLumaContrast(bgBmp, 5, 5, 35)
            assertTrue(
                "Expected sharp center ($centerContrast) > blurred corner ($cornerContrast)",
                centerContrast > cornerContrast * 2.5,
            )
            bgBmp.recycle()

            // 2. Selective blur brush + eraser: left blurred, middle erased back to sharp, right untouched sharp
            val selState = PhotoEditState(
                sourceUri = Uri.fromFile(srcFile).toString(),
                sourceDisplayName = srcFile.name,
                sourceWidth = 200,
                sourceHeight = 200,
                blur = PhotoBlurState(
                    intensity = 0.9f,
                    mode = PhotoBlurMode.SELECTIVE,
                    strokes = listOf(
                        PhotoBlurStroke(
                            id = "b1",
                            points = listOf(
                                NormalizedStrokePoint(0.20f, 0.50f),
                                NormalizedStrokePoint(0.60f, 0.50f),
                            ),
                            sizeFraction = 0.22f,
                            isEraser = false,
                        ),
                        PhotoBlurStroke(
                            id = "e1",
                            points = listOf(NormalizedStrokePoint(0.55f, 0.50f)),
                            sizeFraction = 0.24f,
                            isEraser = true,
                        ),
                    ),
                ),
            )
            val selRes = engine.exportToLocalFile(selState, selOut, PhotoExportFormat.PNG, 100)
            assertTrue("Expected selective blur export success, got $selRes", selRes is PhotoExportResult.Success)
            val selBmp = BitmapFactory.decodeFile(selOut.absolutePath)
            val blurredSpot = meanLumaContrast(selBmp, 30, 88, 25)
            val erasedSpot = meanLumaContrast(selBmp, 100, 88, 25)
            val untouchedSpot = meanLumaContrast(selBmp, 165, 88, 25)
            assertTrue(
                "Expected erased spot ($erasedSpot) sharper than blurred spot ($blurredSpot)",
                erasedSpot > blurredSpot * 2.0,
            )
            assertTrue(
                "Expected untouched spot ($untouchedSpot) sharper than blurred spot ($blurredSpot)",
                untouchedSpot > blurredSpot * 2.0,
            )
            selBmp.recycle()
        } finally {
            srcFile.delete()
            bgOut.delete()
            selOut.delete()
        }
    }

    @Test
    fun `red eye and blur support undo redo reset and JSON round trip`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val (vm, db) = createTestViewModel(context)
        try {
            vm.addRedEyeCorrection(0.35f, 0.40f)
            assertEquals(1, vm.uiState.value.editState.redEyeCorrections.size)
            assertTrue(vm.uiState.value.editState.hasPixelEffects)
            vm.undo()
            assertTrue(vm.uiState.value.editState.redEyeCorrections.isEmpty())
            vm.redo()
            assertEquals(1, vm.uiState.value.editState.redEyeCorrections.size)
            vm.clearAllRedEyeCorrections()
            assertTrue(vm.uiState.value.editState.redEyeCorrections.isEmpty())

            vm.setBlurMode(PhotoBlurMode.SELECTIVE)
            vm.updateBlurIntensityLive(0.7f)
            vm.commitCurrentDraft()
            vm.commitBlurStroke(
                PhotoBlurStroke(
                    id = "s1",
                    points = listOf(NormalizedStrokePoint(0.2f, 0.2f)),
                    sizeFraction = 0.10f,
                )
            )
            assertTrue(vm.uiState.value.editState.blur.isActive)
            vm.undo()
            assertTrue(vm.uiState.value.editState.blur.strokes.isEmpty())
            vm.redo()
            assertEquals(1, vm.uiState.value.editState.blur.strokes.size)
            vm.resetBlur()
            assertFalse(vm.uiState.value.editState.blur.isActive)

            val state = PhotoEditState(
                sourceUri = "file:///tmp/photo.jpg",
                redEyeCorrections = listOf(RedEyeCorrection("r1", 0.4f, 0.4f)),
                blur = PhotoBlurState(intensity = 0.6f, mode = PhotoBlurMode.BACKGROUND),
            )
            val decoded = json.decodeFromString<PhotoEditState>(json.encodeToString(state))
            assertEquals(state, decoded)

            val legacy = json.decodeFromString<PhotoEditState>("""{"sourceUri":"file:///old.jpg"}""")
            assertTrue(legacy.redEyeCorrections.isEmpty())
            assertFalse(legacy.blur.isActive)
        } finally {
            db.close()
        }
    }

    @Test
    fun `red eye and blur tabs render live preview overlay and controls`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val (vm, db) = createTestViewModel(context)
        try {
            val sample = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888).apply {
                eraseColor(Color.rgb(50, 70, 95))
            }
            val sampleImage = sample.asImageBitmap()

            composeRule.setContent {
                val liveState = vm.uiState.collectAsStateWithLifecycle().value
                DausonStudioTheme(darkTheme = true) {
                    PhotoEditorScreen(
                        state = liveState.copy(
                            previewBitmap = sampleImage,
                            previewWidth = 400,
                            previewHeight = 300,
                            outputWidth = 400,
                            outputHeight = 300,
                            editState = liveState.editState.copy(
                                sourceUri = "file:///tmp/sample.jpg",
                                sourceDisplayName = "sample.jpg",
                                sourceWidth = 400,
                                sourceHeight = 300,
                            ),
                        ),
                        viewModel = vm,
                        onNavigateBack = {},
                        onOpenModeSelection = {},
                    )
                }
            }

            composeRule.waitForIdle()
            vm.selectTab(PhotoToolTab.RED_EYE)
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("photo_retouch_overlay").assertIsDisplayed()
            composeRule.onNodeWithTag("photo_redeye_size_slider").assertIsDisplayed()
            composeRule.onNodeWithTag("photo_redeye_strength_slider").assertIsDisplayed()

            vm.selectTab(PhotoToolTab.BLUR)
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("photo_retouch_overlay").assertIsDisplayed()
            composeRule.onNodeWithTag("photo_blur_mode_background").assertIsDisplayed()
            composeRule.onNodeWithTag("photo_blur_mode_selective").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("photo_blur_tool_eraser").performScrollTo().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("photo_blur_brush_size_slider").performScrollTo().assertIsDisplayed()
        } finally {
            db.close()
        }
    }
}
