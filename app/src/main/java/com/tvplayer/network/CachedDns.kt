package com.tvplayer.network

import okhttp3.Dns
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap

class CachedDns(
    private val delegateProvider: () -> Dns,
    private val ttlMs: Long = 5 * 60 * 1000L
) : Dns {
    private data class CacheEntry(val addresses: List<InetAddress>, val expiresAtMs: Long)
    private val cache = ConcurrentHashMap<String, CacheEntry>()

    override fun lookup(hostname: String): List<InetAddress> {
        val now = System.currentTimeMillis()
        val cached = cache[hostname]
        if (cached != null && now < cached.expiresAtMs && cached.addresses.isNotEmpty()) {
            return cached.addresses
        }
        val resolved = delegateProvider().lookup(hostname)
        if (resolved.isNotEmpty()) {
            cache[hostname] = CacheEntry(resolved, now + ttlMs)
        }
        return resolved
    }

    fun clear() = cache.clear()
}
