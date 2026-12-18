package com.tvplayer.ui

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tvplayer.TvPlayerApp
import com.tvplayer.model.ResolveState
import com.tvplayer.player.PlayerController
import com.tvplayer.remote.RemoteControlServer
import com.tvplayer.ui.launch.LaunchScreen
import com.tvplayer.ui.player.TvPlayerScreen
import com.tvplayer.ui.theme.TvNativePlayerTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private lateinit var playerController: PlayerController
    private lateinit var remoteServer: RemoteControlServer
    private var resolveJob: Job? = null
    private var initialInputUrl by mutableStateOf("")
    private var resolveState by mutableStateOf<ResolveState>(ResolveState.Idle)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableImmersiveTvFullscreen()
        val container = (application as TvPlayerApp).container
        playerController = container.createPlayerController()
        remoteServer = RemoteControlServer(
            controller = playerController,
            onPlayUrl = { url ->
                initialInputUrl = url
                playerController.release()
                startResolve(url)
            },
            onReResolve = {
                (resolveState as? ResolveState.Ready)?.source?.inputUrl?.let { url ->
                    playerController.release()
                    startResolve(url)
                }
            },
            currentTitle = {
                (resolveState as? ResolveState.Ready)?.source?.title ?: "Waiting"
            }
        ).also { it.start() }
        extractUrlFromIntent(intent)?.let { incoming ->
            initialInputUrl = incoming
            startResolve(incoming)
        }
        setContent {
            TvNativePlayerTheme {
                val remoteControlUrl by remoteServer.serverUrl.collectAsStateWithLifecycle()
                val activeState = resolveState
                val isPlayingScreen = activeState is ResolveState.Ready
                DisposableEffect(isPlayingScreen) {
                    if (isPlayingScreen) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
                }
                if (activeState is ResolveState.Ready) {
                    TvPlayerScreen(
                        source = activeState.source,
                        controller = playerController,
                        remoteControlUrl = remoteControlUrl,
                        onReResolve = {
                            val target = activeState.source.inputUrl
                            playerController.release()
                            startResolve(target)
                        },
                        onExitPlayer = {
                            playerController.release()
                            resolveState = ResolveState.Idle
                        }
                    )
                } else {
                    LaunchScreen(
                        initialUrl = initialInputUrl,
                        resolveState = activeState,
                        onPlayUrl = { value -> initialInputUrl = value; startResolve(value) },
                        onClearError = { resolveState = ResolveState.Idle },
                        remoteControlUrl = remoteControlUrl
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractUrlFromIntent(intent)?.let { incoming ->
            initialInputUrl = incoming
            playerController.release()
            startResolve(incoming)
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) playerController.pause()
    }

    override fun onDestroy() {
        resolveJob?.cancel()
        if (::remoteServer.isInitialized) remoteServer.stop()
        if (::playerController.isInitialized) playerController.release()
        super.onDestroy()
    }

    private fun startResolve(url: String) {
        resolveJob?.cancel()
        val resolver = (application as TvPlayerApp).container.streamResolver
        resolveJob = lifecycleScope.launch {
            resolveState = ResolveState.Resolving("Starting resolver…")
            val result = resolver.resolve(url) { step ->
                runOnUiThread { resolveState = ResolveState.Resolving(step) }
            }
            resolveState = result
        }
    }

    private fun extractUrlFromIntent(intent: Intent?): String? {
        if (intent == null) return null
        intent.dataString?.takeIf { it.startsWith("http", true) }?.let { return it }
        listOf("url", "stream_url", Intent.EXTRA_TEXT).forEach { key ->
            val value = intent.getStringExtra(key)?.trim()
            if (!value.isNullOrBlank() && value.startsWith("http", true)) return value
        }
        return null
    }

    private fun enableImmersiveTvFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }
}
