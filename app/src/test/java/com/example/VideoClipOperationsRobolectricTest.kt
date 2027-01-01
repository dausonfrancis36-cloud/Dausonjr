package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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
import com.example.domain.video.VideoPlaybackMode
import com.example.domain.video.VideoTimelineMath
import com.example.ui.theme.DausonStudioTheme
import com.example.ui.video.VideoTrimScreen
import com.example.ui.video.VideoTrimViewModel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VideoClipOperationsRobolectricTest {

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

    private fun meta(
        uri: String,
        name: String,
        durationMs: Long,
        width: Int = 1920,
        height: Int = 1080,
    ) = VideoMetadata(
        uriString = uri,
        displayName = name,
        mimeType = "video/mp4",
        durationMs = durationMs,
        width = width,
        height = height,
        rotationDegrees = 0,
        fileSizeBytes = 12_000_000L,
        hasVideoTrack = true,
        hasAudioTrack = true,
        videoMimeType = "video/avc",
    )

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
    fun `merge duplicate replace and clone workflows operate independently and keep originals safe`() {
        val vm = buildVm()
        composeRule.setContent {
            DausonStudioTheme {
                val state = vm.uiState.collectAsStateWithLifecycle().value
                VideoTrimScreen(state = state, viewModel = vm, onNavigateBack = {})
            }
        }
        composeRule.waitForIdle()

        // Import Clip 1 (10s) and trim to [2s, 7s] -> 5s
        vm.applyImportedMetadata(meta("content://src/one", "one.mp4", 10_000L), appendToTimeline = false)
        vm.updateTrimRange(2_000L, 7_000L)
        composeRule.waitForIdle()
        val origId = vm.uiState.value.segments[0].id

        // 1. DUPLICATE creates identical independent copy right after Clip 1
        composeRule.onNodeWithTag("video_action_duplicate").performScrollTo().assertIsEnabled().performClick()
        composeRule.waitForIdle()
        assertEquals(2, vm.uiState.value.segments.size)
        val dupId = vm.uiState.value.segments[1].id
        assertNotEquals(origId, dupId)
        assertEquals("content://src/one", vm.uiState.value.segments[1].sourceUri)
        assertEquals(10_000L, vm.uiState.value.totalTimelineDurationMs)

        // Edit duplicate independently -> original unaffected
        vm.updateTrimRange(2_000L, 5_000L) // 3s
        assertEquals(5_000L, vm.uiState.value.segments[0].durationMs)
        assertEquals(3_000L, vm.uiState.value.segments[1].durationMs)
        assertEquals(8_000L, vm.uiState.value.totalTimelineDurationMs)

        // 2. CLONE creates independent instance tagged with shared lineage at end of timeline
        vm.selectSegment(origId)
        composeRule.onNodeWithTag("video_action_clone").performScrollTo().assertIsEnabled().performClick()
        composeRule.waitForIdle()
        assertEquals(3, vm.uiState.value.segments.size)
        val clone = vm.uiState.value.segments[2]
        assertEquals("Clone 1", clone.instanceLabel)
        assertEquals(origId, clone.sourceGroupId)
        assertEquals("content://src/one", clone.sourceUri)
        assertEquals(13_000L, vm.uiState.value.totalTimelineDurationMs)

        // Reposition Clone 1 to slot 0 independently and trim it
        vm.moveSelectedSegmentLeft()
        vm.moveSelectedSegmentLeft()
        composeRule.waitForIdle()
        assertEquals(clone.id, vm.uiState.value.segments[0].id)
        vm.updateTrimRange(1_000L, 3_000L) // 2s
        assertEquals(2_000L, vm.uiState.value.segments[0].durationMs)
        assertEquals(5_000L, vm.uiState.value.segments[1].durationMs) // original untouched
        assertEquals(3_000L, vm.uiState.value.segments[2].durationMs) // duplicate untouched

        // 3. REPLACE middle original clip slot (index 1) preserving slot & trim range
        vm.selectSegment(origId)
        composeRule.onNodeWithTag("video_action_replace").performScrollTo().assertIsEnabled().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("video_replace_pick_gallery_button").assertIsDisplayed()
        vm.applyReplacementMetadata(origId, meta("content://src/replacement", "new_take.mp4", 12_000L))
        composeRule.waitForIdle()

        assertEquals(3, vm.uiState.value.segments.size)
        assertEquals(origId, vm.uiState.value.segments[1].id) // exact slot index preserved!
        assertEquals("content://src/replacement", vm.uiState.value.segments[1].sourceUri)
        assertEquals(2_000L, vm.uiState.value.segments[1].trimStartMs)
        assertEquals(7_000L, vm.uiState.value.segments[1].trimEndMs)
        // Sibling clone & duplicate still point to original source URI safely
        assertEquals("content://src/one", vm.uiState.value.segments[0].sourceUri)
        assertEquals("content://src/one", vm.uiState.value.segments[2].sourceUri)

        // 4. MERGE dialog opens, allows reordering & previewing continuous merged sequence
        composeRule.onNodeWithTag("video_action_merge").performScrollTo().assertIsEnabled().performClick()
        composeRule.waitForIdle()
        // Reorder clip 1 up to front while list is at top of dialog
        composeRule.onNodeWithTag("video_merge_move_up_1").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("video_merge_preview_button").performScrollTo().assertIsDisplayed().assertIsEnabled()
        composeRule.onNodeWithTag("video_merge_export_gallery_button").performScrollTo().assertIsDisplayed().assertIsEnabled()
        composeRule.onNodeWithTag("video_merge_save_as_button").performScrollTo().assertIsDisplayed().assertIsEnabled()

        composeRule.onNodeWithTag("video_merge_preview_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals(origId, vm.uiState.value.segments[0].id)
        assertEquals(VideoPlaybackMode.TIMELINE, vm.uiState.value.playbackMode)
        assertTrue(vm.uiState.value.isPlaying)
        assertEquals(10_000L, VideoTimelineMath.totalDurationMs(vm.uiState.value.segments))
    }

    @Test
    fun `merge duplicate replace and clone all work in Standard Professional and Advanced modes`() {
        val vm = buildVm()
        composeRule.setContent {
            DausonStudioTheme {
                val state = vm.uiState.collectAsStateWithLifecycle().value
                VideoTrimScreen(state = state, viewModel = vm, onNavigateBack = {})
            }
        }

        for (mode in listOf(EditingMode.STANDARD, EditingMode.PROFESSIONAL, EditingMode.ADVANCED)) {
            runBlocking { prefsRepo.setEditingMode(mode) }
            awaitCondition { vm.uiState.value.currentMode == mode }
            composeRule.waitForIdle()
            assertEquals(mode, vm.uiState.value.currentMode)

            vm.applyImportedMetadata(meta("content://mode/${mode.name}/a", "a.mp4", 8_000L), appendToTimeline = false)
            composeRule.waitForIdle()

            // Duplicate
            composeRule.onNodeWithTag("video_action_duplicate").performScrollTo().assertIsEnabled()
            vm.duplicateSelectedSegment()
            assertEquals("Duplicate must work in $mode", 2, vm.uiState.value.segments.size)

            // Clone
            composeRule.onNodeWithTag("video_action_clone").performScrollTo().assertIsEnabled()
            vm.cloneSelectedSegment()
            assertEquals("Clone must work in $mode", 3, vm.uiState.value.segments.size)

            // Replace
            val middleId = vm.uiState.value.segments[1].id
            composeRule.onNodeWithTag("video_action_replace").performScrollTo().assertIsEnabled()
            vm.applyReplacementMetadata(middleId, meta("content://mode/${mode.name}/b", "b.mp4", 10_000L))
            assertEquals("Replace must update exact slot in $mode", "content://mode/${mode.name}/b", vm.uiState.value.segments[1].sourceUri)

            // Merge dialog preview
            composeRule.onNodeWithTag("video_action_merge").performScrollTo().assertIsEnabled()
            vm.openMergeDialog()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("video_merge_preview_button").performScrollTo().assertIsDisplayed().assertIsEnabled()
            vm.previewMergedSequence(vm.uiState.value.segments.map { it.id })
            assertTrue("Merge preview must start in $mode", vm.uiState.value.isPlaying)
        }
    }
}
