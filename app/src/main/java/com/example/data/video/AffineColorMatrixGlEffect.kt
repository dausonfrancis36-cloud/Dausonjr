package com.example.data.video

import android.content.Context
import android.opengl.GLES20
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import com.example.domain.video.VideoClipEdits
import com.example.domain.video.VideoEditMath
import com.example.domain.video.VideoExportMath

/**
 * Single-pass OpenGL ES 2.0 effect applying the exact same 4×5 affine RGBA ColorMatrix
 * (filter preset + temperature + saturation + contrast + brightness) used by the Live Preview's
 * Android `ColorMatrixColorFilter`.
 */
@UnstableApi
class AffineColorMatrixGlEffect(
    private val colorMatrix4x5: FloatArray,
) : GlEffect {

    constructor(edits: VideoClipEdits) : this(VideoEditMath.buildColorMatrixValues(edits))

    init {
        require(colorMatrix4x5.size >= 20) { "Color matrix must contain 20 floats." }
    }

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return AffineColorMatrixShaderProgram(colorMatrix4x5, useHdr)
    }

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean {
        val identity = floatArrayOf(
            1f, 0f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f, 0f,
            0f, 0f, 1f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        )
        return colorMatrix4x5.indices.all { idx ->
            kotlin.math.abs(colorMatrix4x5[idx] - identity[idx]) < 0.001f
        }
    }
}

@UnstableApi
private class AffineColorMatrixShaderProgram(
    colorMatrix4x5: FloatArray,
    useHdr: Boolean,
) : BaseGlShaderProgram(useHdr, /* inputTexturePoolCapacity= */ 1) {

    private val glProgram: GlProgram = GlProgram(VERTEX_SHADER, FRAGMENT_SHADER)
    private val matrix4x4ColMajor: FloatArray
    private val offsetVec4: FloatArray

    init {
        val (mat4, offset) = VideoExportMath.colorMatrixToGlUniforms(colorMatrix4x5)
        matrix4x4ColMajor = mat4
        offsetVec4 = offset

        glProgram.setBufferAttribute(
            "aFramePosition",
            GlUtil.getNormalizedCoordinateBounds(),
            GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE,
        )
        glProgram.setFloatsUniform("uColorMatrix", matrix4x4ColMajor)
        glProgram.setFloatsUniform("uColorOffset", offsetVec4)
    }

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        return Size(inputWidth, inputHeight)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        try {
            glProgram.use()
            glProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, /* texUnitIndex= */ 0)
            glProgram.setFloatsUniform("uColorMatrix", matrix4x4ColMajor)
            glProgram.setFloatsUniform("uColorOffset", offsetVec4)
            glProgram.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, /* first= */ 0, /* count= */ 4)
        } catch (e: GlUtil.GlException) {
            throw androidx.media3.common.VideoFrameProcessingException(e, presentationTimeUs)
        }
    }

    override fun release() {
        super.release()
        try {
            glProgram.delete()
        } catch (_: GlUtil.GlException) {
            // Safe best-effort GL cleanup during teardown
        }
    }

    private companion object {
        const val VERTEX_SHADER = """
            attribute vec4 aFramePosition;
            varying vec2 vTexSamplingCoord;
            void main() {
                gl_Position = aFramePosition;
                vTexSamplingCoord = vec2(aFramePosition.x * 0.5 + 0.5, aFramePosition.y * 0.5 + 0.5);
            }
        """

        const val FRAGMENT_SHADER = """
            precision mediump float;
            uniform sampler2D uTexSampler;
            uniform mat4 uColorMatrix;
            uniform vec4 uColorOffset;
            varying vec2 vTexSamplingCoord;
            void main() {
                vec4 src = texture2D(uTexSampler, vTexSamplingCoord);
                vec4 transformed = uColorMatrix * src + uColorOffset;
                gl_FragColor = vec4(clamp(transformed.rgb, 0.0, 1.0), src.a);
            }
        """
    }
}
