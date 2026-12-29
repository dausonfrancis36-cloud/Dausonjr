package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.capabilities.AndroidDeviceCapabilityDetector
import com.example.data.local.db.DausonDatabase
import com.example.data.local.preferences.StudioPreferencesRepository
import com.example.data.local.storage.LocalStorageManager
import com.example.data.photo.PhotoCollageRenderer
import com.example.data.photo.PhotoExportResult
import com.example.data.photo.PhotoOverlayRenderer
import com.example.data.photo.PhotoProcessingEngine
import com.example.data.repository.MediaLibraryRepository
import com.example.data.repository.ProjectRepository
import com.example.domain.model.CollageLayout
import com.example.domain.model.CollageSlot
import com.example.domain.model.NormalizedStrokePoint
import com.example.domain.model.PhotoBrushStroke
import com.example.domain.model.PhotoCollageState
import com.example.domain.model.PhotoCreativeDefaults
import com.example.domain.model.PhotoEditState
import com.example.domain.model.PhotoExportFormat
import com.example.domain.model.PhotoFontFamily
import com.example.domain.model.PhotoTextAlign
import com.example.domain.model.PhotoWatermarkPosition
import com.example.domain.model.PhotoWatermarkState
import com.example.domain.model.PhotoWatermarkType
import com.example.ui.photo.PhotoEditorScreen
import com.example.ui.photo.PhotoEditorViewModel
import com.example.ui.photo.PhotoToolTab
import com.example.ui.theme.DausonStudioTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowStatFs
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhotoCreativeToolsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private fun createTestViewModel(
        context: Context,
    ): Triple<PhotoEditorViewModel, DausonDatabase, StudioPreferencesRepository> {
        val db = Room.inMemoryDatabaseBuilder(context, DausonDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val storage = LocalStorageManager(context)
        val engine = PhotoProcessingEngine(context)
        val prefs = StudioPreferencesRepository(context)
        val vm = PhotoEditorViewModel(
            projectRepository = ProjectRepository(db.projectDao(), storage),
            mediaLibraryRepository = MediaLibraryRepository(context, db.mediaAssetDao(), storage),
            preferencesRepository = prefs,
            capabilityDetector = AndroidDeviceCapabilityDetector(context),
            photoEngine = engine,
            initialProjectId = null,
            collageRenderer = PhotoCollageRenderer(context, engine),
        )
        return Triple(vm, db, prefs)
    }

    private fun writeSolidPng(file: File, color: Int, width: Int = 160, height: Int = 160) {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            eraseColor(color)
        }
        try {
            file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } finally {
            bmp.recycle()
        }
    }

    @Test
    fun `collage layouts and export work for 2 4 and 6 photos with spacing background and watermark`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = PhotoProcessingEngine(context)
        val renderer = PhotoCollageRenderer(context, engine)

        val tempFiles = mutableListOf<File>()
        try {
            val colors = listOf(Color.RED, Color.GREEN, Color.BLUE, Color.YELLOW, Color.CYAN, Color.MAGENTA)
            val colorFiles = colors.mapIndexed { idx, color ->
                File(context.cacheDir, "collage_src_${idx}_${System.nanoTime()}.png").also {
                    writeSolidPng(it, color)
                    tempFiles.add(it)
                }
            }

            // 1. 2-photo side-by-side collage
            val twoOut = File(context.cacheDir, "collage_2_${System.nanoTime()}.png").also(tempFiles::add)
            val twoCollage = PhotoCollageState(
                layout = PhotoCreativeDefaults.recommendedLayoutForCount(2),
                slots = colorFiles.take(2).mapIndexed { i, f -> CollageSlot("s$i", Uri.fromFile(f).toString()) },
                spacingFraction = 0.04f,
                cornerRadiusFraction = 0.02f,
                backgroundColorArgb = 0xFF101820L,
                applyWatermark = false,
            )
            assertEquals(CollageLayout.SPLIT_2_HORIZONTAL, twoCollage.layout)
            val twoRes = renderer.exportCollageToLocalFile(twoCollage, PhotoWatermarkState(), twoOut, PhotoExportFormat.PNG, 100, 512)
            assertTrue("Expected 2-photo export success, got $twoRes", twoRes is PhotoExportResult.Success)
            val twoBmp = BitmapFactory.decodeFile(twoOut.absolutePath)
            assertEquals(512, twoBmp.width)
            assertEquals(512, twoBmp.height)
            // Outer border pixel must match background color
            assertEquals(0xFF101820.toInt(), twoBmp.getPixel(2, 2))
            // Left and right halves must match red and green
            assertEquals(Color.RED, twoBmp.getPixel(128, 256))
            assertEquals(Color.GREEN, twoBmp.getPixel(384, 256))
            twoBmp.recycle()

            // 2. 4-photo 2x2 grid collage with active watermark
            val fourOut = File(context.cacheDir, "collage_4_${System.nanoTime()}.png").also(tempFiles::add)
            val fourCollage = PhotoCollageState(
                layout = PhotoCreativeDefaults.recommendedLayoutForCount(4),
                slots = colorFiles.take(4).mapIndexed { i, f -> CollageSlot("s$i", Uri.fromFile(f).toString()) },
                spacingFraction = 0.02f,
                cornerRadiusFraction = 0.01f,
                backgroundColorArgb = 0xFF000000L,
                applyWatermark = true,
            )
            assertEquals(CollageLayout.GRID_2X2, fourCollage.layout)
            val watermark = PhotoWatermarkState(
                type = PhotoWatermarkType.TEXT,
                text = "©",
                position = PhotoWatermarkPosition.CENTER,
                sizeFraction = 0.3f,
                opacity = 1f,
                colorArgb = 0xFFFFFFFFL,
            )
            val fourRes = renderer.exportCollageToLocalFile(fourCollage, watermark, fourOut, PhotoExportFormat.PNG, 100, 512)
            assertTrue("Expected 4-photo export success, got $fourRes", fourRes is PhotoExportResult.Success)
            val fourBmp = BitmapFactory.decodeFile(fourOut.absolutePath)
            assertEquals(Color.RED, fourBmp.getPixel(100, 100))
            assertEquals(Color.GREEN, fourBmp.getPixel(412, 100))
            assertEquals(Color.BLUE, fourBmp.getPixel(100, 412))
            assertEquals(Color.YELLOW, fourBmp.getPixel(412, 412))
            fourBmp.recycle()

            // 3. 6-photo grid collage
            val sixOut = File(context.cacheDir, "collage_6_${System.nanoTime()}.png").also(tempFiles::add)
            val sixCollage = PhotoCollageState(
                layout = PhotoCreativeDefaults.recommendedLayoutForCount(6),
                slots = colorFiles.mapIndexed { i, f -> CollageSlot("s$i", Uri.fromFile(f).toString()) },
                spacingFraction = 0.02f,
                cornerRadiusFraction = 0f,
                backgroundColorArgb = 0xFFFFFFFFL,
                applyWatermark = false,
            )
            assertEquals(CollageLayout.GRID_2X3, sixCollage.layout)
            val sixRes = renderer.exportCollageToLocalFile(sixCollage, PhotoWatermarkState(), sixOut, PhotoExportFormat.PNG, 100, 512)
            assertTrue("Expected 6-photo export success, got $sixRes", sixRes is PhotoExportResult.Success)
            val sixBmp = BitmapFactory.decodeFile(sixOut.absolutePath)
            assertEquals(Color.RED, sixBmp.getPixel(85, 128))
            assertEquals(Color.GREEN, sixBmp.getPixel(256, 128))
            assertEquals(Color.BLUE, sixBmp.getPixel(426, 128))
            assertEquals(Color.YELLOW, sixBmp.getPixel(85, 384))
            assertEquals(Color.CYAN, sixBmp.getPixel(256, 384))
            assertEquals(Color.MAGENTA, sixBmp.getPixel(426, 384))
            sixBmp.recycle()
        } finally {
            tempFiles.forEach { it.delete() }
        }
    }

    @Test
    fun `drawing brush strokes erase cleanly without punching holes in photo and support undo redo`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = PhotoProcessingEngine(context)
        ShadowStatFs.registerStats(context.filesDir.absolutePath, 100_000, 50_000, 50_000)

        val srcFile = File(context.cacheDir, "draw_src_${System.nanoTime()}.png")
        val outFile = File(context.cacheDir, "draw_out_${System.nanoTime()}.png")
        val (vm, db, _) = createTestViewModel(context)
        try {
            val baseColor = Color.rgb(20, 80, 140)
            writeSolidPng(srcFile, baseColor, 200, 200)

            val redStroke = PhotoBrushStroke(
                id = "red1",
                points = listOf(NormalizedStrokePoint(0.2f, 0.5f), NormalizedStrokePoint(0.8f, 0.5f)),
                colorArgb = 0xFFFF0000L,
                sizeFraction = 0.08f,
                opacity = 1f,
                isEraser = false,
            )
            val eraserStroke = PhotoBrushStroke(
                id = "erase1",
                points = listOf(NormalizedStrokePoint(0.5f, 0.5f)),
                sizeFraction = 0.10f,
                isEraser = true,
            )

            // ViewModel undo/redo & clear-all behavior
            vm.commitBrushStroke(redStroke)
            assertEquals(1, vm.uiState.value.editState.drawingStrokes.size)
            vm.commitBrushStroke(eraserStroke)
            assertEquals(2, vm.uiState.value.editState.drawingStrokes.size)
            vm.undo()
            assertEquals(1, vm.uiState.value.editState.drawingStrokes.size)
            vm.redo()
            assertEquals(2, vm.uiState.value.editState.drawingStrokes.size)
            vm.clearAllBrushStrokes()
            assertTrue(vm.uiState.value.editState.drawingStrokes.isEmpty())
            vm.undo()
            assertEquals(2, vm.uiState.value.editState.drawingStrokes.size)

            // Export pixel verification: red stroke preserved at (50, 100), erased back to baseColor at (100, 100)
            val state = PhotoEditState(
                sourceUri = Uri.fromFile(srcFile).toString(),
                sourceDisplayName = srcFile.name,
                sourceWidth = 200,
                sourceHeight = 200,
                drawingStrokes = listOf(redStroke, eraserStroke),
            )
            val exportRes = engine.exportToLocalFile(state, outFile, PhotoExportFormat.PNG, 100)
            assertTrue("Expected draw export success, got $exportRes", exportRes is PhotoExportResult.Success)
            val exported = BitmapFactory.decodeFile(outFile.absolutePath)
            assertEquals(Color.RED, exported.getPixel(50, 100))
            assertEquals(baseColor, exported.getPixel(100, 100))
            exported.recycle()
        } finally {
            db.close()
            srcFile.delete()
            outFile.delete()
        }
    }

    @Test
    fun `watermark supports text and image export positioning and preference persistence`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = PhotoProcessingEngine(context)
        ShadowStatFs.registerStats(context.filesDir.absolutePath, 100_000, 50_000, 50_000)

        val srcFile = File(context.cacheDir, "wm_src_${System.nanoTime()}.png")
        val logoFile = File(context.cacheDir, "wm_logo_${System.nanoTime()}.png")
        val textOut = File(context.cacheDir, "wm_text_out_${System.nanoTime()}.png")
        val logoOut = File(context.cacheDir, "wm_logo_out_${System.nanoTime()}.png")
        val (_, db, prefs) = createTestViewModel(context)
        try {
            val baseColor = Color.rgb(15, 25, 45)
            writeSolidPng(srcFile, baseColor, 200, 200)
            writeSolidPng(logoFile, Color.GREEN, 64, 64)

            // 1. Text watermark pixel verification + JSON round trip
            val textWm = PhotoWatermarkState(
                type = PhotoWatermarkType.TEXT,
                text = "DAUSON",
                position = PhotoWatermarkPosition.BOTTOM_RIGHT,
                sizeFraction = 0.35f,
                opacity = 1f,
                colorArgb = 0xFFFFFF00L,
                fontFamily = PhotoFontFamily.MONO,
                alignment = PhotoTextAlign.RIGHT,
                marginFraction = 0.04f,
            )
            val encoded = json.encodeToString(textWm)
            prefs.setSavedWatermarkJson(encoded)
            val stored = prefs.savedWatermarkJsonFlow.first()
            assertEquals(textWm, json.decodeFromString<PhotoWatermarkState>(stored!!))

            val textState = PhotoEditState(
                sourceUri = Uri.fromFile(srcFile).toString(),
                sourceDisplayName = srcFile.name,
                sourceWidth = 200,
                sourceHeight = 200,
                watermark = textWm,
            )
            val textRes = engine.exportToLocalFile(textState, textOut, PhotoExportFormat.PNG, 100)
            assertTrue("Expected text wm export success, got $textRes", textRes is PhotoExportResult.Success)
            val textBmp = BitmapFactory.decodeFile(textOut.absolutePath)
            var alteredBottomRight = false
            for (y in 150 until 195) {
                for (x in 110 until 195) {
                    if (textBmp.getPixel(x, y) != baseColor) {
                        alteredBottomRight = true
                        break
                    }
                }
                if (alteredBottomRight) break
            }
            assertTrue("Expected text watermark pixels in bottom-right region", alteredBottomRight)
            textBmp.recycle()

            // 2. Image logo watermark export verification
            val logoWm = PhotoWatermarkState(
                type = PhotoWatermarkType.IMAGE,
                imageUri = Uri.fromFile(logoFile).toString(),
                position = PhotoWatermarkPosition.CENTER,
                sizeFraction = 0.40f,
                opacity = 1f,
            )
            val logoState = PhotoEditState(
                sourceUri = Uri.fromFile(srcFile).toString(),
                sourceDisplayName = srcFile.name,
                sourceWidth = 200,
                sourceHeight = 200,
                watermark = logoWm,
            )
            val logoRes = engine.exportToLocalFile(logoState, logoOut, PhotoExportFormat.PNG, 100)
            assertTrue("Expected logo wm export success, got $logoRes", logoRes is PhotoExportResult.Success)
            val logoBmp = BitmapFactory.decodeFile(logoOut.absolutePath)
            assertEquals(Color.GREEN, logoBmp.getPixel(100, 100))
            assertNotEquals(baseColor, logoBmp.getPixel(100, 100))
            logoBmp.recycle()

            // Verify clearing watermark preference works
            prefs.setSavedWatermarkJson(null)
            assertEquals(null, prefs.savedWatermarkJsonFlow.first())

            // Verify legacy JSON without drawingStrokes or watermark deserializes cleanly
            val legacy = json.decodeFromString<PhotoEditState>("""{"sourceUri":"file:///old.jpg","brightness":0.0}""")
            assertTrue(legacy.drawingStrokes.isEmpty())
            assertFalse(legacy.watermark.isActive)
        } finally {
            db.close()
            srcFile.delete()
            logoFile.delete()
            textOut.delete()
            logoOut.delete()
        }
    }

    @Test
    fun `creative tool tabs render live preview controls for draw watermark and collage`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val (vm, db, _) = createTestViewModel(context)
        try {
            val sample = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888).apply {
                eraseColor(Color.rgb(40, 60, 90))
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
            vm.selectTab(PhotoToolTab.DRAW)
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("photo_draw_mode_brush").assertIsDisplayed()
            composeRule.onNodeWithTag("photo_draw_mode_eraser").assertIsDisplayed()
            composeRule.onNodeWithTag("photo_overlays_canvas").assertIsDisplayed()

            vm.selectTab(PhotoToolTab.WATERMARK)
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("photo_watermark_type_text").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("photo_watermark_text_input").assertIsDisplayed()
            composeRule.onNodeWithTag("photo_overlays_canvas").assertIsDisplayed()

            vm.selectTab(PhotoToolTab.COLLAGE)
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("photo_collage_pick_button").assertIsDisplayed()
            composeRule.onNodeWithTag("photo_collage_stage_pick_button").assertIsDisplayed()
        } finally {
            db.close()
        }
    }
}
