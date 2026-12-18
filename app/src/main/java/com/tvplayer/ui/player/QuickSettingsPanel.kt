package com.tvplayer.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.tvplayer.model.DohMode
import com.tvplayer.model.PlayerSettings

@Composable
fun QuickSettingsPanel(
    settings: PlayerSettings,
    onToggleAfr: (Boolean) -> Unit,
    onToggleTunneling: (Boolean) -> Unit,
    onToggleStats: (Boolean) -> Unit,
    onCycleDohMode: (DohMode) -> Unit,
    onToggleNightAudio: (Boolean) -> Unit,
    onToggleAmbientGlow: (Boolean) -> Unit,
    onCycleShader: () -> Unit,
    remoteControlUrl: String?,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier.width(390.dp).fillMaxHeight().verticalScroll(rememberScrollState())
        .background(Color(0xEE111622), RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp))
        .padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Player settings", style = MaterialTheme.typography.titleLarge)
        Button(onClick = { onToggleAfr(!settings.afrEnabled) }) { Text("Auto frame rate: ${if (settings.afrEnabled) "ON" else "OFF"}") }
        Button(onClick = { onCycleDohMode(DohMode.entries[(settings.dohMode.ordinal + 1) % DohMode.entries.size]) }) {
            Text("DNS: ${settings.dohMode.label}")
        }
        Button(onClick = { onToggleTunneling(!settings.tunnelingEnabled) }) {
            Text("Hardware tunneling: ${if (settings.tunnelingEnabled) "ON" else "OFF"}")
        }
        Button(onClick = { onToggleStats(!settings.showStats) }) { Text("Stats overlay: ${if (settings.showStats) "ON" else "OFF"}") }
        Button(onClick = { onToggleNightAudio(!settings.nightAudioMode) }) {
            Text("Night audio DSP: ${if (settings.nightAudioMode) "ON" else "OFF"}")
        }
        Button(onClick = { onToggleAmbientGlow(!settings.ambientGlowEnabled) }) {
            Text("CinemaScope glow: ${if (settings.ambientGlowEnabled) "ON" else "OFF"}")
        }
        Button(onClick = onCycleShader) { Text("Video shader: ${settings.shaderPreset.label}") }
        remoteControlUrl?.let { Text("Web remote: ${it.substringBefore('?')}") }
        Button(onClick = onClose) { Text("Close") }
    }
}
