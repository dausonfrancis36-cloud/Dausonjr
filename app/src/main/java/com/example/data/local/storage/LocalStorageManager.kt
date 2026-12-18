package com.example.data.local.storage

import android.content.Context
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.example.domain.model.MediaType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream

data class InspectedMediaMetadata(
    val displayName: String,
    val mimeType: String,
    val fileSizeBytes: Long,
    val width: Int,
    val height: Int,
    val durationMs: Long,
    val sampleRateHz: Int,
)

sealed interface PhotoMirrorResult {
    data class Success(
        val displayName: String,
        val managedFileUri: String,
        val mimeType: String,
        val fileSizeBytes: Long,
        val width: Int,
        val height: Int,
    ) : PhotoMirrorResult

    data class UnsupportedFormat(val detectedMime: String) : PhotoMirrorResult
    data class InvalidImage(val reason: String) : PhotoMirrorResult
}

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
 * durable photo source copies (for ephemeral Photo Picker / SAF grants), project manifest backups,
 * and cache cleanup. Never modifies user original files.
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

    private val supportedPhotoContainerMimes = setOf(
        "image/jpeg",
        "image/jpg",
        "image/png",
        "image/webp",
        "image/heic",
        "image/heif",
    )

    fun getProjectManifestFile(projectId: String): File =
        File(projectsDir, "$projectId.dausonproj.json")

    suspend fun writeProjectManifestBackup(projectId: String, json: String) = withContext(Dispatchers.IO) {
        getProjectManifestFile(projectId).writeText(json)
    }

    suspend fun deleteProjectManifestBackup(projectId: String) = withContext(Dispatchers.IO) {
        getProjectManifestFile(projectId).delete()
    }

    /**
     * Opens a readable [InputStream] from any Android [Uri] (content://, file://, android.resource://,
     * or bare filesystem path), falling back to [android.content.ContentResolver.openAssetFileDescriptor]
     * when document providers do not return a direct input stream.
     */
    fun openReadableStream(uri: Uri): InputStream? {
        val scheme = uri.scheme?.lowercase()
        if (scheme == "file" || scheme.isNullOrBlank()) {
            val filePath = uri.path ?: return null
            val file = File(filePath)
            return if (file.exists() && file.canRead()) file.inputStream() else null
        }

        val resolver = context.contentResolver
        val directStream = runCatching { resolver.openInputStream(uri) }.getOrNull()
        if (directStream != null) return directStream

        return runCatching {
            resolver.openAssetFileDescriptor(uri, "r")?.createInputStream()
        }.getOrNull()
    }

    /**
     * Streams an imported photo into Dauson Studio's private app storage in a single pass,
     * verifies actual image header bounds and MIME format (JPEG/PNG/WebP/HEIC), and preserves
     * the user's original gallery file untouched while eliminating transient Photo Picker permission loss.
     */
    suspend fun mirrorAndInspectPhotoUri(
        uri: Uri,
        assetId: String,
    ): PhotoMirrorResult = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val declaredMime = runCatching { resolver.getType(uri)?.lowercase() }.getOrNull()
        val displayName = resolveDisplayName(uri, MediaType.PHOTO)

        val tempFile = File(mediaMirrorDir, "staging_$assetId.tmp")
        try {
            val stream = try {
                openReadableStream(uri)
            } catch (sec: SecurityException) {
                return@withContext PhotoMirrorResult.InvalidImage(
                    "Permission denied while reading photo URI. Please re-select the image."
                )
            } catch (fnf: FileNotFoundException) {
                return@withContext PhotoMirrorResult.InvalidImage(
                    "Selected image file was not found."
                )
            } ?: return@withContext PhotoMirrorResult.InvalidImage(
                "Unable to open image stream from selected file."
            )

            var copiedBytes = 0L
            stream.use { input ->
                tempFile.outputStream().use { output ->
                    copiedBytes = input.copyTo(output, bufferSize = 32 * 1024)
                    output.flush()
                }
            }

            if (copiedBytes <= 0L || !tempFile.exists() || tempFile.length() <= 0L) {
                tempFile.delete()
                return@withContext PhotoMirrorResult.InvalidImage("Selected image file is empty (0 bytes).")
            }

            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(tempFile.absolutePath, boundsOpts)
            val rawW = boundsOpts.outWidth
            val rawH = boundsOpts.outHeight
            val decodedMime = boundsOpts.outMimeType?.lowercase()

            if (rawW <= 0 || rawH <= 0) {
                tempFile.delete()
                if (declaredMime != null && !declaredMime.startsWith("image/") && declaredMime != "application/octet-stream") {
                    return@withContext PhotoMirrorResult.UnsupportedFormat(declaredMime)
                }
                return@withContext PhotoMirrorResult.InvalidImage(
                    "File is corrupted or not a supported JPEG, PNG, or WebP image."
                )
            }

            val effectiveMime = decodedMime ?: declaredMime ?: "unknown"
            if (effectiveMime !in supportedPhotoContainerMimes) {
                tempFile.delete()
                return@withContext PhotoMirrorResult.UnsupportedFormat(effectiveMime)
            }

            val exifOrientation = runCatching {
                ExifInterface(tempFile.absolutePath).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

            val swapsAxes = exifOrientation == ExifInterface.ORIENTATION_ROTATE_90 ||
                exifOrientation == ExifInterface.ORIENTATION_ROTATE_270 ||
                exifOrientation == ExifInterface.ORIENTATION_TRANSPOSE ||
                exifOrientation == ExifInterface.ORIENTATION_TRANSVERSE

            val ext = extensionForMime(effectiveMime)
            val finalFile = File(mediaMirrorDir, "$assetId.$ext")
            if (finalFile.exists()) finalFile.delete()
            if (!tempFile.renameTo(finalFile)) {
                tempFile.copyTo(finalFile, overwrite = true)
                tempFile.delete()
            }

            PhotoMirrorResult.Success(
                displayName = displayName,
                managedFileUri = Uri.fromFile(finalFile).toString(),
                mimeType = effectiveMime,
                fileSizeBytes = finalFile.length(),
                width = if (swapsAxes) rawH else rawW,
                height = if (swapsAxes) rawW else rawH,
            )
        } catch (sec: SecurityException) {
            tempFile.delete()
            PhotoMirrorResult.InvalidImage("Permission to read photo URI was denied.")
        } catch (e: Exception) {
            tempFile.delete()
            PhotoMirrorResult.InvalidImage(e.localizedMessage ?: "Failed to read selected photo.")
        }
    }

    suspend fun deleteManagedMediaCopy(managedPathOrUri: String?) = withContext(Dispatchers.IO) {
        if (managedPathOrUri.isNullOrBlank()) return@withContext
        runCatching {
            val uri = Uri.parse(managedPathOrUri)
            val path = if (uri.scheme == "file" || uri.scheme.isNullOrBlank()) uri.path else null
            if (!path.isNullOrBlank()) {
                val target = File(path)
                if (target.canonicalPath.startsWith(mediaMirrorDir.canonicalPath) && target.exists()) {
                    target.delete()
                }
            }
        }
    }

    suspend fun inspectMediaUri(uri: Uri, mediaType: MediaType): InspectedMediaMetadata =
        withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            val mimeType = runCatching { resolver.getType(uri) }.getOrNull() ?: when (mediaType) {
                MediaType.PHOTO -> "image/*"
                MediaType.VIDEO -> "video/*"
                MediaType.AUDIO -> "audio/*"
            }

            val displayName = resolveDisplayName(uri, mediaType)
            var fileSizeBytes = resolveFileSize(uri)

            var width = 0
            var height = 0
            var durationMs = 0L
            var sampleRateHz = 0

            when (mediaType) {
                MediaType.PHOTO -> {
                    runCatching {
                        openReadableStream(uri)?.use { stream ->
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
            val scheme = uri.scheme?.lowercase()
            if (scheme == "file" || scheme.isNullOrBlank()) {
                val file = File(uri.path ?: "")
                file.exists() && file.canRead() && file.length() > 0L
            } else {
                context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true }
                    ?: context.contentResolver.openInputStream(uri)?.use { true }
                    ?: false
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

    private fun resolveDisplayName(uri: Uri, mediaType: MediaType): String {
        val scheme = uri.scheme?.lowercase()
        if (scheme == "file" || scheme.isNullOrBlank()) {
            val name = uri.path?.let { File(it).name }
            if (!name.isNullOrBlank()) return name
        }
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) {
                            val name = cursor.getString(idx)
                            if (!name.isNullOrBlank()) return name
                        }
                    }
                }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: "Imported ${mediaType.label}"
    }

    private fun resolveFileSize(uri: Uri): Long {
        val scheme = uri.scheme?.lowercase()
        if (scheme == "file" || scheme.isNullOrBlank()) {
            return uri.path?.let { File(it).takeIf(File::exists)?.length() } ?: 0L
        }
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (idx >= 0 && !cursor.isNull(idx)) cursor.getLong(idx) else 0L
                    } else 0L
                } ?: 0L
        }.getOrDefault(0L)
    }

    private fun extensionForMime(mime: String): String = when (mime.lowercase()) {
        "image/png" -> "png"
        "image/webp" -> "webp"
        "image/heic" -> "heic"
        "image/heif" -> "heif"
        else -> "jpg"
    }

    private fun folderSize(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }
}
