package com.tvplayer.ui.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.ui.compose.state.rememberProgressStateWithTickInterval
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import com.tvplayer.player.PlaybackUiSnapshot
import java.util.Locale

@Composable
fun PlayerOsdOverlay(
    player: Player?, title: String, snapshot: PlaybackUiSnapshot, visible: Boolean,
    seekBadgeText: String?, onTogglePlayPause: () -> Unit, onSeekBack: () -> Unit,
    onSeekForward: () -> Unit, onOpenSettings: () -> Unit, onToggleStats: () -> Unit,
    onRetry: () -> Unit, onReResolve: () -> Unit, onUserInteract: () -> Unit
) {
    val focusRequester = remember { FocusRequester() }
    val retryButtonFocus = remember { FocusRequester() }
    LaunchedEffect(visible, snapshot.errorMessage) {
        if (snapshot.errorMessage != null) {
            runCatching { retryButtonFocus.requestFocus() }
        } else if (visible) {
            runCatching { focusRequester.requestFocus() }
        }
    }
    Box(Modifier.fillMaxSize()) {
        if (snapshot.isBuffering && snapshot.errorMessage == null) {
            Text("Loading…", color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.align(Alignment.Center).background(Color(0xAA0B0E14), RoundedCornerShape(12.dp)).padding(18.dp))
        }
        if (!seekBadgeText.isNullOrBlank()) Text(seekBadgeText, color = Color.White,
            modifier = Modifier.align(Alignment.Center).background(Color(0xCC0B0E14), RoundedCornerShape(12.dp)).padding(20.dp))
        if (snapshot.errorMessage != null) {
            Column(Modifier.fillMaxSize().background(Color(0xD90B0E14)),
                verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Playback error", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.error)
                Text(snapshot.errorMessage, color = Color(0xFFFCA5A5), modifier = Modifier.padding(18.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = onRetry, modifier = Modifier.focusRequester(retryButtonFocus)) { Text("Retry") }
                    OutlinedButton(onClick = onReResolve) { Text("Resolve again") }
                }
            }
            return@Box
        }
        AnimatedVisibility(visible = visible, enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.fillMaxSize()) {
                Text(title, color = Color.White, style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.align(Alignment.TopStart).fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent)))
                        .padding(horizontal = 44.dp, vertical = 26.dp))
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE607090D))))
                    .padding(horizontal = 44.dp, vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (player != null) ProgressTimelineBar(player, snapshot.durationMs)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(onClick = { onUserInteract(); onSeekBack() }) { Text("−10s") }
                            Button(onClick = { onUserInteract(); onTogglePlayPause() }, modifier = Modifier.focusRequester(focusRequester)) {
                                Text(if (snapshot.isPlaying) "Pause" else "Play")
                            }
                            OutlinedButton(onClick = { onUserInteract(); onSeekForward() }) { Text("+10s") }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { onUserInteract(); onToggleStats() }) { Text("Stats") }
                            OutlinedButton(onClick = { onUserInteract(); onReResolve() }) { Text("Resolve") }
                            OutlinedButton(onClick = { onUserInteract(); onOpenSettings() }) { Text("Settings") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProgressTimelineBar(player: Player, durationMs: Long) {
    val progress = rememberProgressStateWithTickInterval(player = player, tickIntervalMs = 1_000L)
    val current = progress.currentPositionMs.coerceAtLeast(0L)
    val buffered = progress.bufferedPositionMs.coerceAtLeast(0L)
    val duration = (durationMs.takeIf { it > 0L } ?: progress.durationMs).coerceAtLeast(1L)
    val played = (current.toFloat() / duration).coerceIn(0f, 1f)
    val loaded = (buffered.toFloat() / duration).coerceIn(0f, 1f)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.fillMaxWidth().height(6.dp).background(Color(0x44FFFFFF), RoundedCornerShape(3.dp))) {
            Box(Modifier.fillMaxWidth(loaded).height(6.dp).background(Color(0x6694A3B8)))
            Box(Modifier.fillMaxWidth(played).height(6.dp).background(MaterialTheme.colorScheme.primary))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(formatDuration(current), color = Color.White)
            Text(if (durationMs > 0L) formatDuration(duration) else "--:--", color = Color(0xFF94A3B8))
        }
    }
}

private fun formatDuration(ms: Long): String {
    val seconds = (ms / 1000L).coerceAtLeast(0L)
    val hours = seconds / 3600L
    val minutes = seconds % 3600L / 60L
    val remainder = seconds % 60L
    return if (hours > 0) String.format(Locale.US, "%d:%02d:%02d", hours, minutes, remainder)
    else String.format(Locale.US, "%02d:%02d", minutes, remainder)
}
