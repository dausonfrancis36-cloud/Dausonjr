package com.example.data.video

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import com.example.domain.video.VideoPerformanceProfile
import com.example.domain.video.VideoTimelineSegment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Lightweight, bounded-memory thumbnail strip generator for Video Studio timeline clips.
 * Uses Android's MediaMetadataRetriever and adapts thumbnail count & size to the device's
 * [VideoPerformanceProfile] (Entry / Balanced / High).
 */
class VideoThumbnailStripLoader(
    private val context: Context,
) {
    private val maxCacheKb = 4 * 1024 // 4 MB hard cap for safe memory usage on mid/entry devices
    private val cache = object : LruCache<String, List<Bitmap>>(maxCacheKb) {
        override fun sizeOf(key: String, value: List<Bitmap>): Int {
            val totalBytes = value.sumOf { if (!it.isRecycled) it.byteCount else 0 }
            return (totalBytes / 1024).coerceAtLeast(1)
        }
    }

    suspend fun loadThumbnailsForSegment(
        segment: VideoTimelineSegment,
        profile: VideoPerformanceProfile,
    ): List<Bitmap> = withContext(Dispatchers.IO) {
        val count = profile.maxThumbnailsPerClip.coerceIn(2, 8)
        val cacheKey = buildString {
            append(segment.sourceUri)
            append('|')
            append(segment.trimStartMs)
            append('-')
            append(segment.trimEndMs)
            append('|')
            append(count)
            append('|')
            append(profile.thumbnailWidthPx)
            append('x')
            append(profile.thumbnailHeightPx)
        }

        cache.get(cacheKey)?.takeIf { list -> list.none { it.isRecycled } }?.let { return@withContext it }

        val uri = runCatching { Uri.parse(segment.sourceUri) }.getOrNull() ?: return@withContext emptyList()
        val retriever = MediaMetadataRetriever()
        val frames = mutableListOf<Bitmap>()

        try {
            retriever.setDataSource(context, uri)
            val spanMs = segment.durationMs.coerceAtLeast(1L)
            val stepMs = spanMs.toDouble() / count.toDouble()

            for (i in 0 until count) {
                currentCoroutineContext().ensureActive()
                val sampleMs = (segment.trimStartMs + (i + 0.5) * stepMs)
                    .toLong()
                    .coerceIn(segment.trimStartMs, segment.trimEndMs)
                val timeUs = sampleMs * 1000L

                val frame = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                    runCatching {
                        retriever.getScaledFrameAtTime(
                            timeUs,
                            MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                            profile.thumbnailWidthPx,
                            profile.thumbnailHeightPx,
                        )
                    }.getOrNull()
                } else {
                    runCatching {
                        retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    }.getOrNull()?.let { raw ->
                        val scaled = Bitmap.createScaledBitmap(
                            raw,
                            profile.thumbnailWidthPx,
                            profile.thumbnailHeightPx,
                            true,
                        )
                        if (scaled !== raw) raw.recycle()
                        scaled
                    }
                }

                if (frame != null) {
                    frames.add(frame)
                }
            }

            if (frames.isNotEmpty()) {
                cache.put(cacheKey, frames)
            }
            frames
        } catch (_: Exception) {
            emptyList()
        } finally {
            runCatching { retriever.release() }
        }
    }

    fun clear() {
        cache.evictAll()
    }
}
