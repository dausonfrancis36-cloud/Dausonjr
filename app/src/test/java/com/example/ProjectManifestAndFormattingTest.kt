package com.example

import com.example.domain.model.EditingMode
import com.example.domain.model.MediaType
import com.example.domain.model.ProjectManifest
import com.example.domain.model.StudioType
import com.example.ui.components.formatDuration
import com.example.ui.components.formatFileSize
import com.example.ui.components.formatSampleRate
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class ProjectManifestAndFormattingTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Test
    fun `versioned project manifest round-trips and tolerates future fields`() {
        val original = ProjectManifest(
            schemaVersion = ProjectManifest.CURRENT_SCHEMA_VERSION,
            projectId = "proj-123",
            studioType = StudioType.VIDEO,
            createdInMode = EditingMode.PROFESSIONAL,
            targetWidth = 1920,
            targetHeight = 1080,
            targetFps = 60,
            linkedAssetIds = listOf("a1", "a2"),
            useProxyMedia = true,
            notes = "Pixel 6a test project",
        )

        val encoded = json.encodeToString(original)
        val decoded = json.decodeFromString<ProjectManifest>(encoded)
        assertEquals(original, decoded)

        // Simulate a future schema v2 JSON containing an unknown field
        val futureJson = encoded.dropLast(1) + ""","futureColorSpace":"REC_2020"}"""
        val decodedFuture = json.decodeFromString<ProjectManifest>(futureJson)
        assertEquals("proj-123", decodedFuture.projectId)
        assertEquals(listOf("a1", "a2"), decodedFuture.linkedAssetIds)
    }

    @Test
    fun `storage key parsers safely fall back on unknown values`() {
        assertEquals(EditingMode.STANDARD, EditingMode.fromStorageKey("UNKNOWN"))
        assertEquals(EditingMode.ADVANCED, EditingMode.fromStorageKey("advanced"))
        assertEquals(StudioType.VIDEO, StudioType.fromStorageKey(null))
        assertEquals(MediaType.AUDIO, MediaType.fromStorageKey("audio"))
    }

    @Test
    fun `format utils produce accurate studio labels`() {
        assertEquals("0 B", formatFileSize(0L))
        assertEquals("1.5 MB", formatFileSize(1536L * 1024L))
        assertEquals("01:05", formatDuration(65_000L))
        assertEquals("1:01:05", formatDuration(3_665_000L))
        assertEquals("48.0 kHz", formatSampleRate(48_000))
    }
}
