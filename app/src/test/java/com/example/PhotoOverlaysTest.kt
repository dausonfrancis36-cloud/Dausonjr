package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.capabilities.AndroidDeviceCapabilityDetector
import com.example.data.local.db.DausonDatabase
import com.example.data.local.preferences.StudioPreferencesRepository
import com.example.data.local.storage.LocalStorageManager
import com.example.data.photo.PhotoExportResult
import com.example.data.photo.PhotoOverlayRenderer
import com.example.data.photo.PhotoProcessingEngine
import com.example.data.repository.MediaLibraryRepository
import com.example.data.repository.ProjectRepository
import com.example.domain.model.PhotoEditState
import com.example.domain.model.PhotoExportFormat
import com.example.domain.model.PhotoFontFamily
import com.example.domain.model.PhotoFramePreset
import com.example.domain.model.PhotoGraphicKind
import com.example.domain.model.PhotoGraphicOverlay
import com.example.domain.model.PhotoOverlayDefaults
import com.example.domain.model.PhotoShapeType
import com.example.domain.model.PhotoStickerPreset
import com.example.domain.model.PhotoTextAlign
import com.example.domain.model.PhotoTextOverlay
import com.example.ui.photo.PhotoEditorScreen
import com.example.ui.photo.PhotoEditorViewModel
import com.example.ui.photo.PhotoToolTab
import com.example.ui.theme.DausonStudioTheme
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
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
class PhotoOverlaysTest {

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
        val vm = PhotoEditorViewModel(
            projectRepository = ProjectRepository(db.projectDao(), storage),
            mediaLibraryRepository = MediaLibraryRepository(context, db.mediaAssetDao(), storage),
            preferencesRepository = StudioPreferencesRepository(context),
            capabilityDetector = AndroidDeviceCapabilityDetector(context),
            photoEngine = PhotoProcessingEngine(context),
            initialProjectId = null,
        )
        return vm to db
    }

    @Test
    fun `text overlay supports add edit style move rotate delete and undo redo`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val (vm, db) = createTestViewModel(context)
        try {
            vm.addTextOverlay("Hello Dauson")
            val addedId = vm.uiState.value.selectedTextId
            assertNotNull(addedId)
            assertEquals(1, vm.uiState.value.editState.textOverlays.size)
            assertTrue(vm.uiState.value.editState.hasVisualAdjustments)

            vm.updateSelectedTextContent("Pixel Ready")
            vm.updateSelectedTextFont(PhotoFontFamily.SERIF)
            vm.updateSelectedTextSizeLive(42f)
            vm.updateSelectedTextColor(0xFFEF4444L)
            vm.updateSelectedTextAlignment(PhotoTextAlign.LEFT)
            vm.toggleSelectedTextBold()
            vm.toggleSelectedTextItalic()
            vm.toggleSelectedTextBackground()
            vm.updateSelectedTextBackgroundColor(0xCCFFFFFFL)
            vm.toggleSelectedTextShadow()
            vm.updateSelectedTextRotationLive(22f)
            vm.moveTextOverlayLive(addedId!!, 0.25f, 0.78f)
            vm.commitCurrentDraft()

            val edited = vm.uiState.value.editState.textOverlays.first()
            assertEquals("Pixel Ready", edited.text)
            assertEquals(PhotoFontFamily.SERIF, edited.fontFamily)
            assertEquals(42f, edited.fontSizeSp, 0.01f)
            assertEquals(0xFFEF4444L, edited.colorArgb)
            assertEquals(PhotoTextAlign.LEFT, edited.alignment)
            assertTrue(edited.bold)
            assertTrue(edited.italic)
            assertTrue(edited.hasBackground)
            assertEquals(0xCCFFFFFFL, edited.backgroundColorArgb)
            assertFalse(edited.hasShadow)
            assertEquals(22f, edited.rotationDegrees, 0.01f)
            assertEquals(0.25f, edited.x, 0.01f)
            assertEquals(0.78f, edited.y, 0.01f)

            // Delete and verify undo restores it
            vm.deleteTextOverlay(addedId)
            assertTrue(vm.uiState.value.editState.textOverlays.isEmpty())
            vm.undo()
            assertEquals(1, vm.uiState.value.editState.textOverlays.size)
            assertEquals("Pixel Ready", vm.uiState.value.editState.textOverlays.first().text)
            vm.redo()
            assertTrue(vm.uiState.value.editState.textOverlays.isEmpty())
        } finally {
            db.close()
        }
    }

    @Test
    fun `borders and frames support presets custom sliders remove and undo redo`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val (vm, db) = createTestViewModel(context)
        try {
            PhotoFramePreset.entries.forEach { preset ->
                val state = PhotoOverlayDefaults.framePresetState(preset)
                if (preset == PhotoFramePreset.NONE) {
                    assertFalse(state.isActive)
                } else {
                    assertTrue("Preset $preset should be active", state.isActive)
                }
            }

            vm.applyFramePreset(PhotoFramePreset.POLAROID)
            assertEquals(PhotoFramePreset.POLAROID, vm.uiState.value.editState.border.preset)
            assertTrue(vm.uiState.value.editState.border.isActive)

            vm.updateBorderThicknessLive(0.08f)
            vm.updateBorderCornerRadiusLive(0.10f)
            vm.updateBorderColor(0xFF0F172AL)
            vm.commitCurrentDraft()

            val custom = vm.uiState.value.editState.border
            assertEquals(0.08f, custom.thickness, 0.001f)
            assertEquals(0.10f, custom.cornerRadius, 0.001f)
            assertEquals(0xFF0F172AL, custom.colorArgb)

            vm.resetBorder()
            assertFalse(vm.uiState.value.editState.border.isActive)
            vm.undo()
            assertTrue(vm.uiState.value.editState.border.isActive)
            assertEquals(0.08f, vm.uiState.value.editState.border.thickness, 0.001f)
        } finally {
            db.close()
        }
    }

    @Test
    fun `stickers and all five shapes support add resize move rotate color fill delete and undo`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val (vm, db) = createTestViewModel(context)
        try {
            vm.addStickerOverlay(PhotoStickerPreset.STAR)
            val stickerId = vm.uiState.value.selectedGraphicId!!
            vm.updateSelectedGraphicSizeLive(0.35f)
            vm.updateSelectedGraphicRotationLive(-30f)
            vm.moveGraphicOverlayLive(stickerId, 0.7f, 0.25f)
            vm.commitCurrentDraft()

            val sticker = vm.uiState.value.editState.graphicOverlays.first()
            assertEquals(PhotoGraphicKind.STICKER, sticker.kind)
            assertEquals(PhotoStickerPreset.STAR, sticker.stickerPreset)
            assertEquals(0.35f, sticker.sizeFraction, 0.001f)
            assertEquals(-30f, sticker.rotationDegrees, 0.01f)
            assertEquals(0.7f, sticker.x, 0.001f)
            assertEquals(0.25f, sticker.y, 0.001f)

            PhotoShapeType.entries.forEach { shape ->
                vm.addShapeOverlay(shape)
            }
            assertEquals(6, vm.uiState.value.editState.graphicOverlays.size)

            val lastShapeId = vm.uiState.value.selectedGraphicId!!
            vm.updateSelectedGraphicColor(0xFF22C55EL)
            assertEquals(0xFF22C55EL, vm.uiState.value.editState.graphicOverlays.last().colorArgb)

            // Select Circle (index 1) and toggle fill/outline
            val circle = vm.uiState.value.editState.graphicOverlays.first { it.shapeType == PhotoShapeType.CIRCLE }
            vm.selectGraphicOverlay(circle.id)
            assertTrue(circle.filled)
            vm.toggleSelectedGraphicFilled()
            assertFalse(vm.uiState.value.editState.graphicOverlays.first { it.id == circle.id }.filled)

            // Delete shape and undo
            vm.deleteGraphicOverlay(lastShapeId)
            assertEquals(5, vm.uiState.value.editState.graphicOverlays.size)
            vm.undo()
            assertEquals(6, vm.uiState.value.editState.graphicOverlays.size)
        } finally {
            db.close()
        }
    }

    @Test
    fun `overlays round trip cleanly through JSON and preserve legacy defaults`() {
        val state = PhotoEditState(
            sourceUri = "file:///tmp/photo.jpg",
            border = PhotoOverlayDefaults.framePresetState(PhotoFramePreset.GOLD_ACCENT),
            textOverlays = listOf(
                PhotoTextOverlay(id = "t1", text = "Hello", fontFamily = PhotoFontFamily.MONO, bold = true),
            ),
            graphicOverlays = listOf(
                PhotoGraphicOverlay(id = "g1", kind = PhotoGraphicKind.STICKER, stickerPreset = PhotoStickerPreset.HEART),
                PhotoGraphicOverlay(id = "g2", kind = PhotoGraphicKind.SHAPE, shapeType = PhotoShapeType.ARROW, colorArgb = 0xFF38BDF8L),
            ),
        )
        val decoded = json.decodeFromString<PhotoEditState>(json.encodeToString(state))
        assertEquals(state, decoded)

        val legacy = json.decodeFromString<PhotoEditState>("""{"sourceUri":"file:///old.jpg","brightness":0.1}""")
        assertFalse(legacy.border.isActive)
        assertTrue(legacy.textOverlays.isEmpty())
        assertTrue(legacy.graphicOverlays.isEmpty())
    }

    @Test
    fun `export renders border text sticker and shape pixels while keeping source untouched`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = PhotoProcessingEngine(context)
        ShadowStatFs.registerStats(context.filesDir.absolutePath, 100_000, 50_000, 50_000)

        val srcFile = File(context.cacheDir, "overlay_src_${System.nanoTime()}.png")
        val outFile = File(context.cacheDir, "overlay_out_${System.nanoTime()}.png")
        try {
            val baseColor = Color.rgb(30, 60, 90)
            val srcBitmap = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888).apply {
                eraseColor(baseColor)
            }
            srcFile.outputStream().use { srcBitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val origBytes = srcFile.readBytes()

            val editState = PhotoEditState(
                sourceUri = Uri.fromFile(srcFile).toString(),
                sourceDisplayName = srcFile.name,
                sourceWidth = 200,
                sourceHeight = 200,
                border = PhotoOverlayDefaults.framePresetState(PhotoFramePreset.CLASSIC_WHITE),
                textOverlays = listOf(
                    PhotoTextOverlay(
                        id = "t1",
                        text = "HI",
                        x = 0.5f,
                        y = 0.25f,
                        hasBackground = true,
                        backgroundColorArgb = 0xFFFF0000L,
                    ),
                ),
                graphicOverlays = listOf(
                    PhotoGraphicOverlay(
                        id = "s1",
                        kind = PhotoGraphicKind.STICKER,
                        stickerPreset = PhotoStickerPreset.STAR,
                        x = 0.5f,
                        y = 0.55f,
                        sizeFraction = 0.30f,
                    ),
                    PhotoGraphicOverlay(
                        id = "sh1",
                        kind = PhotoGraphicKind.SHAPE,
                        shapeType = PhotoShapeType.CIRCLE,
                        x = 0.5f,
                        y = 0.80f,
                        sizeFraction = 0.22f,
                        colorArgb = 0xFF00FF00L,
                        filled = true,
                    ),
                ),
            )

            val result = engine.exportToLocalFile(
                state = editState,
                outputFile = outFile,
                format = PhotoExportFormat.PNG,
                quality = 100,
            )
            assertTrue("Expected export success, got $result", result is PhotoExportResult.Success)
            val exported = BitmapFactory.decodeFile(outFile.absolutePath)

            // Border pixel at (2, 2) must be white (CLASSIC_WHITE)
            assertEquals(Color.WHITE, exported.getPixel(2, 2))
            // Text background region at (100, 50) must be altered (red pill behind text)
            assertNotEquals(baseColor, exported.getPixel(100, 50))
            // Star sticker center at (100, 110) must be gold/yellow
            assertNotEquals(baseColor, exported.getPixel(100, 110))
            // Circle shape center at (100, 160) must be green
            assertEquals(Color.GREEN, exported.getPixel(100, 160))
            // Original untouched
            assertTrue(srcFile.readBytes().contentEquals(origBytes))

            // Verify every sticker and shape preset draws cleanly onto a Canvas without throwing
            val testCanvasBitmap = Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(testCanvasBitmap)
            PhotoStickerPreset.entries.forEach { preset ->
                PhotoOverlayRenderer.drawGraphicOverlay(
                    canvas, 120f, 120f,
                    PhotoGraphicOverlay(id = preset.name, kind = PhotoGraphicKind.STICKER, stickerPreset = preset),
                )
            }
            PhotoShapeType.entries.forEach { shape ->
                PhotoOverlayRenderer.drawGraphicOverlay(
                    canvas, 120f, 120f,
                    PhotoGraphicOverlay(id = shape.name, kind = PhotoGraphicKind.SHAPE, shapeType = shape),
                )
            }
        } finally {
            srcFile.delete()
            outFile.delete()
        }
    }

    @Test
    fun `overlay panels display live preview canvas for text frame and stickers tabs`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val (vm, db) = createTestViewModel(context)
        try {
            val sample = Bitmap.createBitmap(600, 400, Bitmap.Config.ARGB_8888).apply {
                eraseColor(Color.rgb(45, 70, 100))
            }
            val sampleImage = sample.asImageBitmap()

            composeRule.setContent {
                val liveState = vm.uiState.collectAsStateWithLifecycle().value
                DausonStudioTheme(darkTheme = true) {
                    PhotoEditorScreen(
                        state = liveState.copy(
                            previewBitmap = sampleImage,
                            previewWidth = 600,
                            previewHeight = 400,
                            outputWidth = 600,
                            outputHeight = 400,
                            editState = liveState.editState.copy(
                                sourceUri = "file:///tmp/sample.jpg",
                                sourceDisplayName = "sample.jpg",
                                sourceWidth = 600,
                                sourceHeight = 400,
                            ),
                        ),
                        viewModel = vm,
                        onNavigateBack = {},
                        onOpenModeSelection = {},
                    )
                }
            }

            composeRule.waitForIdle()
            vm.selectTab(PhotoToolTab.TEXT)
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("photo_text_add_button").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("photo_overlays_canvas").assertIsDisplayed()
            composeRule.onNodeWithTag("photo_text_content_input").assertIsDisplayed()

            vm.selectTab(PhotoToolTab.FRAME)
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("photo_frame_preset_classic_white").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("photo_overlays_canvas").assertIsDisplayed()

            vm.selectTab(PhotoToolTab.STICKERS)
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("photo_add_sticker_star").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("photo_add_shape_arrow").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("photo_overlays_canvas").assertIsDisplayed()
            composeRule.onNodeWithTag("photo_preview_image").assertIsDisplayed()
        } finally {
            db.close()
        }
    }
}
