package com.example.data.repository

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.data.local.db.MediaAssetDao
import com.example.data.local.db.MediaAssetEntity
import com.example.data.local.storage.LocalStorageManager
import com.example.data.local.storage.PhotoMirrorResult
import com.example.domain.model.AssetAvailability
import com.example.domain.model.MediaAsset
import com.example.domain.model.MediaType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

sealed interface MediaImportResult {
    data class Success(val asset: MediaAsset) : MediaImportResult
    data class UnsupportedType(val detectedMime: String) : MediaImportResult
    data class Error(val message: String) : MediaImportResult
}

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

    suspend fun getAssetById(assetId: String): MediaAsset? =
        mediaAssetDao.getAssetById(assetId)?.toDomainAsset()

    suspend fun importMediaUriSafe(uri: Uri, mediaType: MediaType): MediaImportResult {
        return runCatching {
            val resolvedMime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
            if (!isSupportedMimeType(resolvedMime, mediaType)) {
                return MediaImportResult.UnsupportedType(resolvedMime ?: "unknown")
            }

            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }

            val id = UUID.randomUUID().toString()
            val now = System.currentTimeMillis()

            if (mediaType == MediaType.PHOTO) {
                when (val mirror = storageManager.mirrorAndInspectPhotoUri(uri, id)) {
                    is PhotoMirrorResult.Success -> {
                        val entity = MediaAssetEntity(
                            id = id,
                            displayName = mirror.displayName,
                            sourceUri = uri.toString(),
                            localManagedPath = mirror.managedFileUri,
                            mediaType = MediaType.PHOTO.name,
                            mimeType = mirror.mimeType,
                            fileSizeBytes = mirror.fileSizeBytes,
                            width = mirror.width,
                            height = mirror.height,
                            durationMs = 0L,
                            sampleRateHz = 0,
                            availability = AssetAvailability.READY.name,
                            importedAtMillis = now,
                        )
                        mediaAssetDao.upsertAsset(entity)
                        MediaImportResult.Success(entity.toDomainAsset())
                    }
                    is PhotoMirrorResult.UnsupportedFormat -> {
                        MediaImportResult.UnsupportedType(mirror.detectedMime)
                    }
                    is PhotoMirrorResult.InvalidImage -> {
                        MediaImportResult.Error(mirror.reason)
                    }
                }
            } else {
                val inspected = storageManager.inspectMediaUri(uri, mediaType)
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
                MediaImportResult.Success(entity.toDomainAsset())
            }
        }.getOrElse { error ->
            MediaImportResult.Error(error.localizedMessage ?: "Unable to read selected media.")
        }
    }

    suspend fun importMediaUri(uri: Uri, mediaType: MediaType): MediaAsset {
        return when (val result = importMediaUriSafe(uri, mediaType)) {
            is MediaImportResult.Success -> result.asset
            is MediaImportResult.UnsupportedType -> error("Unsupported media format: ${result.detectedMime}")
            is MediaImportResult.Error -> error(result.message)
        }
    }

    suspend fun relinkAssetSafe(assetId: String, newUri: Uri): MediaImportResult {
        val existing = mediaAssetDao.getAssetById(assetId)
            ?: return MediaImportResult.Error("Original asset record no longer exists.")

        runCatching {
            context.contentResolver.takePersistableUriPermission(
                newUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }

        val mediaType = MediaType.fromStorageKey(existing.mediaType)
        if (mediaType == MediaType.PHOTO) {
            val resolvedMime = runCatching { context.contentResolver.getType(newUri) }.getOrNull()
            if (!isSupportedMimeType(resolvedMime, MediaType.PHOTO)) {
                return MediaImportResult.UnsupportedType(resolvedMime ?: "unknown")
            }
            return when (val mirror = storageManager.mirrorAndInspectPhotoUri(newUri, existing.id)) {
                is PhotoMirrorResult.Success -> {
                    if (existing.localManagedPath != null && existing.localManagedPath != mirror.managedFileUri) {
                        storageManager.deleteManagedMediaCopy(existing.localManagedPath)
                    }
                    val updated = existing.copy(
                        displayName = mirror.displayName,
                        sourceUri = newUri.toString(),
                        localManagedPath = mirror.managedFileUri,
                        mimeType = mirror.mimeType,
                        fileSizeBytes = mirror.fileSizeBytes,
                        width = mirror.width,
                        height = mirror.height,
                        availability = AssetAvailability.READY.name,
                    )
                    mediaAssetDao.upsertAsset(updated)
                    MediaImportResult.Success(updated.toDomainAsset())
                }
                is PhotoMirrorResult.UnsupportedFormat -> MediaImportResult.UnsupportedType(mirror.detectedMime)
                is PhotoMirrorResult.InvalidImage -> MediaImportResult.Error(mirror.reason)
            }
        }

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
        return MediaImportResult.Success(updated.toDomainAsset())
    }

    suspend fun relinkAsset(assetId: String, newUri: Uri) {
        relinkAssetSafe(assetId, newUri)
    }

    suspend fun verifyAssetAvailability(): Int {
        var missingCount = 0
        val assets = mediaAssetDao.getAllAssetsOnce()
        for (asset in assets) {
            val managedOk = asset.localManagedPath?.let { storageManager.isUriAccessible(it) } ?: false
            val sourceOk = storageManager.isUriAccessible(asset.sourceUri)
            val newStatus = if (managedOk || sourceOk) AssetAvailability.READY else AssetAvailability.MISSING_ORIGINAL
            if (newStatus == AssetAvailability.MISSING_ORIGINAL) missingCount++
            if (asset.availability != newStatus.name) {
                mediaAssetDao.updateAvailability(asset.id, newStatus.name)
            }
        }
        return missingCount
    }

    suspend fun deleteAsset(assetId: String) {
        val existing = mediaAssetDao.getAssetById(assetId)
        mediaAssetDao.deleteAssetById(assetId)
        storageManager.deleteManagedMediaCopy(existing?.localManagedPath)
    }

    companion object {
        private val SUPPORTED_PHOTO_MIMES = setOf(
            "image/jpeg",
            "image/jpg",
            "image/png",
            "image/webp",
            "image/heic",
            "image/heif",
            "image/*",
            "application/octet-stream",
        )

        fun isSupportedMimeType(mimeType: String?, expectedType: MediaType): Boolean {
            if (mimeType.isNullOrBlank()) return true
            val normalized = mimeType.lowercase().trim()
            return when (expectedType) {
                MediaType.PHOTO -> normalized in SUPPORTED_PHOTO_MIMES
                MediaType.VIDEO -> normalized.startsWith("video/")
                MediaType.AUDIO -> normalized.startsWith("audio/") || normalized == "application/ogg"
            }
        }
    }
}
