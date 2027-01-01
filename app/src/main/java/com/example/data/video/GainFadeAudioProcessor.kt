package com.example.data.video

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.example.domain.video.VideoClipEdits
import com.example.domain.video.VideoExportMath
import java.nio.ByteBuffer
import kotlin.math.roundToInt

/**
 * Per-clip PCM audio processor applying constant volume gain plus linear fade-in and fade-out
 * envelopes matching Live Preview (`VideoEditMath.effectiveAudioVolume`), including speed-scaled
 * clip durations. Supports 16-bit integer PCM and 32-bit float PCM across any channel count.
 */
@UnstableApi
class GainFadeAudioProcessor(
    private val edits: VideoClipEdits,
    private val sourceClipDurationMs: Long,
    private val outputClipDurationMs: Long,
) : BaseAudioProcessor() {

    private var processedFrames: Long = 0L

    override fun onConfigure(
        inputAudioFormat: AudioProcessor.AudioFormat,
    ): AudioProcessor.AudioFormat {
        if (!edits.hasAudioEdits) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        val encoding = inputAudioFormat.encoding
        if (encoding != C.ENCODING_PCM_16BIT && encoding != C.ENCODING_PCM_FLOAT) {
            throw AudioProcessor.UnhandledAudioFormatException(
                "Unsupported PCM encoding for volume/fade processing: $encoding",
                inputAudioFormat,
            )
        }
        if (inputAudioFormat.channelCount <= 0 || inputAudioFormat.sampleRate <= 0) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val position = inputBuffer.position()
        val limit = inputBuffer.limit()
        val remaining = limit - position
        if (remaining <= 0) return

        val channels = inputAudioFormat.channelCount
        val sampleRate = inputAudioFormat.sampleRate.toLong().coerceAtLeast(1L)
        val encoding = inputAudioFormat.encoding
        val bytesPerSample = if (encoding == C.ENCODING_PCM_FLOAT) 4 else 2
        val bytesPerFrame = bytesPerSample * channels
        if (bytesPerFrame <= 0) {
            inputBuffer.position(limit)
            return
        }

        val frameCount = remaining / bytesPerFrame
        val output = replaceOutputBuffer(remaining)

        for (frame in 0 until frameCount) {
            val frameIndex = processedFrames + frame
            val offsetMs = (frameIndex * 1000L) / sampleRate
            val gain = VideoExportMath.audioGainForOutputSample(
                edits = edits,
                sourceClipDurationMs = sourceClipDurationMs,
                outputOffsetMs = offsetMs,
                outputDurationMs = outputClipDurationMs,
            )

            if (encoding == C.ENCODING_PCM_16BIT) {
                for (ch in 0 until channels) {
                    val sample = inputBuffer.getShort()
                    val scaled = (sample * gain).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    output.putShort(scaled.toShort())
                }
            } else {
                for (ch in 0 until channels) {
                    val sample = inputBuffer.getFloat()
                    output.putFloat((sample * gain).coerceIn(-1f, 1f))
                }
            }
        }

        // Preserve any trailing partial bytes safely without dropping stream alignment
        while (inputBuffer.hasRemaining()) {
            output.put(inputBuffer.get())
        }

        processedFrames += frameCount
        output.flip()
    }

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        processedFrames = 0L
    }

    override fun onReset() {
        processedFrames = 0L
    }
}
