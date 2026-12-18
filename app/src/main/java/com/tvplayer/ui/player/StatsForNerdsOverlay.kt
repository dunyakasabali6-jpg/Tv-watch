package com.tvplayer.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.tvplayer.model.PlayerStats
import java.util.Locale

@Composable
fun StatsForNerdsOverlay(stats: PlayerStats, modifier: Modifier = Modifier) {
    Column(modifier.background(Color(0xCC0B0E14), RoundedCornerShape(10.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text("STATS FOR NERDS", color = Color(0xFF38BDF8), fontSize = 11.sp,
            fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
        StatLine("Video", "${stats.width}x${stats.height} @ ${String.format(Locale.US, "%.3f", stats.fps)} fps (${stats.videoCodec})")
        StatLine("Audio", "${stats.audioCodec} • ${stats.audioSampleRate} Hz • ${stats.audioChannels}ch")
        StatLine("Decoder", stats.decoderName)
        StatLine("Bitrate / Drop", "${stats.bitrateKbps} kbps • ${stats.droppedFrames} dropped")
        StatLine("Buffer", "${String.format(Locale.US, "%.1f", stats.bufferedAheadMs / 1000f)} sec")
        StatLine("CDN", "${stats.activeCdnHost} (${stats.lastSegmentLatencyMs} ms)")
        StatLine("DNS", stats.dnsModeLabel)
        StatLine("CDN prewarm", stats.prewarmedHostsCount.toString())
    }
}

@Composable
private fun StatLine(label: String, value: String) {
    Text("$label: $value", color = Color(0xFFE2E8F0), fontSize = 12.sp, fontFamily = FontFamily.Monospace)
}
