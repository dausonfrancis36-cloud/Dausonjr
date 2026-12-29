package com.example.domain.video

import java.util.Locale
import kotlin.math.roundToLong

data class VideoTrimRange(
    val startMs: Long,
    val endMs: Long,
) {
    val durationMs: Long
        get() = (endMs - startMs).coerceAtLeast(0L)
}

/**
 * Pure Kotlin helpers for clamping, validating, formatting, and naming single-video trim ranges.
 */
object VideoTrimMath {
    const val MIN_TRIM_DURATION_MS: Long = 500L

    fun clampTrimRange(
        startMs: Long,
        endMs: Long,
        totalDurationMs: Long,
        minDurationMs: Long = MIN_TRIM_DURATION_MS,
    ): VideoTrimRange {
        if (totalDurationMs <= 0L) return VideoTrimRange(0L, 0L)

        val effectiveMin = minDurationMs.coerceIn(1L, totalDurationMs)
        var safeStart = startMs.coerceIn(0L, totalDurationMs)
        var safeEnd = endMs.coerceIn(0L, totalDurationMs)

        if (safeEnd < safeStart) {
            val mid = (safeStart + safeEnd) / 2L
            safeStart = mid
            safeEnd = mid
        }

        if (safeEnd - safeStart < effectiveMin) {
            val maxStart = (totalDurationMs - effectiveMin).coerceAtLeast(0L)
            if (safeStart <= maxStart) {
                safeEnd = (safeStart + effectiveMin).coerceAtMost(totalDurationMs)
            } else {
                safeStart = maxStart
                safeEnd = totalDurationMs
            }
        }

        return VideoTrimRange(startMs = safeStart, endMs = safeEnd)
    }

    fun isWithinTrimBounds(positionMs: Long, startMs: Long, endMs: Long): Boolean {
        return positionMs in startMs..endMs
    }

    /**
     * Formats milliseconds with tenth-of-a-second precision for trim handles (e.g. "00:04.2" or "1:02:05.0").
     */
    fun formatTrimTimestamp(timeMs: Long): String {
        val safeMs = timeMs.coerceAtLeast(0L)
        val totalTenths = (safeMs / 100.0).roundToLong()
        val tenths = totalTenths % 10L
        val totalSeconds = totalTenths / 10L
        val seconds = totalSeconds % 60L
        val totalMinutes = totalSeconds / 60L
        val minutes = totalMinutes % 60L
        val hours = totalMinutes / 60L

        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d.%d", hours, minutes, seconds, tenths)
        } else {
            String.format(Locale.US, "%02d:%02d.%d", minutes, seconds, tenths)
        }
    }

    /**
     * Strips path-unsafe characters and known video extensions so exports always end with a clean ".mp4".
     */
    fun sanitizeExportBaseName(rawName: String, fallbackTimestampMs: Long = System.currentTimeMillis()): String {
        val cleaned = rawName.trim()
            .replace(Regex("""[\\/:*?"<>|]"""), "_")
            .replace(Regex("""\.(mp4|mov|mkv|webm|3gp|m4v|avi)$""", RegexOption.IGNORE_CASE), "")
            .trim('.', ' ', '_')
        return cleaned.ifBlank { "dauson_trimmed_$fallbackTimestampMs" }
    }
}
