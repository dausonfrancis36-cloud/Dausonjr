package com.example.data.repository

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.data.local.db.MediaAssetDao
import com.example.data.local.db.MediaAssetEntity
import com.example.data.local.storage.LocalStorageManager
import com.example.domain.model.AssetAvailability
import com.example.domain.model.MediaAsset
import com.example.domain.model.MediaType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

class MediaLibraryRepository(
    private val context: Context,
    private val mediaAssetDao: MediaAssetDao,
    private val storageManager: LocalStorageManager,
) {
    val allAssets: Flow<List<MediaAsset>> = mediaAssetDao.observeAllAssets().map { list ->
        list.map { it.toDomainAsset() }
    }

    fun observeAssetsByType(mediaType: MediaType): Flow<List<MediaAsset>> =
        mediaAssetDao.observeAssetsByType(mediaType.name).map { list ->
            list.map { it.toDomainAsset() }
        }

    suspend fun importMediaUri(uri: Uri, mediaType: MediaType): MediaAsset {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
        val inspected = storageManager.inspectMediaUri(uri, mediaType)
        val id = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()

        val entity = MediaAssetEntity(
            id = id,
            displayName = inspected.displayName,
            sourceUri = uri.toString(),
            localManagedPath = null,
            mediaType = mediaType.name,
            mimeType = inspected.mimeType,
            fileSizeBytes = inspected.fileSizeBytes,
            width = inspected.width,
            height = inspected.height,
            durationMs = inspected.durationMs,
            sampleRateHz = inspected.sampleRateHz,
            availability = AssetAvailability.READY.name,
            importedAtMillis = now,
        )
        mediaAssetDao.upsertAsset(entity)
        return entity.toDomainAsset()
    }

    suspend fun relinkAsset(assetId: String, newUri: Uri) {
        val existing = mediaAssetDao.getAssetById(assetId) ?: return
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                newUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
        val mediaType = MediaType.fromStorageKey(existing.mediaType)
        val inspected = storageManager.inspectMediaUri(newUri, mediaType)
        val updated = existing.copy(
            displayName = inspected.displayName,
            sourceUri = newUri.toString(),
            mimeType = inspected.mimeType,
            fileSizeBytes = inspected.fileSizeBytes,
            width = inspected.width,
            height = inspected.height,
            durationMs = inspected.durationMs,
            sampleRateHz = inspected.sampleRateHz,
            availability = AssetAvailability.READY.name,
        )
        mediaAssetDao.upsertAsset(updated)
    }

    suspend fun verifyAssetAvailability(): Int {
        var missingCount = 0
        val assets = mediaAssetDao.getAllAssetsOnce()
        for (asset in assets) {
            val uriToCheck = asset.localManagedPath ?: asset.sourceUri
            val accessible = storageManager.isUriAccessible(uriToCheck)
            val newStatus = if (accessible) AssetAvailability.READY else AssetAvailability.MISSING_ORIGINAL
            if (newStatus == AssetAvailability.MISSING_ORIGINAL) missingCount++
            if (asset.availability != newStatus.name) {
                mediaAssetDao.updateAvailability(asset.id, newStatus.name)
            }
        }
        return missingCount
    }

    suspend fun deleteAsset(assetId: String) {
        mediaAssetDao.deleteAssetById(assetId)
    }
}
