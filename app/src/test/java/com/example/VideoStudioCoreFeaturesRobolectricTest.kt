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
import com.example.data.video.VideoMetadata
import com.example.data.video.VideoTrimEngine
import com.example.domain.model.EditingMode
import com.example.domain.model.StudioType
import com.example.domain.video.VideoPlaybackMode
import com.example.domain.video.VideoTimelineMath
import com.example.ui.theme.DausonStudioTheme
import com.example.ui.video.VideoTrimScreen
import com.example.ui.video.VideoTrimViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
class VideoStudioCoreFeaturesRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: DausonDatabase
    private lateinit var projectRepo: ProjectRepository
    private lateinit var mediaRepo: MediaLibraryRepository
    private lateinit var prefsRepo: StudioPreferencesRepository
    private lateinit var trimEngine: VideoTrimEngine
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
    ) = VideoMetadata(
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

    private fun buildVm(projectId: String? = null): VideoTrimViewModel {
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return VideoTrimViewModel(
                    context = context,
                    projectRepository = projectRepo,
                    mediaLibraryRepository = mediaRepo,
                    preferencesRepository = prefsRepo,
                    videoTrimEngine = trimEngine,
                    initialProjectId = projectId,
                ) as T
            }
        }
        return ViewModelProvider(viewModelStore, factory)["vm_${System.nanoTime()}", VideoTrimViewModel::class.java]
    }

    @Test
    fun `import trim split and delete workflow executes cleanly end to end`() {
        runBlocking {
        val project = projectRepo.createProject(
            name = "Core Video Test",
            studioType = StudioType.VIDEO,
            currentMode = EditingMode.STANDARD,
        )
        val vm = buildVm(projectId = project.id)
        composeRule.setContent {
            DausonStudioTheme {
                val state = vm.uiState.collectAsStateWithLifecycle().value
                VideoTrimScreen(state = state, viewModel = vm, onNavigateBack = {})
            }
        }
        composeRule.waitForIdle()

        // 1. Empty state offers Import Video and Browse Files
        composeRule.onNodeWithTag("video_trim_empty_state").assertIsDisplayed()
        composeRule.onNodeWithTag("video_trim_pick_gallery_button").assertIsDisplayed()
        composeRule.onNodeWithTag("video_trim_pick_files_button").assertIsDisplayed()

        // Import first video (12s)
        vm.applyImportedMetadata(meta("content://media/video/1", "clip_one.mp4", 12_000L), appendToTimeline = false)
        composeRule.waitForIdle()
        assertEquals(1, vm.uiState.value.segments.size)
        assertEquals(12_000L, vm.uiState.value.totalTimelineDurationMs)

        // Import second video (6s) — appends to timeline
        vm.applyImportedMetadata(meta("content://media/video/2", "clip_two.mp4", 6_000L), appendToTimeline = true)
        composeRule.waitForIdle()
        assertEquals(2, vm.uiState.value.segments.size)
        assertEquals(18_000L, vm.uiState.value.totalTimelineDurationMs)

        // Verify all 4 action buttons are visible and enabled
        composeRule.onNodeWithTag("video_action_import").performScrollTo().assertIsDisplayed().assertIsEnabled()
        composeRule.onNodeWithTag("video_action_trim").performScrollTo().assertIsDisplayed().assertIsEnabled()
        composeRule.onNodeWithTag("video_action_split").performScrollTo().assertIsDisplayed().assertIsEnabled()
        composeRule.onNodeWithTag("video_action_delete").performScrollTo().assertIsDisplayed().assertIsEnabled()

        // 2. Select first clip and trim it to [2s, 10s] -> 8s clip, total 14s
        val firstId = vm.uiState.value.segments[0].id
        vm.selectSegment(firstId)
        vm.updateTrimRange(2_000L, 10_000L)
        composeRule.waitForIdle()
        val trimmedFirst = vm.uiState.value.segments[0]
        assertEquals(2_000L, trimmedFirst.trimStartMs)
        assertEquals(10_000L, trimmedFirst.trimEndMs)
        assertEquals(12_000L, trimmedFirst.sourceDurationMs) // original source preserved
        assertEquals(14_000L, vm.uiState.value.totalTimelineDurationMs)

        // Preview trimmed clip enters SELECTED_CLIP playback mode
        vm.previewSelectedSegment()
        composeRule.waitForIdle()
        assertEquals(VideoPlaybackMode.SELECTED_CLIP, vm.uiState.value.playbackMode)
        assertTrue(vm.uiState.value.isPlaying)
        vm.setPlaying(false)

        // 3. Split first clip at timeline playhead 3.0s (source 5.0s)
        vm.seekTimeline(3_000L)
        composeRule.onNodeWithTag("video_action_split").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals(3, vm.uiState.value.segments.size)
        val splitLeft = vm.uiState.value.segments[0]
        val splitRight = vm.uiState.value.segments[1]
        val untouchedSecond = vm.uiState.value.segments[2]
        assertNotEquals(splitLeft.id, splitRight.id)
        assertEquals(splitLeft.sourceUri, splitRight.sourceUri)
        assertEquals(3_000L, splitLeft.durationMs)
        assertEquals(5_000L, splitRight.durationMs)
        assertEquals(6_000L, untouchedSecond.durationMs)
        assertEquals(14_000L, vm.uiState.value.totalTimelineDurationMs)

        // Independently trim splitRight without affecting splitLeft
        vm.selectSegment(splitRight.id)
        vm.updateTrimRange(splitRight.trimStartMs + 1_000L, splitRight.trimEndMs)
        composeRule.waitForIdle()
        assertEquals(3_000L, vm.uiState.value.segments[0].durationMs)
        assertEquals(4_000L, vm.uiState.value.segments[1].durationMs)
        assertEquals(13_000L, vm.uiState.value.totalTimelineDurationMs)

        // 4. Delete ONLY splitRight with confirmation dialog
        composeRule.onNodeWithTag("video_action_delete").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("video_delete_cancel_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(3, vm.uiState.value.segments.size) // cancelled — nothing deleted

        composeRule.onNodeWithTag("video_action_delete").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("video_delete_confirm_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        assertEquals(2, vm.uiState.value.segments.size)
        assertEquals(listOf(splitLeft.id, untouchedSecond.id), vm.uiState.value.segments.map { it.id })
        assertEquals(9_000L, vm.uiState.value.totalTimelineDurationMs)

        // Delete remaining clips returns safely to empty state
        vm.requestDeleteSegment(splitLeft.id)
        vm.confirmDeleteSegment()
        vm.requestDeleteSegment(untouchedSecond.id)
        vm.confirmDeleteSegment()
        composeRule.waitForIdle()
        assertTrue(vm.uiState.value.segments.isEmpty())
        assertNull(vm.uiState.value.selectedSegmentId)
        assertFalse(vm.uiState.value.isPlaying)
        composeRule.onNodeWithTag("video_trim_empty_state").assertIsDisplayed()
        }
    }

    @Test
    fun `all four core video features work identically in Standard Professional and Advanced modes`() {
        runBlocking {
        val vm = buildVm(projectId = null)
        composeRule.setContent {
            DausonStudioTheme {
                val state = vm.uiState.collectAsStateWithLifecycle().value
                VideoTrimScreen(state = state, viewModel = vm, onNavigateBack = {})
            }
        }

        for (mode in listOf(EditingMode.STANDARD, EditingMode.PROFESSIONAL, EditingMode.ADVANCED)) {
            prefsRepo.setEditingMode(mode)
            composeRule.waitForIdle()
            assertEquals(mode, vm.uiState.value.currentMode)

            // Import
            vm.applyImportedMetadata(meta("content://mode/${mode.name}", "${mode.name.lowercase()}.mp4", 10_000L), appendToTimeline = false)
            composeRule.waitForIdle()
            assertEquals("Import must work in $mode", 1, vm.uiState.value.segments.size)

            composeRule.onNodeWithTag("video_action_import").performScrollTo().assertIsEnabled()
            composeRule.onNodeWithTag("video_action_trim").performScrollTo().assertIsEnabled()
            composeRule.onNodeWithTag("video_action_split").performScrollTo().assertIsEnabled()
            composeRule.onNodeWithTag("video_action_delete").performScrollTo().assertIsEnabled()

            // Trim
            vm.updateTrimRange(1_000L, 9_000L)
            assertEquals("Trim must work in $mode", 8_000L, vm.uiState.value.selectedDurationMs)

            // Split
            vm.seekTimeline(4_000L)
            vm.splitAtPlayhead()
            assertEquals("Split must work in $mode", 2, vm.uiState.value.segments.size)
            assertEquals(8_000L, VideoTimelineMath.totalDurationMs(vm.uiState.value.segments))

            // Delete
            val firstId = vm.uiState.value.segments[0].id
            val secondId = vm.uiState.value.segments[1].id
            vm.requestDeleteSegment(firstId)
            vm.confirmDeleteSegment()
            assertEquals("Delete must remove only target segment in $mode", listOf(secondId), vm.uiState.value.segments.map { it.id })
        }
        }
    }

    @Test
    fun `timeline edits persist to ProjectManifest and restore on reopen`() {
        val project = runBlocking {
            projectRepo.createProject(
                name = "Persist Timeline",
                studioType = StudioType.VIDEO,
                currentMode = EditingMode.PROFESSIONAL,
            )
        }
        val vm = buildVm(projectId = project.id)
        composeRule.setContent {
            DausonStudioTheme {
                val state = vm.uiState.collectAsStateWithLifecycle().value
                VideoTrimScreen(state = state, viewModel = vm, onNavigateBack = {})
            }
        }
        awaitCondition { vm.uiState.value.activeProject != null }
        assertNotNull(vm.uiState.value.activeProject)

        vm.applyImportedMetadata(meta("content://persist/1", "scene_a.mp4", 10_000L), appendToTimeline = false)
        vm.updateTrimRange(1_000L, 9_000L)
        vm.seekTimeline(3_000L)
        vm.splitAtPlayhead()
        composeRule.waitForIdle()

        awaitCondition {
            runBlocking { projectRepo.observeProject(project.id).first()?.manifest?.videoTimelineState?.segments?.size == 2 }
        }

        val savedManifest = runBlocking { projectRepo.observeProject(project.id).first()?.manifest }
        val savedTimeline = savedManifest?.videoTimelineState
        assertNotNull(savedTimeline)
        assertEquals(2, savedTimeline!!.segments.size)
        assertEquals(8_000L, VideoTimelineMath.totalDurationMs(savedTimeline.segments))

        // Confirm reopening a fresh ViewModel restores the persisted split timeline
        val reopenedVm = buildVm(projectId = project.id)
        awaitCondition { reopenedVm.uiState.value.segments.size == 2 }
        assertEquals(8_000L, reopenedVm.uiState.value.totalTimelineDurationMs)
    }

    private fun awaitCondition(timeoutMs: Long = 3_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            if (predicate()) return
            Thread.sleep(15L)
        }
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        assertTrue("Condition was not met within ${timeoutMs}ms", predicate())
    }
}
