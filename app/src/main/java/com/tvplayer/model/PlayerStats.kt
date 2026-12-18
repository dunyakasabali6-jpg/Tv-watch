package com.tvplayer.model

data class PlayerStats(
    val videoCodec: String = "-",
    val width: Int = 0,
    val height: Int = 0,
    val fps: Float = 0f,
    val audioCodec: String = "-",
    val audioSampleRate: Int = 0,
    val audioChannels: Int = 0,
    val bitrateKbps: Int = 0,
    val bufferedAheadMs: Long = 0L,
    val droppedFrames: Int = 0,
    val activeCdnHost: String = "-",
    val lastSegmentLatencyMs: Long = 0L,
    val decoderName: String = "MediaCodec",
    val dnsModeLabel: String = DohMode.SYSTEM.label,
    val prewarmedHostsCount: Int = 0
)
