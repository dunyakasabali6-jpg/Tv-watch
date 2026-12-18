package com.tvplayer.resolver

import androidx.media3.common.MimeTypes
import com.tvplayer.model.ResolveState
import com.tvplayer.model.StreamSource
import com.tvplayer.network.NetworkModule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URI

class DiziboxStreamResolver(private val networkModule: NetworkModule) {
    private data class HttpTextResponse(
        val code: Int,
        val body: String,
        val finalUrl: String,
        val contentType: String
    )

    /** Cookie storage scoped to one resolve() call; never shared with playback or disk. */
    private class EphemeralCookieJar : CookieJar {
        private val store = mutableListOf<Cookie>()

        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            val now = System.currentTimeMillis()
            synchronized(store) {
                store.removeAll { existing ->
                    existing.expiresAt < now || cookies.any { replacement ->
                        replacement.name == existing.name &&
                            replacement.domain == existing.domain &&
                            replacement.path == existing.path
                    }
                }
                store.addAll(cookies.filter { it.expiresAt >= now })
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> = synchronized(store) {
            val now = System.currentTimeMillis()
            store.removeAll { it.expiresAt < now }
            store.filter { it.matches(url) }
        }
    }

    suspend fun resolve(rawInputUrl: String, onStep: (String) -> Unit): ResolveState = withContext(Dispatchers.IO) {
        val inputUrl = rawInputUrl.trim()
        if (!inputUrl.startsWith("http://", true) && !inputUrl.startsWith("https://", true)) {
            return@withContext ResolveState.Error(inputUrl, "Invalid URL", "Enter a URL beginning with http:// or https://.")
        }

        // A fresh, memory-only session jar keeps any short-lived cookies across layers 1–3.
        // The player uses a separate client and never receives these resolver cookies.
        val sessionClient = networkModule.resolverClient.newBuilder()
            .cookieJar(EphemeralCookieJar())
            .cache(null)
            .build()
        val ua = NetworkModule.DEFAULT_USER_AGENT

        try {
            if (isDirectStreamUrl(inputUrl)) {
                onStep("Checking direct media URL…")
                val path = urlPath(inputUrl).lowercase()
                val mime = when {
                    path.endsWith(".mp4") || path.endsWith(".m4v") -> MimeTypes.VIDEO_MP4
                    path.endsWith(".mkv") -> MimeTypes.VIDEO_MATROSKA
                    else -> MimeTypes.APPLICATION_M3U8
                }
                val referer = inferRefererForDirectStream(inputUrl)
                if (mime == MimeTypes.APPLICATION_M3U8 && inputUrl.contains("/embed/sheila/", true)) {
                    if (!probeMasterPlaylist(sessionClient, inputUrl, referer, ua)) {
                        return@withContext ResolveState.Error(inputUrl, "Stream not verified", "The URL did not return a valid HLS playlist.")
                    }
                }
                return@withContext ResolveState.Ready(
                    StreamSource(inputUrl, inputUrl, referer, ua, mimeType = mime, title = "Direct stream")
                )
            }

            if (inputUrl.contains("/embed/", true)) {
                onStep("Resolving embedded page…")
                return@withContext resolveFromLayer3(sessionClient, inputUrl, inputUrl, inputUrl, "Embedded stream", ua)
            }
            if (inputUrl.contains("king.php", true)) {
                onStep("Resolving wrapper page…")
                return@withContext resolveFromLayer2(sessionClient, inputUrl, inputUrl, inputUrl, "Stream", ua)
            }

            onStep("Downloading media page…")
            val layer1 = fetchText(sessionClient, inputUrl, null, ua)
            if (isCloudflareBlocked(layer1)) {
                return@withContext ResolveState.Error(
                    inputUrl,
                    "Access challenge",
                    "The page returned an anti-bot challenge. This app does not attempt to bypass it.",
                    true
                )
            }
            if (layer1.code !in 200..299) {
                return@withContext ResolveState.Error(inputUrl, "Page request failed (${layer1.code})", "Could not load ${layer1.finalUrl}")
            }
            val title = HtmlLinkExtractor.extractTitle(layer1.body)
            val kingUrl = HtmlLinkExtractor.extractKingIframeUrl(layer1.body, layer1.finalUrl)
                ?: return@withContext ResolveState.Error(inputUrl, "Wrapper not found", "No wrapper iframe was found in the page.")
            onStep("Resolving wrapper page…")
            resolveFromLayer2(sessionClient, inputUrl, kingUrl, layer1.finalUrl, title, ua)
        } catch (e: IOException) {
            ResolveState.Error(inputUrl, "Network error", e.localizedMessage ?: "The server could not be reached.")
        } catch (e: Exception) {
            ResolveState.Error(inputUrl, "Unexpected error", e.localizedMessage ?: e.javaClass.simpleName)
        }
    }

