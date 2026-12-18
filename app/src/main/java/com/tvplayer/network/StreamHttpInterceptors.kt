package com.tvplayer.network

import okhttp3.Interceptor
import okhttp3.Response

/**
 * Reapplies the stream's User-Agent and Referer on every network exchange,
 * including requests made after HTTP redirects.
 */
class HeaderPreservingInterceptor(
    private val userAgent: String,
    private val referer: String,
    private val extraHeaders: Map<String, String>
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val builder = original.newBuilder().header("User-Agent", userAgent)

        if (referer.isNotBlank()) {
            builder.header("Referer", referer)
        }
        extraHeaders.forEach { (key, value) ->
            if (original.header(key).isNullOrBlank()) {
                builder.header(key, value)
            }
        }
        return chain.proceed(builder.build())
    }
}

/**
 * Identifies MPEG-TS by sync bytes at the standard 188-byte packet interval.
 * A normal payload uses two sync bytes (offsets 0 and 188); a final one-packet
 * segment may contain exactly 188 bytes and is accepted using its first byte.
 */
class TsContentTypeInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        if (!response.isSuccessful) return response

        val contentType = response.header("Content-Type").orEmpty().lowercase()
        if (contentType.contains("mp2t") || contentType.contains("text/html")) {
            return response
        }

        val peeked = runCatching {
            response.peekBody(TS_DOUBLE_SYNC_PEEK_BYTES).bytes()
        }.getOrNull() ?: return response

        return if (hasMpegTsSync(peeked)) {
            response.newBuilder()
                .header("Content-Type", "video/mp2t")
                .build()
        } else {
            response
        }
    }

    private companion object {
        const val TS_DOUBLE_SYNC_PEEK_BYTES = 189L
    }
}

/** Pure payload check kept separate so the byte-level rule can be unit tested. */
internal fun hasMpegTsSync(payload: ByteArray): Boolean = when {
    payload.size >= 189 ->
        payload[0] == TS_SYNC_BYTE && payload[TS_PACKET_SIZE] == TS_SYNC_BYTE && !isMostlyPrintableText(payload)
    payload.size == TS_PACKET_SIZE ->
        payload[0] == TS_SYNC_BYTE && !isMostlyPrintableText(payload)
    else -> false
}

/** Avoid treating a 188-byte plain-text error beginning with ASCII 'G' as a TS packet. */
private fun isMostlyPrintableText(payload: ByteArray): Boolean {
    if (payload.isEmpty()) return false
    val printableCount = payload.count { byte ->
        val value = byte.toInt() and 0xFF
        value in 0x20..0x7E || value == 0x09 || value == 0x0A || value == 0x0D
    }
    return printableCount.toFloat() / payload.size >= 0.90f
}

private const val TS_SYNC_BYTE: Byte = 0x47
private const val TS_PACKET_SIZE = 188
