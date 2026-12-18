package com.tvplayer.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.SURFACE_TYPE_SURFACE_VIEW
import com.tvplayer.model.StreamSource
import com.tvplayer.player.PlayerController
import kotlinx.coroutines.delay

@Composable
fun TvPlayerScreen(
    source: StreamSource,
    controller: PlayerController,
    remoteControlUrl: String?,
    onReResolve: () -> Unit,
    onExitPlayer: () -> Unit
) {
    val player by controller.playerFlow.collectAsStateWithLifecycle()
    val snapshot by controller.uiSnapshot.collectAsStateWithLifecycle()
    val stats by controller.stats.collectAsStateWithLifecycle()
    val settings by controller.settingsFlow.collectAsStateWithLifecycle()
    var showOsd by remember { mutableStateOf(true) }
    var showSettings by remember { mutableStateOf(false) }
    var interactionTick by remember { mutableLongStateOf(0L) }
    var seekBadge by remember { mutableStateOf<String?>(null) }
    var seekTick by remember { mutableLongStateOf(0L) }
    val rootFocus = remember { FocusRequester() }

    LaunchedEffect(source) {
        controller.startPlayback(source)
        showOsd = true
        interactionTick++
    }
    DisposableEffect(Unit) { onDispose { controller.clearVideoSurface() } }
    LaunchedEffect(showOsd, showSettings, snapshot.isPlaying, interactionTick) {
        if (showOsd && !showSettings && snapshot.isPlaying) {
            delay(4_500L)
            showOsd = false
        }
    }
    LaunchedEffect(seekTick) {
        if (seekBadge != null) { delay(1_100L); seekBadge = null }
    }
    LaunchedEffect(showOsd, showSettings) {
        if (!showOsd && !showSettings) runCatching { rootFocus.requestFocus() }
    }

    BackHandler {
        when {
            showSettings -> { showSettings = false; interactionTick++ }
            showOsd -> showOsd = false
            else -> onExitPlayer()
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black).focusRequester(rootFocus).focusable(enabled = !showOsd && !showSettings)
        .onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown || showSettings) return@onPreviewKeyEvent false
            val repeat = event.nativeKeyEvent.repeatCount > 0
            if (repeat && (event.key == Key.MediaPlayPause ||
                    event.key == Key.DirectionCenter || event.key == Key.Enter)
            ) {
                return@onPreviewKeyEvent true
            }
            val step = if (repeat) 30_000L else 10_000L
            when (event.key) {
                Key.MediaPlayPause -> {
                    if (!repeat) {
                        controller.togglePlayPause()
                        showOsd = true
                        interactionTick++
                    }
                    true
                }
                Key.MediaFastForward, Key.DirectionRight -> {
                    if (!showOsd || event.key == Key.MediaFastForward) {
                        controller.seekBy(step); seekBadge = "+${step / 1000}s"; seekTick++; interactionTick++; true
                    } else { interactionTick++; false }
                }
                Key.MediaRewind, Key.DirectionLeft -> {
                    if (!showOsd || event.key == Key.MediaRewind) {
                        controller.seekBy(-step); seekBadge = "−${step / 1000}s"; seekTick++; interactionTick++; true
                    } else { interactionTick++; false }
                }
                Key.DirectionCenter, Key.Enter -> {
                    if (!showOsd) {
                        if (!repeat) {
                            controller.togglePlayPause()
                            showOsd = true
                            interactionTick++
                        }
                        true
                    } else {
                        if (!repeat) interactionTick++
                        false
                    }
                }
                Key.DirectionUp, Key.DirectionDown, Key.Menu -> {
                    if (!showOsd) { showOsd = true; interactionTick++; true } else { interactionTick++; false }
                }
                else -> false
            }
        }) {
        ContentFrame(player = player, modifier = Modifier.fillMaxSize(), surfaceType = SURFACE_TYPE_SURFACE_VIEW,
            contentScale = ContentScale.Fit, keepContentOnReset = false,
            shutter = { Box(Modifier.fillMaxSize().background(Color.Black)) })

        AmbientCinemaGlowOverlay(
            enabled = settings.ambientGlowEnabled && !showOsd && !showSettings,
            isPlaying = snapshot.isPlaying
        )

        PlayerOsdOverlay(
            player = player, title = source.title, snapshot = snapshot, visible = showOsd && !showSettings,
            seekBadgeText = seekBadge,
            onTogglePlayPause = controller::togglePlayPause,
            onSeekBack = { controller.seekBy(-10_000L); seekBadge = "−10s"; seekTick++ },
            onSeekForward = { controller.seekBy(10_000L); seekBadge = "+10s"; seekTick++ },
            onOpenSettings = { showSettings = true },
            onToggleStats = { controller.setShowStats(!settings.showStats) },
            onRetry = controller::retryPlayback,
            onReResolve = onReResolve,
            onUserInteract = { interactionTick++ }
        )
        if (settings.showStats) StatsForNerdsOverlay(stats, Modifier.align(Alignment.TopStart).padding(start = 32.dp, top = 70.dp))
        if (showSettings) QuickSettingsPanel(
            settings = settings,
            onToggleAfr = controller::setAfrEnabled,
            onToggleTunneling = controller::setTunnelingEnabled,
            onToggleStats = controller::setShowStats,
            onCycleDohMode = controller::setDohMode,
            onToggleNightAudio = controller::setNightAudioMode,
            onToggleAmbientGlow = controller::setAmbientGlowEnabled,
            onCycleShader = {
                val presets = com.tvplayer.model.VideoShaderPreset.entries
                controller.cycleShaderPreset(presets[(settings.shaderPreset.ordinal + 1) % presets.size])
            },
            remoteControlUrl = remoteControlUrl,
            onClose = { showSettings = false; interactionTick++ },
            modifier = Modifier.align(Alignment.CenterEnd)
        )
    }
}