    private fun resolveFromLayer2(
        client: OkHttpClient,
        inputUrl: String,
        kingUrl: String,
        refererForKing: String,
        title: String,
        ua: String
    ): ResolveState {
        val layer2 = fetchText(client, kingUrl, refererForKing, ua)
        if (isCloudflareBlocked(layer2)) {
            return ResolveState.Error(inputUrl, "Access challenge", "The wrapper page returned an anti-bot challenge.", true)
        }
        if (layer2.code !in 200..299) {
            return ResolveState.Error(inputUrl, "Wrapper request failed (${layer2.code})", "The wrapper page could not be loaded.")
        }

        val embedCandidates = HtmlLinkExtractor.extractLayer3EmbedCandidates(layer2.body, layer2.finalUrl)
        if (embedCandidates.isEmpty()) {
            return ResolveState.Error(inputUrl, "Embed not found", "No embedded player URL was found in the wrapper page.")
        }

        var lastError: ResolveState.Error? = null
        for (embedUrl in embedCandidates) {
            when (val result = resolveFromLayer3(client, inputUrl, embedUrl, layer2.finalUrl, title, ua)) {
                is ResolveState.Ready -> return result
                is ResolveState.Error -> lastError = result
                else -> Unit
            }
        }
        return lastError ?: ResolveState.Error(
            inputUrl,
            "Stream not resolved",
            "No embed candidate returned a valid HLS stream."
        )
    }

    private fun resolveFromLayer3(
        client: OkHttpClient,
        inputUrl: String,
        embedUrl: String,
        refererForEmbed: String,
        title: String,
        ua: String
    ): ResolveState {
        val layer3 = fetchText(client, embedUrl, refererForEmbed, ua)
        if (isCloudflareBlocked(layer3)) {
            return ResolveState.Error(inputUrl, "Access challenge", "The embedded page returned an anti-bot challenge.", true)
        }
        if (layer3.code !in 200..299) {
            return ResolveState.Error(inputUrl, "Embed request failed (${layer3.code})", "The embedded page could not be loaded.")
        }

        val canonical = layer3.finalUrl
        val candidates = linkedSetOf<String>()
        candidates += HtmlLinkExtractor.extractMasterCandidatesFromSource(layer3.body)
        HtmlLinkExtractor.extractExternalHtmlJsUrls(layer3.body, canonical).forEach { scriptUrl ->
            runCatching { fetchText(client, scriptUrl, canonical, ua) }.getOrNull()
                ?.takeIf { it.code in 200..299 }
                ?.let { candidates += HtmlLinkExtractor.extractMasterCandidatesFromSource(it.body) }
        }
        HtmlLinkExtractor.buildDeterministicSheilaUrl(canonical)?.let(candidates::add)
        if (candidates.isEmpty()) {
            return ResolveState.Error(inputUrl, "No media URL found", "No HLS media URL was present in the page source.")
        }

        for (candidate in candidates) {
            if (probeMasterPlaylist(client, candidate, canonical, ua)) {
                return ResolveState.Ready(StreamSource(inputUrl, candidate, canonical, ua, title = title))
            }
        }
        return ResolveState.Error(inputUrl, "No valid HLS playlist", "None of the discovered media URLs returned a valid HLS playlist.")
    }

    private fun probeMasterPlaylist(client: OkHttpClient, url: String, referer: String, userAgent: String): Boolean {
        val response = runCatching { fetchText(client, url, referer, userAgent) }.getOrNull() ?: return false
        if (response.code !in 200..299) return false
        // trim whitespace on either side of a possible UTF-8 BOM (U+FEFF).
        val text = response.body.trimStart().removePrefix("\uFEFF").trimStart()
        return text.startsWith("#EXTM3U", true) &&
            !text.startsWith("#EXTM3U=False", true) &&
            (text.contains("#EXT-X-STREAM-INF") || text.contains("#EXTINF"))
    }

    private fun fetchText(client: OkHttpClient, url: String, referer: String?, userAgent: String): HttpTextResponse {
        val builder = Request.Builder().url(url)
            .header("User-Agent", userAgent)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "tr-TR,tr;q=0.9,en-US;q=0.8,en;q=0.7")
        if (!referer.isNullOrBlank()) builder.header("Referer", referer)
        client.newCall(builder.build()).execute().use { response ->
            return HttpTextResponse(
                response.code,
                response.body.string(),
                response.request.url.toString(),
                response.header("Content-Type").orEmpty()
            )
        }
    }

    private fun isCloudflareBlocked(response: HttpTextResponse): Boolean {
        if (response.code != 403 && response.code != 503) return false
        val body = response.body.lowercase()
        return body.contains("cf-browser-verification") || body.contains("challenge-platform") ||
            body.contains("just a moment") || body.contains("cloudflare")
    }

    private fun isDirectStreamUrl(url: String): Boolean {
        val path = urlPath(url).lowercase()
        return path.endsWith(".m3u8") || path.endsWith(".mp4") ||
            path.endsWith(".m4v") || path.endsWith(".mkv") ||
            path.contains("/embed/sheila/")
    }

    private fun urlPath(url: String): String = runCatching {
        URI(url).path.orEmpty()
    }.getOrElse {
        url.substringBefore('?').substringBefore('#')
    }

    private fun inferRefererForDirectStream(url: String): String {
        val uri = runCatching { URI(url) }.getOrNull() ?: return url
        val path = uri.path.orEmpty()
        val marker = "/embed/sheila/"
        val index = path.indexOf(marker, ignoreCase = true)
        if (index >= 0) {
            val id = path.substring(index + marker.length).substringBefore('/')
            if (id.isNotBlank()) return "${uri.scheme}://${uri.host}/embed/$id"
        }
        return "${uri.scheme}://${uri.host}/"
    }
}
