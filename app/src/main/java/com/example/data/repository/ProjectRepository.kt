package com.example.data.repository

import com.example.data.local.db.MediaAssetEntity
import com.example.data.local.db.ProjectDao
import com.example.data.local.db.ProjectEntity
import com.example.data.local.db.ProjectMediaCrossRef
import com.example.data.local.storage.LocalStorageManager
import com.example.domain.model.AssetAvailability
import com.example.domain.model.EditingMode
import com.example.domain.model.MediaAsset
import com.example.domain.model.MediaType
import com.example.domain.model.ProjectManifest
import com.example.domain.model.ProjectStatus
import com.example.domain.model.StudioProject
import com.example.domain.model.StudioType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import java.util.UUID

class ProjectRepository(
    private val projectDao: ProjectDao,
    private val storageManager: LocalStorageManager,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    val allProjects: Flow<List<StudioProject>> = projectDao.observeAllProjects().map { list ->
        list.map { it.toDomain() }
    }

    fun observeProject(projectId: String): Flow<StudioProject?> =
        projectDao.observeProjectById(projectId).map { it?.toDomain() }

    fun observeLinkedAssets(projectId: String): Flow<List<MediaAsset>> =
        projectDao.observeLinkedAssetsForProject(projectId).map { list ->
            list.map { it.toDomainAsset() }
        }

    suspend fun createProject(
        name: String,
        studioType: StudioType,
        currentMode: EditingMode,
        targetWidth: Int = 1920,
        targetHeight: Int = 1080,
        targetFps: Int = 30,
        useProxyMedia: Boolean = false,
        notes: String = "",
    ): StudioProject {
        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()
        val cleanName = name.trim().ifBlank { "${studioType.label} Project" }

        val manifest = ProjectManifest(
            schemaVersion = ProjectManifest.CURRENT_SCHEMA_VERSION,
            projectId = id,
            studioType = studioType,
            createdInMode = currentMode,
            targetWidth = targetWidth,
            targetHeight = targetHeight,
            targetFps = targetFps,
            useProxyMedia = useProxyMedia,
            notes = notes.trim(),
        )
        val manifestJson = json.encodeToString(manifest)

        val entity = ProjectEntity(
            id = id,
            name = cleanName,
            studioType = studioType.name,
            lastOpenedMode = currentMode.name,
            schemaVersion = manifest.schemaVersion,
            manifestJson = manifestJson,
            thumbnailUri = null,
            createdAtMillis = now,
            updatedAtMillis = now,
            lastAutosavedAtMillis = now,
            isRecoveredDraft = false,
            status = ProjectStatus.DRAFT.name,
        )

        projectDao.upsertProject(entity)
        storageManager.writeProjectManifestBackup(id, manifestJson)
        return entity.toDomain()
    }

    suspend fun renameProject(projectId: String, newName: String) {
        val clean = newName.trim()
        if (clean.isBlank()) return
        val existing = projectDao.getProjectById(projectId) ?: return
        val updated = existing.copy(
            name = clean,
            updatedAtMillis = System.currentTimeMillis(),
        )
        projectDao.updateProject(updated)
    }

    suspend fun updateProjectStatus(projectId: String, status: ProjectStatus) {
        projectDao.updateProjectStatus(
            projectId = projectId,
            status = status.name,
            updatedAtMillis = System.currentTimeMillis(),
        )
    }

    suspend fun saveProjectManifest(
        projectId: String,
        manifest: ProjectManifest,
        openedInMode: EditingMode,
        thumbnailUri: String? = null,
        isAutosave: Boolean = false,
    ) {
        val existing = projectDao.getProjectById(projectId) ?: return
        val now = System.currentTimeMillis()
        val serialized = json.encodeToString(manifest)
        val updated = existing.copy(
            lastOpenedMode = openedInMode.name,
            schemaVersion = manifest.schemaVersion,
            manifestJson = serialized,
            thumbnailUri = thumbnailUri ?: existing.thumbnailUri,
            updatedAtMillis = now,
            lastAutosavedAtMillis = if (isAutosave) now else existing.lastAutosavedAtMillis,
            isRecoveredDraft = false,
        )
        projectDao.updateProject(updated)
        storageManager.writeProjectManifestBackup(projectId, serialized)
    }

    suspend fun linkAssetToProject(projectId: String, asset: MediaAsset) {
        val existing = projectDao.getProjectById(projectId) ?: return
        projectDao.linkMediaToProject(
            ProjectMediaCrossRef(
                projectId = projectId,
                assetId = asset.id,
                linkedAtMillis = System.currentTimeMillis(),
            )
        )
        val currentDomain = existing.toDomain()
        val updatedLinks = (currentDomain.manifest.linkedAssetIds + asset.id).distinct()
        val newThumb = existing.thumbnailUri
            ?: if (asset.mediaType != MediaType.AUDIO) asset.effectiveUriString else null
        saveProjectManifest(
            projectId = projectId,
            manifest = currentDomain.manifest.copy(linkedAssetIds = updatedLinks),
            openedInMode = currentDomain.lastOpenedMode,
            thumbnailUri = newThumb,
            isAutosave = true,
        )
    }

    suspend fun unlinkAssetFromProject(projectId: String, assetId: String) {
        val existing = projectDao.getProjectById(projectId) ?: return
        projectDao.unlinkMediaFromProject(projectId, assetId)
        val currentDomain = existing.toDomain()
        val updatedLinks = currentDomain.manifest.linkedAssetIds.filterNot { it == assetId }
        saveProjectManifest(
            projectId = projectId,
            manifest = currentDomain.manifest.copy(linkedAssetIds = updatedLinks),
            openedInMode = currentDomain.lastOpenedMode,
            isAutosave = true,
        )
    }

    suspend fun deleteProject(projectId: String) {
        projectDao.deleteProjectById(projectId)
        storageManager.deleteProjectManifestBackup(projectId)
    }

    private fun ProjectEntity.toDomain(): StudioProject {
        val decodedManifest = runCatching {
            json.decodeFromString<ProjectManifest>(manifestJson)
        }.getOrElse {
            ProjectManifest(
                schemaVersion = schemaVersion,
                projectId = id,
                studioType = StudioType.fromStorageKey(studioType),
                createdInMode = EditingMode.fromStorageKey(lastOpenedMode),
            )
        }
        return StudioProject(
            id = id,
            name = name,
            studioType = StudioType.fromStorageKey(studioType),
            lastOpenedMode = EditingMode.fromStorageKey(lastOpenedMode),
            status = ProjectStatus.fromStorageKey(status),
            manifest = decodedManifest,
            thumbnailUri = thumbnailUri,
            createdAtMillis = createdAtMillis,
            updatedAtMillis = updatedAtMillis,
            lastAutosavedAtMillis = lastAutosavedAtMillis,
            isRecoveredDraft = isRecoveredDraft,
        )
    }
}

internal fun MediaAssetEntity.toDomainAsset(): MediaAsset =
    MediaAsset(
        id = id,
        displayName = displayName,
        sourceUri = sourceUri,
        localManagedPath = localManagedPath,
        mediaType = MediaType.fromStorageKey(mediaType),
        mimeType = mimeType,
        fileSizeBytes = fileSizeBytes,
        width = width,
        height = height,
        durationMs = durationMs,
        sampleRateHz = sampleRateHz,
        availability = runCatching { AssetAvailability.valueOf(availability) }
            .getOrDefault(AssetAvailability.READY),
        importedAtMillis = importedAtMillis,
    )
