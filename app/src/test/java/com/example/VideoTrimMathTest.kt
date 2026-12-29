package com.example

import com.example.domain.video.VideoTrimMath
import com.example.domain.video.VideoTrimRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoTrimMathTest {

    @Test
    fun `clampTrimRange preserves valid range inside video bounds`() {
        val result = VideoTrimMath.clampTrimRange(
            startMs = 2_000L,
            endMs = 7_500L,
            totalDurationMs = 15_000L,
        )
        assertEquals(VideoTrimRange(2_000L, 7_500L), result)
        assertEquals(5_500L, result.durationMs)
    }

    @Test
    fun `clampTrimRange clamps negative and overflowing bounds safely`() {
        val result = VideoTrimMath.clampTrimRange(
            startMs = -1_500L,
            endMs = 25_000L,
            totalDurationMs = 10_000L,
        )
        assertEquals(VideoTrimRange(0L, 10_000L), result)
    }

    @Test
    fun `clampTrimRange enforces minimum duration near start middle and end`() {
        val nearStart = VideoTrimMath.clampTrimRange(
            startMs = 100L,
            endMs = 200L,
            totalDurationMs = 5_000L,
            minDurationMs = 500L,
        )
        assertEquals(100L, nearStart.startMs)
        assertEquals(600L, nearStart.endMs)

        val nearEnd = VideoTrimMath.clampTrimRange(
            startMs = 4_900L,
            endMs = 5_000L,
            totalDurationMs = 5_000L,
            minDurationMs = 500L,
        )
        assertEquals(4_500L, nearEnd.startMs)
        assertEquals(5_000L, nearEnd.endMs)

        val swapped = VideoTrimMath.clampTrimRange(
            startMs = 3_000L,
            endMs = 1_000L,
            totalDurationMs = 5_000L,
            minDurationMs = 500L,
        )
        assertTrue(swapped.durationMs >= 500L)
        assertTrue(swapped.startMs >= 0L && swapped.endMs <= 5_000L)
    }

    @Test
    fun `clampTrimRange handles zero duration and clips shorter than default minimum`() {
        assertEquals(
            VideoTrimRange(0L, 0L),
            VideoTrimMath.clampTrimRange(0L, 1_000L, totalDurationMs = 0L),
        )
        assertEquals(
            VideoTrimRange(0L, 300L),
            VideoTrimMath.clampTrimRange(0L, 100L, totalDurationMs = 300L, minDurationMs = 500L),
        )
    }

    @Test
    fun `formatTrimTimestamp formats sub-second minutes and hours cleanly`() {
        assertEquals("00:00.0", VideoTrimMath.formatTrimTimestamp(-50L))
        assertEquals("00:04.2", VideoTrimMath.formatTrimTimestamp(4_200L))
        assertEquals("01:05.8", VideoTrimMath.formatTrimTimestamp(65_800L))
        assertEquals("1:02:05.0", VideoTrimMath.formatTrimTimestamp(3_725_000L))
    }

    @Test
    fun `sanitizeExportBaseName strips unsafe chars and known extensions`() {
        assertEquals("clip_01", VideoTrimMath.sanitizeExportBaseName("clip_01.mp4"))
        assertEquals("holiday_cut", VideoTrimMath.sanitizeExportBaseName("holiday/cut.MOV"))
        assertEquals("my_clip_1", VideoTrimMath.sanitizeExportBaseName("my:clip*1.webm"))
        assertEquals("dauson_trimmed_12345", VideoTrimMath.sanitizeExportBaseName("   ", fallbackTimestampMs = 12345L))
    }

    @Test
    fun `isWithinTrimBounds respects inclusive start and end boundaries`() {
        assertTrue(VideoTrimMath.isWithinTrimBounds(1_000L, 1_000L, 4_000L))
        assertTrue(VideoTrimMath.isWithinTrimBounds(2_500L, 1_000L, 4_000L))
        assertTrue(VideoTrimMath.isWithinTrimBounds(4_000L, 1_000L, 4_000L))
        assertFalse(VideoTrimMath.isWithinTrimBounds(999L, 1_000L, 4_000L))
        assertFalse(VideoTrimMath.isWithinTrimBounds(4_001L, 1_000L, 4_000L))
    }
}
