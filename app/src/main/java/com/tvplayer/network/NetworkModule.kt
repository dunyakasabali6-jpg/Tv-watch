package com.tvplayer.network

import com.tvplayer.model.DohMode
import com.tvplayer.model.SettingsStore
import com.tvplayer.model.StreamSource
import okhttp3.ConnectionPool
import okhttp3.CookieJar
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.dnsoverhttps.DnsOverHttps
import java.net.InetAddress
import java.util.concurrent.TimeUnit

class NetworkModule(private val settingsStore: SettingsStore) {
    private val sharedConnectionPool = ConnectionPool(12, 5, TimeUnit.MINUTES)

    private val bootstrapClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectionPool(sharedConnectionPool)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    private val cloudflareDoh: Dns by lazy {
        DnsOverHttps.Builder()
            .client(bootstrapClient)
            .url("https://1.1.1.1/dns-query".toHttpUrl())
            .bootstrapDnsHosts(
                InetAddress.getByAddress(byteArrayOf(1, 1, 1, 1)),
                InetAddress.getByAddress(byteArrayOf(1, 0, 0, 1))
            )
            .includeIPv6(false)
            .build()
    }

    private val adguardDoh: Dns by lazy {
        DnsOverHttps.Builder()
            .client(bootstrapClient)
            .url("https://dns.adguard-dns.com/dns-query".toHttpUrl())
            .bootstrapDnsHosts(
                InetAddress.getByAddress(byteArrayOf(94, 140.toByte(), 14, 14)),
                InetAddress.getByAddress(byteArrayOf(94, 140.toByte(), 15, 15))
            )
            .includeIPv6(false)
            .build()
    }

    private val dynamicDns = CachedDns(
        delegateProvider = {
            when (settingsStore.current.dohMode) {
                DohMode.SYSTEM -> Dns.SYSTEM
                DohMode.CLOUDFLARE -> cloudflareDoh
                DohMode.ADGUARD -> adguardDoh
            }
        }
    )

    val resolverClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectionPool(sharedConnectionPool)
            .dns(dynamicDns)
            .cookieJar(CookieJar.NO_COOKIES)
            .cache(null)
            .followRedirects(true)
            .followSslRedirects(true)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    val prewarmer: SpeculativeCdnPrewarmer by lazy {
        SpeculativeCdnPrewarmer(dynamicDns, resolverClient)
    }

    fun createPlayerHttpClient(source: StreamSource): OkHttpClient = resolverClient.newBuilder()
        .cookieJar(CookieJar.NO_COOKIES)
        .cache(null)
        .addNetworkInterceptor(HeaderPreservingInterceptor(source.userAgent, source.referer, source.headers))
        .addInterceptor(prewarmer.createInterceptor(source))
        .addInterceptor(TsContentTypeInterceptor())
        .build()

    fun clearDnsCache() = dynamicDns.clear()

    companion object {
        const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}
