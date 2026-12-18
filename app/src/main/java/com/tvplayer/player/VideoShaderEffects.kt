package com.tvplayer.player

import android.opengl.GLES20
import androidx.media3.common.Effect
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.Contrast
import androidx.media3.effect.GlEffect
import androidx.media3.effect.HslAdjustment
import androidx.media3.effect.RgbAdjustment
import androidx.media3.effect.RgbFilter
import com.tvplayer.model.VideoShaderPreset

object VideoShaderEffects {
    fun build(preset: VideoShaderPreset): List<Effect> = when (preset) {
        VideoShaderPreset.NONE -> emptyList()
        VideoShaderPreset.SHARP_DETAIL -> listOf(GlEffect { _, useHdr -> SharpenShader(useHdr) })
        VideoShaderPreset.CINEMA_VIVID -> listOf(
            HslAdjustment.Builder().adjustSaturation(16f).build(),
            Contrast(0.12f)
        )
        VideoShaderPreset.NIGHT_WARM -> listOf(
            RgbAdjustment.Builder().setRedScale(1.06f).setGreenScale(0.97f).setBlueScale(0.76f).build(),
            Contrast(0.06f)
        )
        VideoShaderPreset.NOIR_CINEMA -> listOf(RgbFilter.createGrayscaleFilter(), Contrast(0.24f))
        VideoShaderPreset.RETRO_CRT -> listOf(GlEffect { _, useHdr -> CrtShader(useHdr) })
    }
}

private class SharpenShader(useHdr: Boolean) : BaseGlShaderProgram(useHdr, 1) {
    private val program = createProgram(VERTEX_SHADER, SHARP_FRAGMENT_SHADER)

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        program.setFloatsUniform(
            "uTexelSize",
            floatArrayOf(1f / inputWidth.coerceAtLeast(1), 1f / inputHeight.coerceAtLeast(1))
        )
        return Size(inputWidth, inputHeight)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        try {
            program.use()
            program.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            program.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e, presentationTimeUs)
        }
    }

    override fun release() {
        super.release()
        deleteProgram(program)
    }
}

private class CrtShader(useHdr: Boolean) : BaseGlShaderProgram(useHdr, 1) {
    private val program = createProgram(VERTEX_SHADER, CRT_FRAGMENT_SHADER)

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        program.setFloatUniform("uHeight", inputHeight.coerceAtLeast(1).toFloat())
        return Size(inputWidth, inputHeight)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        try {
            program.use()
            program.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            program.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e, presentationTimeUs)
        }
    }

    override fun release() {
        super.release()
        deleteProgram(program)
    }
}

private fun createProgram(vertex: String, fragment: String): GlProgram = try {
    GlProgram(vertex, fragment).apply {
        setBufferAttribute(
            "aFramePosition",
            GlUtil.getNormalizedCoordinateBounds(),
            GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE
        )
        val identity = GlUtil.create4x4IdentityMatrix()
        setFloatsUniform("uTransformationMatrix", identity)
        setFloatsUniform("uTexTransformationMatrix", identity)
    }
} catch (e: Exception) {
    throw VideoFrameProcessingException(e)
}

private fun deleteProgram(program: GlProgram) {
    try {
        program.delete()
    } catch (e: GlUtil.GlException) {
        throw VideoFrameProcessingException(e)
    }
}

private const val VERTEX_SHADER = """
    attribute vec4 aFramePosition;
    uniform mat4 uTransformationMatrix;
    uniform mat4 uTexTransformationMatrix;
    varying vec2 vTexSamplingCoord;
    void main() {
        gl_Position = uTransformationMatrix * aFramePosition;
        vec4 texCoord = vec4(aFramePosition.xy * 0.5 + 0.5, 0.0, 1.0);
        vTexSamplingCoord = (uTexTransformationMatrix * texCoord).xy;
    }
"""

private const val SHARP_FRAGMENT_SHADER = """
    precision mediump float;
    uniform sampler2D uTexSampler;
    uniform vec2 uTexelSize;
    varying vec2 vTexSamplingCoord;
    void main() {
        vec4 c = texture2D(uTexSampler, vTexSamplingCoord);
        vec3 n = texture2D(uTexSampler, vTexSamplingCoord + vec2(0.0, uTexelSize.y)).rgb;
        vec3 s = texture2D(uTexSampler, vTexSamplingCoord - vec2(0.0, uTexelSize.y)).rgb;
        vec3 e = texture2D(uTexSampler, vTexSamplingCoord + vec2(uTexelSize.x, 0.0)).rgb;
        vec3 w = texture2D(uTexSampler, vTexSamplingCoord - vec2(uTexelSize.x, 0.0)).rgb;
        vec3 detail = (4.0 * c.rgb - n - s - e - w) * 0.42;
        gl_FragColor = vec4(clamp(c.rgb + detail, 0.0, 1.0), c.a);
    }
"""

private const val CRT_FRAGMENT_SHADER = """
    precision mediump float;
    uniform sampler2D uTexSampler;
    uniform float uHeight;
    varying vec2 vTexSamplingCoord;
    void main() {
        vec4 c = texture2D(uTexSampler, vTexSamplingCoord);
        float scan = 0.88 + 0.12 * sin(vTexSamplingCoord.y * uHeight * 1.570796);
        vec2 centered = vTexSamplingCoord - vec2(0.5);
        float vignette = clamp(1.0 - dot(centered, centered) * 0.55, 0.65, 1.0);
        gl_FragColor = vec4(c.rgb * scan * vignette, c.a);
    }
"""
