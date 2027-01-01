package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.db.DausonDatabase
import com.example.data.local.preferences.StudioPreferencesRepository
import com.example.data.local.storage.LocalStorageManager
import com.example.data.repository.MediaLibraryRepository
import com.example.data.repository.ProjectRepository
import com.example.data.video.VideoMergeEngine
import com.example.data.video.VideoMetadata
import com.example.data.video.VideoTrimEngine
import com.example.domain.model.EditingMode
import com.example.domain.video.VideoAspectRatioPreset
import com.example.domain.video.VideoFilterPreset
import com.example.domain.video.VideoToolCategory
import com.example.ui.theme.DausonStudioTheme
import com.example.ui.video.VideoTrimScreen
import com.example.ui.video.VideoTrimViewModel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h640dp-mdpi")
class VideoLiveWorkspaceRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: DausonDatabase
    private lateinit var projectRepo: ProjectRepository
    private lateinit var mediaRepo: MediaLibraryRepository
    private lateinit var prefsRepo: StudioPreferencesRepository
    private lateinit var trimEngine: VideoTrimEngine
    private lateinit var mergeEngine: VideoMergeEngine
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
                ) as T
            }
        }
        return ViewModelProvider(viewModelStore, factory)["vm_${System.nanoTime()}", VideoTrimViewModel::class.java]
    }

    private fun meta(uri: String, name: String, durationMs: Long = 10_000L) = VideoMetadata(
        uriString = uri,
        displayName = name,
        mimeType = "video/mp4",
        durationMs = durationMs,
        width = 1920,
        height = 1080,
        rotationDegrees = 0,
        fileSizeBytes = 10_000_000L,
        hasVideoTrack = true,
        hasAudioTrack = true,
        videoMimeType = "video/avc",
    )

    private fun awaitCondition(timeoutMs: Long = 3_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper()
            if (predicate()) return
            Thread.sleep(15L)
        }
        ShadowLooper.idleMainLooper()
        assertTrue("Condition was not met within ${timeoutMs}ms", predicate())
    }

    @Test
    fun `live preview stays pinned at top across all tool categories on compact screen with live edits and undo redo`() {
        val vm = buildVm()
        composeRule.setContent {
            DausonStudioTheme {
                val state = vm.uiState.collectAsStateWithLifecycle().value
                VideoTrimScreen(state = state, viewModel = vm, onNavigateBack = {})
            }
        }
        vm.applyImportedMetadata(meta("content://live/1", "demo.mp4", 12_000L), appendToTimeline = false)
        composeRule.waitForIdle()

        // Preview and bottom tools panel are both displayed on compact 360x640 screen
        composeRule.onNodeWithTag("video_live_preview_card").assertIsDisplayed()
        composeRule.onNodeWithTag("video_live_preview_frame").assertIsDisplayed()
        composeRule.onNodeWithTag("video_bottom_tools_panel").assertIsDisplayed()

        // Verify TRANSFORM category updates live framing & rotation
        composeRule.onNodeWithTag("video_tool_tab_transform").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("video_live_preview_card").assertIsDisplayed()
        composeRule.onNodeWithTag("video_aspect_ratio_1_1").performScrollTo().performClick()
        composeRule.onNodeWithTag("video_transform_rotate_90").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(VideoAspectRatioPreset.RATIO_1_1, vm.uiState.value.selectedSegment?.edits?.aspectRatio)
        assertEquals(90, vm.uiState.value.selectedSegment?.edits?.rotationDegrees)

        // Undo & Redo work cleanly on live edits
        composeRule.onNodeWithTag("video_undo_button").assertIsEnabled().performClick()
        composeRule.waitForIdle()
        assertEquals(0, vm.uiState.value.selectedSegment?.edits?.rotationDegrees)
        composeRule.onNodeWithTag("video_redo_button").assertIsEnabled().performClick()
        composeRule.waitForIdle()
        assertEquals(90, vm.uiState.value.selectedSegment?.edits?.rotationDegrees)

        // Verify COLOR category updates filter preset and preview stays pinned
        composeRule.onNodeWithTag("video_tool_tab_color").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("video_live_preview_card").assertIsDisplayed()
        composeRule.onNodeWithTag("video_filter_noir").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(VideoFilterPreset.NOIR, vm.uiState.value.selectedSegment?.edits?.filterPreset)
        composeRule.onNodeWithTag("video_live_edit_badges").assertIsDisplayed()

        // Verify SPEED category updates playback speed
        composeRule.onNodeWithTag("video_tool_tab_speed").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("video_speed_preset_150").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(1.5f, vm.uiState.value.selectedSegment?.edits?.speed ?: 0f, 0.01f)

        // Verify AUDIO category mute toggle
        composeRule.onNodeWithTag("video_tool_tab_audio").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("video_audio_mute_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertTrue(vm.uiState.value.selectedSegment?.edits?.isMuted == true)

        // Verify TEXT & WATERMARK overlays appear live over the preview frame
        composeRule.onNodeWithTag("video_tool_tab_text").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("video_text_input").performScrollTo().performTextInput("Dauson Live")
        composeRule.onNodeWithTag("video_text_add_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("video_watermark_toggle").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(1, vm.uiState.value.selectedSegment?.edits?.textOverlays?.size)
        assertTrue(vm.uiState.value.selectedSegment?.edits?.watermark?.enabled == true)
        composeRule.onNodeWithTag("video_preview_text_overlay_0").assertIsDisplayed()
        composeRule.onNodeWithTag("video_preview_watermark").assertIsDisplayed()

        // Verify EXPORT tab displays live Media3 export plan while preview stays visible at top
        composeRule.onNodeWithTag("video_tool_tab_export").performScrollTo().performClick()
        composeRule.mainClock.advanceTimeBy(400L)
        composeRule.waitForIdle()
        assertEquals(VideoToolCategory.EXPORT, vm.uiState.value.activeToolCategory)
        composeRule.onNodeWithTag("video_live_preview_card").assertIsDisplayed()
        composeRule.onNodeWithTag("video_export_plan_card").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `live preview and bottom tool categories stay available across Standard Professional and Advanced modes`() {
        val vm = buildVm()
        composeRule.setContent {
            DausonStudioTheme {
                val state = vm.uiState.collectAsStateWithLifecycle().value
                VideoTrimScreen(state = state, viewModel = vm, onNavigateBack = {})
            }
        }
        vm.applyImportedMetadata(meta("content://modes/1", "mode_clip.mp4"), appendToTimeline = false)

        for (mode in listOf(EditingMode.STANDARD, EditingMode.PROFESSIONAL, EditingMode.ADVANCED)) {
            runBlocking { prefsRepo.setEditingMode(mode) }
            awaitCondition { vm.uiState.value.currentMode == mode }
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("video_live_preview_card").assertIsDisplayed()
            for (cat in VideoToolCategory.entries) {
                composeRule.onNodeWithTag("video_tool_tab_${cat.name.lowercase()}").performScrollTo().assertIsEnabled()
            }
            assertFalse(vm.uiState.value.isExporting)
        }
    }
}
