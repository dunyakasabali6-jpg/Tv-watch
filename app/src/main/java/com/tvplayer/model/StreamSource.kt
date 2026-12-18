package com.tvplayer.model

import androidx.media3.common.MimeTypes

data class StreamSource(
    val inputUrl: String,
    val streamUrl: String,
    val referer: String,
    val userAgent: String,
    val headers: Map<String, String> = emptyMap(),
    val mimeType: String = MimeTypes.APPLICATION_M3U8,
    val title: String = "Native Stream"
)
