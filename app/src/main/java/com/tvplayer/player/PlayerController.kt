package com.tvplayer.player

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.hls.DefaultHlsExtractorFactory
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.hls.playlist.DefaultHlsPlaylistParserFactory
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParserFactory
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.ParsingLoadable
import androidx.media3.session.MediaSession
import com.tvplayer.model.DohMode
import com.tvplayer.model.PlayerSettings
import com.tvplayer.model.PlayerStats
import com.tvplayer.model.SettingsStore
import com.tvplayer.model.StreamSource
import com.tvplayer.model.VideoShaderPreset
import com.tvplayer.network.NetworkModule
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.InputStream
import java.io.PushbackInputStream
import java.util.concurrent.atomic.AtomicLong

 data class PlaybackUiSnapshot(
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = true,
    val hasEnded: Boolean = false,
    val durationMs: Long = 0L,
    val errorMessage: String? = null
)

class PlayerController(
    private val context: Context,
    private val networkModule: NetworkModule,
    private val settingsStore: SettingsStore
) {
    private companion object {
        // IDs are unique across every PlayerController instance in this app process.
        private val sessionSeq = AtomicLong(0L)
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var exoPlayer: ExoPlayer? = null
    private var mediaSession: MediaSession? = null
    private var trackSelector: DefaultTrackSelector? = null
    private var currentSource: StreamSource? = null
    private val nightDsp = NightAudioDspController()

    private val _playerFlow = MutableStateFlow<ExoPlayer?>(null)
    val playerFlow: StateFlow<ExoPlayer?> = _playerFlow.asStateFlow()
    val settingsFlow: StateFlow<PlayerSettings> = settingsStore.settings
    private val _uiSnapshot = MutableStateFlow(PlaybackUiSnapshot())
    val uiSnapshot: StateFlow<PlaybackUiSnapshot> = _uiSnapshot.asStateFlow()
    private val _stats = MutableStateFlow(PlayerStats(dnsModeLabel = settingsStore.current.dohMode.label))
    val stats: StateFlow<PlayerStats> = _stats.asStateFlow()

    private val statsRunnable = object : Runnable {
        override fun run() {
            val player = exoPlayer
            if (player != null) {
                val video = player.videoFormat
                val audio = player.audioFormat
                _stats.update { it.copy(
                    videoCodec = video?.codecs ?: video?.sampleMimeType ?: it.videoCodec,
                    width = video?.width?.takeIf { v -> v > 0 } ?: it.width,
                    height = video?.height?.takeIf { v -> v > 0 } ?: it.height,
                    fps = video?.frameRate?.takeIf { v -> v > 0f } ?: it.fps,
                    audioCodec = audio?.codecs ?: audio?.sampleMimeType ?: it.audioCodec,
                    audioSampleRate = audio?.sampleRate?.takeIf { v -> v > 0 } ?: it.audioSampleRate,
                    audioChannels = audio?.channelCount?.takeIf { v -> v > 0 } ?: it.audioChannels,
                    bitrateKbps = video?.bitrate?.takeIf { v -> v > 0 }?.div(1000) ?: it.bitrateKbps,
                    bufferedAheadMs = (player.bufferedPosition - player.currentPosition).coerceAtLeast(0L),
                    droppedFrames = player.videoDecoderCounters?.droppedBufferCount ?: it.droppedFrames,
                    dnsModeLabel = settingsStore.current.dohMode.label,
                    prewarmedHostsCount = networkModule.prewarmer.prewarmedCount
                ) }
                mainHandler.postDelayed(this, 1_000L)
            }
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
            _uiSnapshot.update { it.copy(
                isPlaying = player.isPlaying,
                isBuffering = player.playbackState == Player.STATE_BUFFERING,
                hasEnded = player.playbackState == Player.STATE_ENDED,
                durationMs = duration,
                errorMessage = if (player.playerError == null) null else it.errorMessage
            ) }
        }

        override fun onPlayerError(error: PlaybackException) {
            _uiSnapshot.update { it.copy(
                isPlaying = false,
                isBuffering = false,
                errorMessage = "${error.errorCodeName}: ${error.cause?.localizedMessage ?: error.localizedMessage ?: "Playback error"}"
            ) }
        }
    }

    private val analyticsListener = object : AnalyticsListener {
        override fun onLoadCompleted(eventTime: AnalyticsListener.EventTime, loadEventInfo: LoadEventInfo, mediaLoadData: MediaLoadData) {
            val host = loadEventInfo.uri.host ?: return
            if (mediaLoadData.dataType == C.DATA_TYPE_MEDIA) {
                _stats.update { it.copy(activeCdnHost = host, lastSegmentLatencyMs = loadEventInfo.loadDurationMs) }
            }
        }

        override fun onVideoDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String,
            initializedTimestampMs: Long, initializationDurationMs: Long) {
            _stats.update { it.copy(decoderName = decoderName) }
        }

        override fun onVideoInputFormatChanged(eventTime: AnalyticsListener.EventTime, format: Format,
            decoderReuseEvaluation: DecoderReuseEvaluation?) {
            _stats.update { it.copy(
                videoCodec = format.codecs ?: format.sampleMimeType ?: it.videoCodec,
                width = format.width.takeIf { v -> v > 0 } ?: it.width,
                height = format.height.takeIf { v -> v > 0 } ?: it.height,
                fps = format.frameRate.takeIf { v -> v > 0f } ?: it.fps,
                bitrateKbps = format.bitrate.takeIf { v -> v > 0 }?.div(1000) ?: it.bitrateKbps
            ) }
        }

        override fun onDroppedVideoFrames(eventTime: AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) {
            val total = exoPlayer?.videoDecoderCounters?.droppedBufferCount ?: return
            _stats.update { it.copy(droppedFrames = total) }
        }

        override fun onAudioSessionIdChanged(eventTime: AnalyticsListener.EventTime, audioSessionId: Int) {
            nightDsp.attachOrUpdate(audioSessionId, settingsStore.current.nightAudioMode)
        }
    }

    fun startPlayback(source: StreamSource, resumePositionMs: Long = 0L) {
        currentSource = source
        releaseInternal(keepUiReset = false)
        networkModule.prewarmer.reset()
        val settings = settingsStore.current
        val selector = DefaultTrackSelector(context).apply {
            setParameters(buildUponParameters()
                .setTunnelingEnabled(settings.tunnelingEnabled)
                .setAllowVideoMixedMimeTypeAdaptiveness(true)
                .build())
        }
        trackSelector = selector
        val renderers = DefaultRenderersFactory(context)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)
            .setEnableDecoderFallback(true)
            .forceEnableMediaCodecAsynchronousQueueing()
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(15_000, 50_000, 1_500, 3_000)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()
        val frameRateStrategy = if (settings.afrEnabled) C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS
            else C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF
        val player = ExoPlayer.Builder(context, renderers)
            .setTrackSelector(selector)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setVideoChangeFrameRateStrategy(frameRateStrategy)
            .build()
        player.addListener(playerListener)
        player.addAnalyticsListener(analyticsListener)

        val dataSourceFactory = OkHttpDataSource.Factory(networkModule.createPlayerHttpClient(source))
            .setUserAgent(source.userAgent)
            .setDefaultRequestProperties(buildMap {
                if (source.referer.isNotBlank()) put("Referer", source.referer)
                putAll(source.headers)
            })
        val mime = source.mimeType.ifBlank { MimeTypes.APPLICATION_M3U8 }
        val item = MediaItem.Builder()
            .setUri(source.streamUrl)
            .setMimeType(mime)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(source.title).build())
            .build()
        val effects = VideoShaderEffects.build(settings.shaderPreset)
        if (effects.isNotEmpty()) player.setVideoEffects(effects)
        val mediaSource = if (mime == MimeTypes.APPLICATION_M3U8) {
            HlsMediaSource.Factory(dataSourceFactory)
                .setPlaylistParserFactory(BomSafeHlsPlaylistParserFactory())
                .setExtractorFactory(DefaultHlsExtractorFactory(0, false))
                .setLoadErrorHandlingPolicy(TvLoadErrorHandlingPolicy())
                .setAllowChunklessPreparation(true)
                .createMediaSource(item)
        } else {
            ProgressiveMediaSource.Factory(dataSourceFactory)
                .setLoadErrorHandlingPolicy(TvLoadErrorHandlingPolicy())
                .createMediaSource(item)
        }

        exoPlayer = player
        mediaSession = MediaSession.Builder(context, player)
            .setId("tv_native_player_${sessionSeq.incrementAndGet()}")
            .build()
        _playerFlow.value = player
        _uiSnapshot.value = PlaybackUiSnapshot(isBuffering = true)
        _stats.value = PlayerStats(dnsModeLabel = settings.dohMode.label)
        player.setMediaSource(mediaSource)
        if (resumePositionMs > 0L) player.seekTo(resumePositionMs)
        player.playWhenReady = true
        player.prepare()
        nightDsp.attachOrUpdate(player.audioSessionId, settings.nightAudioMode)
        mainHandler.removeCallbacks(statsRunnable)
        mainHandler.post(statsRunnable)
    }

    fun retryPlayback() {
        val source = currentSource ?: return
        val position = exoPlayer?.currentPosition?.coerceAtLeast(0L) ?: 0L
        startPlayback(source, position)
    }

    fun pause() { exoPlayer?.pause() }

    fun togglePlayPause() {
        val player = exoPlayer ?: return
        if (player.playbackState == Player.STATE_ENDED) {
            player.seekTo(0L)
            player.play()
        } else if (player.isPlaying) player.pause() else player.play()
    }

    fun seekBy(deltaMs: Long) {
        val player = exoPlayer ?: return
        val duration = player.duration
        val proposed = player.currentPosition + deltaMs
        val target = if (duration != C.TIME_UNSET && duration > 0L) proposed.coerceIn(0L, duration)
            else proposed.coerceAtLeast(0L)
        player.seekTo(target)
    }

    fun setAfrEnabled(enabled: Boolean) {
        settingsStore.setAfrEnabled(enabled)
        exoPlayer?.setVideoChangeFrameRateStrategy(if (enabled) C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS
            else C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF)
    }

    fun setTunnelingEnabled(enabled: Boolean) {
        settingsStore.setTunnelingEnabled(enabled)
        val selector = trackSelector ?: return
        selector.setParameters(selector.buildUponParameters().setTunnelingEnabled(enabled).build())
    }

    fun setDohMode(mode: DohMode) {
        if (settingsStore.current.dohMode == mode) return
        settingsStore.setDohMode(mode)
        networkModule.clearDnsCache()
        _stats.update { it.copy(dnsModeLabel = mode.label) }
        val source = currentSource ?: return
        val position = exoPlayer?.currentPosition?.coerceAtLeast(0L) ?: 0L
        startPlayback(source, position)
    }

    fun setShowStats(show: Boolean) = settingsStore.setShowStats(show)
    fun setAmbientGlowEnabled(enabled: Boolean) = settingsStore.setAmbientGlowEnabled(enabled)

    fun setNightAudioMode(enabled: Boolean) {
        settingsStore.setNightAudioMode(enabled)
        val sessionId = exoPlayer?.audioSessionId ?: return
        nightDsp.attachOrUpdate(sessionId, enabled)
    }

    fun cycleShaderPreset(preset: VideoShaderPreset) {
        if (settingsStore.current.shaderPreset == preset) return
        settingsStore.setShaderPreset(preset)
        val source = currentSource ?: return
        val position = exoPlayer?.currentPosition?.coerceAtLeast(0L) ?: 0L
        startPlayback(source, position)
    }

    fun currentSettings(): PlayerSettings = settingsStore.current
    fun clearVideoSurface() { exoPlayer?.clearVideoSurface() }
    fun release() = releaseInternal(keepUiReset = true)

    private fun releaseInternal(keepUiReset: Boolean) {
        mainHandler.removeCallbacks(statsRunnable)
        nightDsp.release()
        mediaSession?.release()
        mediaSession = null
        exoPlayer?.let { player ->
            player.removeListener(playerListener)
            player.removeAnalyticsListener(analyticsListener)
            player.clearVideoSurface()
            player.release()
        }
        exoPlayer = null
        trackSelector = null
        _playerFlow.value = null
        if (keepUiReset) _uiSnapshot.value = PlaybackUiSnapshot()
    }
}


