package com.example.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit

/**
 * Reads the public egress IP. When a SOCKS port is supplied, the request is
 * forced through Concord's local SOCKS inbound; it never falls back to direct
 * networking, so a failed tunnel check cannot be misreported as a VPN IP.
 */
class PublicIpChecker {
    private val endpoints = listOf(
        "https://api.ipify.org",
        "https://ifconfig.me/ip",
        "https://checkip.amazonaws.com"
    )

    suspend fun fetch(proxyPort: Int? = null): String? = withContext(Dispatchers.IO) {
        if (proxyPort != null && proxyPort !in 1024..65535) return@withContext null
        val client = OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .callTimeout(5, TimeUnit.SECONDS)
            .followRedirects(false)
            .apply {
                if (proxyPort != null) {
                    proxy(Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", proxyPort)))
                }
            }
            .build()

        for (endpoint in endpoints) {
            val request = Request.Builder()
                .url(endpoint)
                .header("Accept", "text/plain")
                .header("Cache-Control", "no-cache")
                .build()
            val result = runCatching {
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use null
                    response.body?.string()?.trim()?.takeIf(::isIpLiteral)
                }
            }.getOrNull()
            if (result != null) return@withContext result
        }
        null
    }

    private fun isIpLiteral(value: String): Boolean {
        if (value.length !in 3..45) return false
        if (value.any { !(it.isDigit() || it in "abcdefABCDEF:.") }) return false
        if (!value.contains('.') && !value.contains(':')) return false
        return runCatching {
            val parsed = InetAddress.getByName(value)
            parsed.hostAddress != null
        }.getOrDefault(false)
    }
}
