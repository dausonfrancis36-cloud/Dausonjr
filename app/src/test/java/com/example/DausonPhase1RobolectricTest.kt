package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.capabilities.AndroidDeviceCapabilityDetector
import com.example.data.local.db.DausonDatabase
import com.example.data.local.db.MediaAssetEntity
import com.example.data.local.storage.LocalStorageManager
import com.example.data.repository.ProjectRepository
import com.example.domain.model.AssetAvailability
import com.example.domain.model.EditingMode
import com.example.domain.model.MediaType
import com.example.domain.model.ProjectManifest
import com.example.domain.model.StudioType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DausonPhase1RobolectricTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `app name and branding are configured for Dauson Studio`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("Dauson Studio", context.getString(R.string.app_name))
    }

    @Test
    fun `room project repository creates versioned manifest, links media, and survives rename`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, DausonDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val storageManager = LocalStorageManager(context)
        val projectRepo = ProjectRepository(db.projectDao(), storageManager)

        val created = projectRepo.createProject(
            name = "Pixel Reel",
            studioType = StudioType.VIDEO,
            currentMode = EditingMode.STANDARD,
            targetWidth = 1920,
            targetHeight = 1080,
            targetFps = 30,
        )
        assertEquals(ProjectManifest.CURRENT_SCHEMA_VERSION, created.manifest.schemaVersion)
        assertTrue(storageManager.getProjectManifestFile(created.id).exists())

        val sampleAsset = MediaAssetEntity(
            id = "asset-1",
            displayName = "clip_01.mp4",
            sourceUri = "content://media/external/video/1",
            localManagedPath = null,
            mediaType = MediaType.VIDEO.name,
            mimeType = "video/mp4",
            fileSizeBytes = 1024L * 1024L,
            width = 1920,
            height = 1080,
            durationMs = 12_000L,
            sampleRateHz = 0,
            availability = AssetAvailability.READY.name,
            importedAtMillis = 100L,
        )
        db.mediaAssetDao().upsertAsset(sampleAsset)
        projectRepo.linkAssetToProject(
            created.id,
            com.example.domain.model.MediaAsset(
                id = sampleAsset.id,
                displayName = sampleAsset.displayName,
                sourceUri = sampleAsset.sourceUri,
                localManagedPath = null,
                mediaType = MediaType.VIDEO,
                mimeType = sampleAsset.mimeType,
                fileSizeBytes = sampleAsset.fileSizeBytes,
                width = sampleAsset.width,
                height = sampleAsset.height,
                durationMs = sampleAsset.durationMs,
                sampleRateHz = 0,
                availability = AssetAvailability.READY,
                importedAtMillis = sampleAsset.importedAtMillis,
            ),
        )

        projectRepo.renameProject(created.id, "Pixel Reel Cut 1")
        val reloaded = projectRepo.observeProject(created.id).first()
        assertEquals("Pixel Reel Cut 1", reloaded?.name)
        assertEquals(listOf("asset-1"), reloaded?.manifest?.linkedAssetIds)

        projectRepo.deleteProject(created.id)
        db.close()
    }

    @Test
    fun `device capability detector inspects environment safely`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val detector = AndroidDeviceCapabilityDetector(context)
        val caps = detector.inspectCapabilities()
        assertTrue(caps.cpuCores >= 1)
        assertTrue(caps.codecSupportList.isNotEmpty())
    }

    @Test
    fun `home screen navigation and mode selector render properly`() {
        composeRule.waitForIdle()
        composeRule.onNodeWithText("DAUSON STUDIO").assertIsDisplayed()
        composeRule.onNodeWithTag("home_mode_selector").assertIsDisplayed()
        composeRule.onNodeWithTag("new_project_button").assertIsDisplayed()

        composeRule.onNodeWithTag("home_mode_selector").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("mode_option_professional").assertIsDisplayed()
    }
}
