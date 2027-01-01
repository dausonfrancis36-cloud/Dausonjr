package com.example

import android.content.Context
import android.graphics.Color
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.db.DausonDatabase
import com.example.data.local.preferences.StudioPreferencesRepository
import com.example.data.local.storage.LocalStorageManager
import com.example.data.repository.MediaLibraryRepository
import com.example.data.repository.ProjectRepository
import com.example.data.video.GainFadeAudioProcessor
import com.example.data.video.VideoMergeEngine
import com.example.data.video.VideoMetadata
import com.example.data.video.VideoOverlayBitmapRenderer
import com.example.data.video.VideoRenderExportEngine
import com.example.data.video.VideoRenderExportResult
import com.example.data.video.VideoTrimEngine
import com.example.domain.model.EditingMode
import com.example.domain.video.VideoClipEdits
import com.example.domain.video.VideoExportFrameRate
import com.example.domain.video.VideoExportResolution
import com.example.domain.video.VideoTextOverlay
import com.example.domain.video.VideoTimelineSegment
import com.example.domain.video.VideoWatermarkConfig
import com.example.domain.video.VideoWatermarkCorner
import com.example.ui.video.VideoTrimViewModel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VideoExportPipelineRobolectricTest {

    private lateinit var context: Context
    private lateinit var db: DausonDatabase
    private lateinit var projectRepo: ProjectRepository
    private lateinit var mediaRepo: MediaLibraryRepository
    private lateinit var prefsRepo: StudioPreferencesRepository
    private lateinit var trimEngine: VideoTrimEngine
    private lateinit var mergeEngine: VideoMergeEngine
    private lateinit var renderEngine: VideoRenderExportEngine
    private lateinit var viewModelStore: ViewModelStore

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        viewModelStore = ViewModelStore()
        db = Room.inMemoryDatabaseBuilder(context, DausonDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val storage = LocalStorageManager(context)
        projectRepo = ProjectRepository(db.projectDao(), storage)
        mediaRepo = MediaLibraryRepository(context, db.mediaAssetDao(), storage)
        prefsRepo = StudioPreferencesRepository(context)
        trimEngine = VideoTrimEngine(context)
        mergeEngine = VideoMergeEngine(context)
        renderEngine = VideoRenderExportEngine(context, trimEngine, mergeEngine)
    }

    @After
    fun tearDown() {
        viewModelStore.clear()
        ShadowLooper.idleMainLooper()
        db.close()
    }

    private fun buildVm(): VideoTrimViewModel {
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return VideoTrimViewModel(
                    context = context,
                    projectRepository = projectRepo,
                    mediaLibraryRepository = mediaRepo,
                    preferencesRepository = prefsRepo,
                    videoTrimEngine = trimEngine,
                    initialProjectId = null,
                    videoMergeEngine = mergeEngine,
                    videoRenderExportEngine = renderEngine,
                ) as T
            }
        }
        return ViewModelProvider(viewModelStore, factory)["vm_${System.nanoTime()}", VideoTrimViewModel::class.java]
    }

    private fun segment(
        id: String = "seg-1",
        uri: String = "content://media/$id",
        durationMs: Long = 6_000L,
        mime: String = "video/avc",
    ) = VideoTimelineSegment(
        id = id,
        sourceUri = uri,
        displayName = "$id.mp4",
        mimeType = "video/mp4",
        sourceDurationMs = durationMs,
        trimStartMs = 0L,
        trimEndMs = durationMs,
        width = 1280,
        height = 720,
        rotationDegrees = 0,
        fileSizeBytes = 2_000_000L,
        hasAudioTrack = true,
        videoMimeType = mime,
    )

    @Test
    fun `GainFadeAudioProcessor scales 16-bit PCM samples for volume fade-in and fade-out`() {
        val sampleRate = 1000 // 1 frame == 1 ms for exact deterministic math
        val totalFrames = 1000 // 1000 ms clip
        val edits = VideoClipEdits(volume = 0.5f, fadeInMs = 200L, fadeOutMs = 200L)
        val processor = GainFadeAudioProcessor(
            edits = edits,
            sourceClipDurationMs = 1000L,
            outputClipDurationMs = 1000L,
        )
        val format = AudioProcessor.AudioFormat(sampleRate, 1, C.ENCODING_PCM_16BIT)
        val configured = processor.configure(format)
        assertEquals(format, configured)
        processor.flush(AudioProcessor.StreamMetadata.DEFAULT)

        val input = ByteBuffer.allocateDirect(totalFrames * 2).order(ByteOrder.nativeOrder())
        repeat(totalFrames) { input.putShort(10_000) }
        input.flip()

        processor.queueInput(input)
        val output = processor.output.order(ByteOrder.nativeOrder())
        val samples = ShortArray(totalFrames)
        for (i in 0 until totalFrames) samples[i] = output.getShort()

        // Start of fade-in should be near 0
        assertTrue("Frame 0 expected near 0, got ${samples[0]}", abs(samples[0].toInt()) <= 200)
        // Mid fade-in (frame 100) should be near 10000 * 0.5 * 0.5 = 2500
        assertTrue("Frame 100 expected ~2500, got ${samples[100]}", samples[100] in 2300..2700)
        // Middle plateau (frame 500) should be near 10000 * 0.5 = 5000
        assertTrue("Frame 500 expected ~5000, got ${samples[500]}", samples[500] in 4900..5100)
        // Mid fade-out (frame 900) should be near 2500
        assertTrue("Frame 900 expected ~2500, got ${samples[900]}", samples[900] in 2300..2700)
        // Last frame (999) should be near 0
        assertTrue("Frame 999 expected near 0, got ${samples[999]}", abs(samples[999].toInt()) <= 200)
    }

    @Test
    fun `GainFadeAudioProcessor scales 32-bit float PCM samples accurately`() {
        val processor = GainFadeAudioProcessor(
            edits = VideoClipEdits(volume = 0.25f),
            sourceClipDurationMs = 1000L,
            outputClipDurationMs = 1000L,
        )
        val format = AudioProcessor.AudioFormat(1000, 2, C.ENCODING_PCM_FLOAT)
        assertEquals(format, processor.configure(format))
        processor.flush(AudioProcessor.StreamMetadata.DEFAULT)

        val input = ByteBuffer.allocateDirect(4 * 2 * 4).order(ByteOrder.nativeOrder())
        repeat(8) { input.putFloat(0.8f) }
        input.flip()

        processor.queueInput(input)
        val out = processor.output.order(ByteOrder.nativeOrder())
        repeat(8) {
            assertEquals(0.2f, out.getFloat(), 0.001f)
        }
    }

    @Test
    fun `VideoOverlayBitmapRenderer draws visible pixels in expected regions for text and watermark`() {
        val edits = VideoClipEdits(
            textOverlays = listOf(
                VideoTextOverlay(
                    text = "DAUSON",
                    colorArgb = 0xFFFFFFFFL,
                    sizeSp = 22f,
                    offsetXFraction = 0.5f,
                    offsetYFraction = 0.5f,
                    hasBackground = true,
                    opacity = 1f,
                )
            ),
            watermark = VideoWatermarkConfig(
                enabled = true,
                text = "WM",
                corner = VideoWatermarkCorner.BOTTOM_END,
                opacity = 0.9f,
                sizeSp = 14f,
            ),
        )
        val bmp = VideoOverlayBitmapRenderer.renderOverlayBitmap(edits, widthPx = 400, heightPx = 300)
        try {
            assertEquals(400, bmp.width)
            assertEquals(300, bmp.height)

            fun countOpaquePixels(xStart: Int, xEnd: Int, yStart: Int, yEnd: Int): Int {
                var count = 0
                for (y in yStart until yEnd) {
                    for (x in xStart until xEnd) {
                        if (Color.alpha(bmp.getPixel(x, y)) > 10) count++
                    }
                }
                return count
            }

            // Center region must contain the rendered text overlay
            assertTrue("Center text overlay pixels missing", countOpaquePixels(120, 280, 110, 190) > 20)
            // Bottom-end corner must contain the watermark
            assertTrue("BOTTOM_END watermark pixels missing", countOpaquePixels(280, 400, 220, 300) > 10)
            // Top-start corner should remain completely transparent
            assertEquals("TOP_START should stay transparent", 0, countOpaquePixels(0, 80, 0, 60))
        } finally {
            bmp.recycle()
        }
    }

    @Test
    fun `VideoRenderExportEngine refuses to overwrite source URI and refuses unsupported codecs`() = runBlocking {
        val source = segment(uri = "content://media/original.mp4")
        val overwrite = renderEngine.exportToDocumentUri(
            segments = listOf(source),
            targetUri = Uri.parse(source.sourceUri),
            displayName = "original.mp4",
        )
        assertTrue(overwrite is VideoRenderExportResult.Failure)
        assertTrue((overwrite as VideoRenderExportResult.Failure).reason.contains("overwrite", ignoreCase = true))

        val unsupported = segment(uri = "content://media/bad.mkv", mime = "video/x-unknown")
        val badResult = renderEngine.exportToDocumentUri(
            segments = listOf(unsupported),
            targetUri = Uri.parse("content://media/out.mp4"),
            displayName = "out.mp4",
        )
        assertTrue(badResult is VideoRenderExportResult.UnsupportedOperation)

        val zeroDur = segment(uri = "content://media/zero.mp4", durationMs = 0L)
        val zeroResult = renderEngine.exportToDocumentUri(
            segments = listOf(zeroDur),
            targetUri = Uri.parse("content://media/out2.mp4"),
            displayName = "out2.mp4",
        )
        assertTrue(zeroResult is VideoRenderExportResult.UnsupportedOperation)
    }

    @Test
    fun `ViewModel export option mutators update selectedExportPlan across Standard Professional and Advanced`() {
        val vm = buildVm()
        vm.applyImportedMetadata(
            VideoMetadata(
                uriString = "content://export/1",
                displayName = "clip.mp4",
                mimeType = "video/mp4",
                durationMs = 8_000L,
                width = 1920,
                height = 1080,
                rotationDegrees = 0,
                fileSizeBytes = 4_000_000L,
                hasVideoTrack = true,
                hasAudioTrack = true,
                videoMimeType = "video/avc",
            ),
            appendToTimeline = false,
        )
        ShadowLooper.idleMainLooper()

        for (mode in listOf(EditingMode.STANDARD, EditingMode.PROFESSIONAL, EditingMode.ADVANCED)) {
            runBlocking { prefsRepo.setEditingMode(mode) }
            ShadowLooper.idleMainLooper()

            vm.setExportResolution(VideoExportResolution.RES_720P)
            vm.setExportFrameRate(VideoExportFrameRate.FPS_30)
            vm.setUseFastLosslessWhenUnedited(false)
            ShadowLooper.idleMainLooper()

            val state = vm.uiState.value
            assertTrue(state.selectedExportPlan.requiresReencoding)
            assertEquals("1280×720", state.selectedExportPlan.targetDimensions.label)
            assertEquals(VideoExportFrameRate.FPS_30, state.exportOptions.frameRate)
            assertFalse(state.exportOptions.useFastLosslessWhenUnedited)
            assertTrue(state.selectedExportPlan.isExportable)
        }
    }
}