/** Normalizes non-standard leading BOM/ASCII whitespace before Media3 parses an HLS playlist. */
private class BomSafeHlsPlaylistParserFactory : HlsPlaylistParserFactory {
    private val delegate = DefaultHlsPlaylistParserFactory()

    override fun createPlaylistParser(): ParsingLoadable.Parser<HlsPlaylist> =
        wrap(delegate.createPlaylistParser())

    override fun createPlaylistParser(
        multivariantPlaylist: HlsMultivariantPlaylist,
        previousMediaPlaylist: HlsMediaPlaylist?
    ): ParsingLoadable.Parser<HlsPlaylist> =
        wrap(delegate.createPlaylistParser(multivariantPlaylist, previousMediaPlaylist))

    private fun wrap(
        parser: ParsingLoadable.Parser<HlsPlaylist>
    ): ParsingLoadable.Parser<HlsPlaylist> =
        ParsingLoadable.Parser { uri: Uri, inputStream: InputStream ->
            parser.parse(uri, stripLeadingBomAndWhitespace(inputStream))
        }

    private fun stripLeadingBomAndWhitespace(input: InputStream): InputStream {
        val stream = PushbackInputStream(input, 3)
        skipLeadingAsciiWhitespace(stream)

        val first = stream.read()
        if (first == UTF8_BOM_FIRST_BYTE) {
            val second = stream.read()
            val third = stream.read()
            if (second == UTF8_BOM_SECOND_BYTE && third == UTF8_BOM_THIRD_BYTE) {
                skipLeadingAsciiWhitespace(stream)
            } else {
                if (third != -1) stream.unread(third)
                if (second != -1) stream.unread(second)
                stream.unread(first)
            }
        } else if (first != -1) {
            stream.unread(first)
        }
        return stream
    }

    private fun skipLeadingAsciiWhitespace(stream: PushbackInputStream) {
        var skipped = 0
        while (skipped < MAX_LEADING_WHITESPACE_BYTES) {
            val next = stream.read()
            if (next == -1) return
            if (next == SPACE || next == TAB || next == CR || next == LF) {
                skipped++
            } else {
                stream.unread(next)
                return
            }
        }
    }

    private companion object {
        const val MAX_LEADING_WHITESPACE_BYTES = 64
        const val SPACE = 0x20
        const val TAB = 0x09
        const val CR = 0x0D
        const val LF = 0x0A
        const val UTF8_BOM_FIRST_BYTE = 0xEF
        const val UTF8_BOM_SECOND_BYTE = 0xBB
        const val UTF8_BOM_THIRD_BYTE = 0xBF
    }
}
