package com.example.data.local.storage

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.example.domain.model.MediaType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class InspectedMediaMetadata(
    val displayName: String,
    val mimeType: String,
    val fileSizeBytes: Long,
    val width: Int,
    val height: Int,
    val durationMs: Long,
    val sampleRateHz: Int,
)

data class StorageStats(
    val projectFilesBytes: Long,
    val proxyAndCacheBytes: Long,
    val importedCopiesBytes: Long,
) {
    val totalManagedBytes: Long
        get() = projectFilesBytes + proxyAndCacheBytes + importedCopiesBytes
}

/**
 * Manages Dauson Studio's isolated local directories, non-destructive media metadata inspection,
 * project manifest backups, and cache cleanup. Never modifies user original files.
 */
class LocalStorageManager(
    private val context: Context,
) {
    private val projectsDir: File by lazy {
        File(context.filesDir, "dauson_projects").apply { mkdirs() }
    }
    private val proxiesDir: File by lazy {
        File(context.cacheDir, "dauson_proxies").apply { mkdirs() }
    }
    private val mediaMirrorDir: File by lazy {
        File(context.filesDir, "dauson_media_links").apply { mkdirs() }
    }

    fun getProjectManifestFile(projectId: String): File =
        File(projectsDir, "$projectId.dausonproj.json")

    suspend fun writeProjectManifestBackup(projectId: String, json: String) = withContext(Dispatchers.IO) {
        getProjectManifestFile(projectId).writeText(json)
    }

    suspend fun deleteProjectManifestBackup(projectId: String) = withContext(Dispatchers.IO) {
        getProjectManifestFile(projectId).delete()
    }

    suspend fun inspectMediaUri(uri: Uri, mediaType: MediaType): InspectedMediaMetadata =
        withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            val mimeType = resolver.getType(uri) ?: when (mediaType) {
                MediaType.PHOTO -> "image/*"
                MediaType.VIDEO -> "video/*"
                MediaType.AUDIO -> "audio/*"
            }

            var displayName = "Imported ${mediaType.label}"
            var fileSizeBytes = 0L

            runCatching {
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                    ?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                            if (nameIdx >= 0) {
                                cursor.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { displayName = it }
                            }
                            if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                                fileSizeBytes = cursor.getLong(sizeIdx)
                            }
                        }
                    }
            }

            var width = 0
            var height = 0
            var durationMs = 0L
            var sampleRateHz = 0

            when (mediaType) {
                MediaType.PHOTO -> {
                    runCatching {
                        resolver.openInputStream(uri)?.use { stream ->
                            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            BitmapFactory.decodeStream(stream, null, opts)
                            width = opts.outWidth.coerceAtLeast(0)
                            height = opts.outHeight.coerceAtLeast(0)
                        }
                    }
                }
                MediaType.VIDEO -> {
                    val retriever = MediaMetadataRetriever()
                    runCatching {
                        retriever.setDataSource(context, uri)
                        width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                            ?.toIntOrNull() ?: 0
                        height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                            ?.toIntOrNull() ?: 0
                        durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                            ?.toLongOrNull() ?: 0L
                    }
                    runCatching { retriever.release() }
                }
                MediaType.AUDIO -> {
                    val retriever = MediaMetadataRetriever()
                    runCatching {
                        retriever.setDataSource(context, uri)
                        durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                            ?.toLongOrNull() ?: 0L
                    }
                    runCatching { retriever.release() }

                    val extractor = MediaExtractor()
                    runCatching {
                        extractor.setDataSource(context, uri, null)
                        for (i in 0 until extractor.trackCount) {
                            val format = extractor.getTrackFormat(i)
                            val trackMime = format.getString(MediaFormat.KEY_MIME) ?: ""
                            if (trackMime.startsWith("audio/") && format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                sampleRateHz = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                                break
                            }
                        }
                    }
                    runCatching { extractor.release() }
                }
            }

            InspectedMediaMetadata(
                displayName = displayName,
                mimeType = mimeType,
                fileSizeBytes = fileSizeBytes,
                width = width,
                height = height,
                durationMs = durationMs,
                sampleRateHz = sampleRateHz,
            )
        }

    suspend fun isUriAccessible(uriString: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val uri = Uri.parse(uriString)
            if (uri.scheme == "file") {
                File(uri.path ?: "").exists()
            } else {
                context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
            }
        }.getOrDefault(false)
    }

    suspend fun computeStorageStats(): StorageStats = withContext(Dispatchers.IO) {
        StorageStats(
            projectFilesBytes = folderSize(projectsDir),
            proxyAndCacheBytes = folderSize(proxiesDir) + folderSize(context.cacheDir),
            importedCopiesBytes = folderSize(mediaMirrorDir),
        )
    }

    suspend fun clearCaches(): StorageStats = withContext(Dispatchers.IO) {
        proxiesDir.deleteRecursively()
        proxiesDir.mkdirs()
        context.cacheDir.listFiles()?.forEach { child ->
            if (child.name != "dauson_proxies") {
                child.deleteRecursively()
            }
        }
        computeStorageStats()
    }

    private fun folderSize(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }
}
