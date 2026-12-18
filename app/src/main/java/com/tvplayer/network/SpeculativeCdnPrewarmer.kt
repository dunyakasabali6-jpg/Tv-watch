package com.tvplayer.network

import android.util.Log
import com.tvplayer.model.StreamSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Dns
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

class SpeculativeCdnPrewarmer(
    private val dns: Dns,
    client: OkHttpClient
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client = client.newBuilder()
        .connectTimeout(3, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(3, java.util.concurrent.TimeUnit.SECONDS)
        .callTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
        .build()
    private val semaphore = Semaphore(MAX_CONCURRENT_PREWARM)
    private val warmedAt = ConcurrentHashMap<String, Long>()
    private val inFlight = ConcurrentHashMap.newKeySet<String>()
    private val completed = AtomicInteger()

    @Volatile
    private var segments: List<String> = emptyList()

    @Volatile
    private var segmentIndexes: Map<String, Int> = emptyMap()

    val prewarmedCount: Int
        get() = completed.get()

    fun createInterceptor(source: StreamSource): Interceptor = Interceptor { chain ->
        val request = chain.request()
        val requestUrl = request.url.toString()
        val currentIndex = segmentIndexes[requestUrl]
        if (currentIndex != null) {
            val start = (currentIndex + 1).coerceAtMost(segments.size)
            val upcoming = segments.subList(start, (start + LOOKAHEAD).coerceAtMost(segments.size))
            upcoming.forEach { prewarm(it, source.userAgent) }
        }

        val response = chain.proceed(request)
        if (response.isSuccessful && currentIndex == null &&
            request.url.encodedPath.lowercase().let { it.endsWith(".m3u8") || it.contains("/q/") || it.contains("/sheila/") }
        ) {
            val text = runCatching { response.peekBody(MAX_PLAYLIST_BYTES).string() }
                .onFailure { Log.d(TAG, "Unable to inspect playlist for prewarming", it) }
                .getOrNull()
            if (text?.contains("#EXTINF") == true) updateSegments(text, requestUrl)
        }
        response
    }

    fun reset() {
        segments = emptyList()
        segmentIndexes = emptyMap()
        warmedAt.clear()
        completed.set(0)
    }

    private fun updateSegments(text: String, playlistUrl: String) {
        val base = runCatching { URI(playlistUrl) }.getOrNull() ?: return
        val parsed = text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .mapNotNull { line ->
                runCatching {
                    val uri = base.resolve(line)
                    uri.takeIf { it.scheme == "http" || it.scheme == "https" }?.toASCIIString()
                }.getOrNull()
            }
            .toList()
        if (parsed.isEmpty()) return
        segments = parsed
        segmentIndexes = parsed.withIndex().associate { it.value to it.index }
    }

    private fun prewarm(url: String, userAgent: String) {
        val uri = runCatching { URI(url) }.getOrNull() ?: return
        val host = uri.host?.takeIf { it.isNotBlank() } ?: return
        if (uri.scheme != "http" && uri.scheme != "https") return
        val now = System.currentTimeMillis()
        if (now - (warmedAt[host] ?: 0L) < HOST_COOLDOWN_MS || !inFlight.add(host)) return
        warmedAt[host] = now

        scope.launch {
            try {
                semaphore.withPermit {
                    runCatching { dns.lookup(host) }
                        .onFailure { Log.d(TAG, "DNS prewarm failed for $host", it) }
                    val request = Request.Builder()
                        .url(url)
                        .head()
                        .header("User-Agent", userAgent)
                        .build()
                    runCatching {
                        client.newCall(request).execute().use { completed.incrementAndGet() }
                    }.onFailure { Log.d(TAG, "Connection prewarm failed for $host", it) }
                }
            } finally {
                inFlight.remove(host)
            }
        }
    }

    private companion object {
        const val TAG = "CdnPrewarmer"
        const val LOOKAHEAD = 3
        const val MAX_CONCURRENT_PREWARM = 2
        const val MAX_PLAYLIST_BYTES = 256L * 1024L
        const val HOST_COOLDOWN_MS = 3 * 60 * 1000L
    }
}
