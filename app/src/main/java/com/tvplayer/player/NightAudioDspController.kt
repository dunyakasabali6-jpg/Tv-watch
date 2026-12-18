package com.tvplayer.player

import android.media.audiofx.DynamicsProcessing
import android.os.Build
import android.util.Log

class NightAudioDspController {
    private var effect: DynamicsProcessing? = null
    private var sessionId = 0
    private var enabled = false

    fun attachOrUpdate(audioSessionId: Int, shouldEnable: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P || audioSessionId <= 0) return
        if (sessionId == audioSessionId && effect != null) {
            if (enabled != shouldEnable) runCatching { effect?.enabled = shouldEnable }
            enabled = shouldEnable
            return
        }
        release()
        sessionId = audioSessionId
        if (!shouldEnable) return

        runCatching {
            val config = DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_TIME_RESOLUTION,
                2,
                false, 0,
                true, 3,
                true, 3,
                true
            ).build()
            val mbc = DynamicsProcessing.Mbc(true, true, 3).apply {
                setBand(0, DynamicsProcessing.MbcBand(true, 250f, 8f, 120f, 4.5f, -24f, 6f, -90f, 1f, -2f, 0f))
                setBand(1, DynamicsProcessing.MbcBand(true, 4_000f, 10f, 150f, 2.5f, -28f, 6f, -90f, 1f, 4f, 3.5f))
                setBand(2, DynamicsProcessing.MbcBand(true, 20_000f, 5f, 100f, 3.5f, -22f, 4f, -90f, 1f, 0f, 0.5f))
            }
            val postEq = DynamicsProcessing.Eq(true, true, 3).apply {
                setBand(0, DynamicsProcessing.EqBand(true, 200f, -3f))
                setBand(1, DynamicsProcessing.EqBand(true, 3_500f, 3.5f))
                setBand(2, DynamicsProcessing.EqBand(true, 20_000f, -1f))
            }
            val limiter = DynamicsProcessing.Limiter(true, true, 0, 2f, 60f, 10f, -1.5f, 0f)
            config.setMbcAllChannelsTo(mbc)
            config.setPostEqAllChannelsTo(postEq)
            config.setLimiterAllChannelsTo(limiter)
            DynamicsProcessing(0, audioSessionId, config).also {
                it.enabled = true
                effect = it
                enabled = true
            }
        }.onFailure {
            Log.w(TAG, "Night audio DSP is unavailable for session $audioSessionId", it)
            release()
        }
    }

    fun release() {
        runCatching {
            effect?.enabled = false
            effect?.release()
        }
        effect = null
        sessionId = 0
        enabled = false
    }

    private companion object {
        const val TAG = "NightAudioDsp"
    }
}
