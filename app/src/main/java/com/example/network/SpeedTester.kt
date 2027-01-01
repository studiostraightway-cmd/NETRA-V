package com.example.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit
import java.net.InetSocketAddress
import java.net.Proxy

/**
 * Real, bounded HTTPS download/upload throughput test with strict byte caps.
 * Never executes automatically — requires explicit user consent and honors speedTestLimitMb.
 */
class SpeedTester(
    private val timeoutSeconds: Long = 15L
) {
    data class SpeedTestResult(
        val success: Boolean,
        val downloadMbps: Float?,
        val uploadMbps: Float?,
        val bytesTransferred: Long,
        val error: String? = null
    )

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(timeoutSeconds, TimeUnit.SECONDS)
        .readTimeout(timeoutSeconds, TimeUnit.SECONDS)
        .writeTimeout(timeoutSeconds, TimeUnit.SECONDS)
        .callTimeout(timeoutSeconds + 10L, TimeUnit.SECONDS)
        .build()

    suspend fun runBoundedTest(
        limitMb: Int,
        userConsented: Boolean,
        proxyPort: Int? = null,
        onStage: ((String) -> Unit)? = null
    ): SpeedTestResult = withContext(Dispatchers.IO) {
        if (!userConsented) {
            return@withContext SpeedTestResult(
                success = false,
                downloadMbps = null,
                uploadMbps = null,
                bytesTransferred = 0L,
                error = "User consent required before running data-consuming speed test."
            )
        }

        if (proxyPort != null && proxyPort !in 1024..65535) {
            return@withContext SpeedTestResult(false, null, null, 0L, "Invalid local SOCKS proxy port.")
        }
        // The app is excluded from Android's VPN TUN; explicitly route speed tests
        // through Concord's local SOCKS inbound when testing an active server.
        val testClient = if (proxyPort != null) {
            client.newBuilder()
                .proxy(Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", proxyPort)))
                .build()
        } else client

        // Strict cap: share budget 70% download / 30% upload, hard-bounded to [256 KB .. 10 MB]
        val totalCapBytes = (limitMb.coerceIn(1, 20) * 1024L * 1024L).coerceAtMost(10L * 1024L * 1024L)
        val downBytesTarget = ((totalCapBytes * 0.70).toLong()).coerceAtLeast(256L * 1024L)
        val upBytesTarget = ((totalCapBytes * 0.30).toLong()).coerceIn(64L * 1024L, 2L * 1024L * 1024L)

        var transferred = 0L
        var downMbps: Float? = null
        var upMbps: Float? = null
        var lastError: String? = null

        // 1. Bounded Download
        onStage?.invoke("Testing download (${downBytesTarget / 1024} KB)…")
        val downUrl = "https://speed.cloudflare.com/__down?bytes=$downBytesTarget"
        try {
            val req = Request.Builder()
                .url(downUrl)
                .header("User-Agent", "NETRAVPN/1.2")
                .get()
                .build()
            val startNs = System.nanoTime()
            var readTotal = 0L
            testClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    lastError = "Download endpoint HTTP ${resp.code}"
                } else {
                    val stream = resp.body?.byteStream()
                    val buf = ByteArray(16 * 1024)
                    if (stream != null) {
                        while (readTotal < downBytesTarget) {
                            val r = stream.read(buf)
                            if (r == -1) break
                            readTotal += r
                        }
                    }
                    val elapsedSec = ((System.nanoTime() - startNs) / 1_000_000_000.0).coerceAtLeast(0.05)
                    if (readTotal > 0) {
                        transferred += readTotal
                        downMbps = computeMbps(readTotal, elapsedSec)
                    }
                }
            }
        } catch (t: Throwable) {
            lastError = "Download error: ${t.javaClass.simpleName}"
        }

        // 2. Bounded Upload
        onStage?.invoke("Testing upload (${upBytesTarget / 1024} KB)…")
        try {
            val payload = ByteArray(upBytesTarget.toInt())
            val body = payload.toRequestBody("application/octet-stream".toMediaType())
            val req = Request.Builder()
                .url("https://speed.cloudflare.com/__up")
                .header("User-Agent", "NETRAVPN/1.2")
                .post(body)
                .build()
            val startNs = System.nanoTime()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val elapsedSec = ((System.nanoTime() - startNs) / 1_000_000_000.0).coerceAtLeast(0.05)
                    transferred += upBytesTarget
                    upMbps = computeMbps(upBytesTarget, elapsedSec)
                } else if (lastError == null) {
                    lastError = "Upload endpoint HTTP ${resp.code}"
                }
            }
        } catch (t: Throwable) {
            if (lastError == null) lastError = "Upload error: ${t.javaClass.simpleName}"
        }

        SpeedTestResult(
            success = downMbps != null || upMbps != null,
            downloadMbps = downMbps,
            uploadMbps = upMbps,
            bytesTransferred = transferred,
            error = if (downMbps == null && upMbps == null) lastError ?: "Speed test failed" else null
        )
    }

    companion object {
        fun computeMbps(bytes: Long, seconds: Double): Float {
            if (bytes <= 0L || seconds <= 0.0) return 0f
            val bitsPerSec = (bytes * 8.0) / seconds
            return (bitsPerSec / 1_000_000.0).toFloat()
        }
    }
}
