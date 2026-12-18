package com.tvplayer.resolver

import org.jsoup.Jsoup
import java.net.URI

object HtmlLinkExtractor {
    private val kingRegex = Regex("""(https?:)?//[^"'\s<>]*king\.php\?[^"'\s<>]+""", RegexOption.IGNORE_CASE)
    private val molyEmbedRegex = Regex("""(https?:)?//[^"'\s<>]*molystream\.org/embed/[A-Za-z0-9_-]+""", RegexOption.IGNORE_CASE)
    private val sheilaUrlRegex = Regex("""https?://[^"'\s<>]+/embed/sheila/[A-Za-z0-9_-]+""", RegexOption.IGNORE_CASE)
    private val m3u8UrlRegex = Regex("""https?://[^"'\s<>]+\.m3u8[^"'\s<>]*""", RegexOption.IGNORE_CASE)
    private val cryptoAesRegex = Regex(
        """CryptoJS\.AES\.decrypt\(\s*["']([^"']+)["']\s*,\s*["']([^"']+)["']\s*\)""",
        RegexOption.IGNORE_CASE
    )
    private val scriptSrcRegex = Regex("""<script[^>]+src=["']([^"']*htmljs[^"']*)["']""", RegexOption.IGNORE_CASE)

    private val adNoiseHosts = listOf(
        "doubleclick", "googlesyndication", "googletagmanager", "yandex", "facebook", "analytics"
    )

    fun extractTitle(html: String): String {
        val raw = runCatching { Jsoup.parse(html).title().trim() }.getOrNull().orEmpty()
        return raw.replace("izle", "", ignoreCase = true)
            .replace("| Dizibox", "", ignoreCase = true)
            .trim().ifBlank { "Native Stream" }
    }

    fun extractKingIframeUrl(html: String, baseUrl: String): String? {
        val doc = Jsoup.parse(html, baseUrl)
        val fromDom = doc.select("iframe[src], iframe[data-src]")
            .mapNotNull { element ->
                val raw = element.absUrl("src").ifBlank { element.attr("src") }
                    .ifBlank { element.absUrl("data-src") }
                    .ifBlank { element.attr("data-src") }
                raw.takeIf { it.contains("king.php", ignoreCase = true) }
            }
            .firstOrNull()
        if (!fromDom.isNullOrBlank()) return normalizeUrl(fromDom, baseUrl)

        val unescaped = unescapeForUrlScan(html)
        return kingRegex.find(unescaped)?.value?.let { normalizeUrl(it, baseUrl) }
    }

    /** Returns plausible embedded-player URLs, preferring the known player host. */
    fun extractLayer3EmbedCandidates(html: String, baseUrl: String): List<String> {
        val doc = Jsoup.parse(html, baseUrl)
        val fromDom = doc.select("iframe[src], iframe[data-src]")
            .mapNotNull { element ->
                val raw = element.absUrl("src").ifBlank { element.attr("src") }
                    .ifBlank { element.absUrl("data-src") }
                    .ifBlank { element.attr("data-src") }
                raw.takeIf { it.contains("/embed/", ignoreCase = true) }
            }

        val unescaped = unescapeForUrlScan(html)
        val fromRegex = molyEmbedRegex.findAll(unescaped).map { it.value }.toList()

        return (fromDom + fromRegex)
            .map { normalizeUrl(it, baseUrl) }
            .filterNot(::isAdvertisingOrAnalyticsHost)
            .distinct()
            .sortedBy { url ->
                val lower = url.lowercase()
                when {
                    lower.contains("molystream") -> 0
                    lower.contains("/embed/sheila/") -> 1
                    else -> 2
                }
            }
    }

    /**
     * Filters known ad/analytics hosts without rejecting valid player URLs merely because
     * a path segment or query parameter happens to contain one of those words.
     */
    private fun isAdvertisingOrAnalyticsHost(url: String): Boolean {
        val host = runCatching { URI(url).host?.lowercase() }.getOrNull().orEmpty()
        val labels = host.split('.')
        return host.isNotBlank() && adNoiseHosts.any { noise ->
            labels.any { label -> label.contains(noise) }
        }
    }

    /** Backwards-compatible convenience for callers needing only the preferred candidate. */
    fun extractLayer3EmbedUrl(html: String, baseUrl: String): String? =
        extractLayer3EmbedCandidates(html, baseUrl).firstOrNull()

    fun extractExternalHtmlJsUrls(html: String, baseUrl: String): List<String> {
        val doc = Jsoup.parse(html, baseUrl)
        val dom = doc.select("script[src]").mapNotNull { element ->
            val src = element.absUrl("src").ifBlank { element.attr("src") }
            src.takeIf { it.contains("htmljs", ignoreCase = true) }
        }
        val unescaped = unescapeForUrlScan(html)
        val fromRegex = scriptSrcRegex.findAll(unescaped).map { it.groupValues[1] }.toList()
        return (dom + fromRegex).map { normalizeUrl(it, baseUrl) }.distinct()
    }

    fun extractMasterCandidatesFromSource(text: String): List<String> {
        val candidates = linkedSetOf<String>()
        val unescaped = unescapeForUrlScan(text)
        sheilaUrlRegex.findAll(unescaped).forEach { candidates += it.value }
        m3u8UrlRegex.findAll(unescaped).forEach { candidates += it.value }

        cryptoAesRegex.findAll(text).forEach { match ->
            val decrypted = CryptoJsAesDecryptor.decryptOpenSsl(match.groupValues[1], match.groupValues[2])
            if (!decrypted.isNullOrBlank()) {
                val cleanDecrypted = unescapeForUrlScan(decrypted)
                sheilaUrlRegex.findAll(cleanDecrypted).forEach { candidates += it.value }
                m3u8UrlRegex.findAll(cleanDecrypted).forEach { candidates += it.value }
                if (cleanDecrypted.startsWith("http", ignoreCase = true)) {
                    candidates += cleanDecrypted.trim()
                }
            }
        }
        return candidates.toList()
    }

    fun buildDeterministicSheilaUrl(embedUrl: String): String? {
        val uri = runCatching { URI(embedUrl) }.getOrNull() ?: return null
        val scheme = uri.scheme ?: "https"
        val host = uri.host ?: return null
        val path = uri.path.orEmpty().trimEnd('/')
        if (path.contains("/embed/sheila/", ignoreCase = true)) return embedUrl
        val index = path.indexOf("/embed/", ignoreCase = true)
        if (index < 0) return null
        val id = path.substring(index + "/embed/".length).substringBefore('/').trim()
        return id.takeIf { it.isNotBlank() }?.let { "$scheme://$host/embed/sheila/$it" }
    }

    fun normalizeUrl(raw: String, baseUrl: String): String {
        val value = unescapeForUrlScan(raw).trim()
        return when {
            value.startsWith("http://", true) || value.startsWith("https://", true) -> value
            value.startsWith("//") -> "${runCatching { URI(baseUrl).scheme }.getOrNull() ?: "https"}:$value"
            else -> runCatching { URI(baseUrl).resolve(value).toString() }.getOrDefault(value)
        }
    }

    private fun unescapeForUrlScan(raw: String): String = raw
        .replace("\\\\/", "/")
        .replace("\\/", "/")
        .replace("&amp;", "&", ignoreCase = true)
}
