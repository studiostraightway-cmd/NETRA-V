package com.example.subscriptions

import com.example.security.LogRedactor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.util.concurrent.TimeUnit

/**
 * Security-hardened HTTPS subscription fetcher:
 * - Enforces HTTPS-only URLs (rejects http, file, javascript, ftp, data, etc.)
 * - Prevents SSRF by resolving DNS and blocking loopback, RFC1918 private, link-local,
 *   multicast, and cloud metadata addresses (including redirect targets).
 * - Enforces strict max download byte limit (default 5 MB) and timeouts.
 */
class SourceFetcher(
    private val maxBytes: Int = DEFAULT_MAX_BYTES,
    private val timeoutSeconds: Long = 15L,
    private val dnsResolver: (String) -> Array<InetAddress> = { InetAddress.getAllByName(it) }
) {

    sealed class FetchResult {
        data class Success(val body: String, val byteSize: Int, val contentType: String) : FetchResult()
        data class Failure(val reason: String, val isSecurityRejection: Boolean = false) : FetchResult()
    }

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(timeoutSeconds, TimeUnit.SECONDS)
        .readTimeout(timeoutSeconds, TimeUnit.SECONDS)
        .callTimeout(timeoutSeconds + 5L, TimeUnit.SECONDS)
        .followRedirects(false) // Validate every redirect hop manually against SSRF rules
        .followSslRedirects(false)
        .build()

    fun validateUrl(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return "URL cannot be empty"
        val parsed = trimmed.toHttpUrlOrNull() ?: return "Malformed URL"
        if (!parsed.isHttps) return "Only HTTPS URLs are allowed for security"
        val host = parsed.host.lowercase()
        if (host == "localhost" || host.endsWith(".local") || host.endsWith(".internal")) {
            return "Internal/local hostnames are blocked (SSRF protection)"
        }
        return null
    }

    fun isBlockedAddress(address: InetAddress): Boolean {
        if (address.isAnyLocalAddress || address.isLoopbackAddress ||
            address.isLinkLocalAddress || address.isSiteLocalAddress ||
            address.isMulticastAddress
        ) {
            return true
        }
        val bytes = address.address
        if (address is Inet4Address && bytes.size == 4) {
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            // Block 0.0.0.0/8, 100.64.0.0/10 (CGNAT), 169.254.0.0/16 (cloud metadata), 192.0.0.0/24
            if (b0 == 0) return true
            if (b0 == 100 && b1 in 64..127) return true
            if (b0 == 169 && b1 == 254) return true
            if (b0 == 192 && b1 == 0) return true
        }
        if (address is Inet6Address && bytes.size == 16) {
            val first = bytes[0].toInt() and 0xFF
            // Block fc00::/7 Unique Local Addresses
            if ((first and 0xFE) == 0xFC) return true
        }
        return false
    }

    suspend fun fetch(rawUrl: String): FetchResult = withContext(Dispatchers.IO) {
        var currentUrl = rawUrl.trim()
        var redirects = 0

        while (redirects <= MAX_REDIRECTS) {
            val urlError = validateUrl(currentUrl)
            if (urlError != null) {
                return@withContext FetchResult.Failure(urlError, isSecurityRejection = true)
            }

            val parsed = currentUrl.toHttpUrlOrNull()
                ?: return@withContext FetchResult.Failure("Invalid URL", isSecurityRejection = true)

            // Resolve and check against SSRF targets before connecting
            val resolved = try {
                dnsResolver(parsed.host)
            } catch (t: Throwable) {
                return@withContext FetchResult.Failure("DNS resolution failed: ${LogRedactor.redact(t.message ?: "unknown")}")
            }
            if (resolved.isEmpty()) {
                return@withContext FetchResult.Failure("Host resolved to no IP addresses")
            }
            if (resolved.any { isBlockedAddress(it) }) {
                return@withContext FetchResult.Failure(
                    "Blocked private, loopback, or metadata IP (SSRF protection)",
                    isSecurityRejection = true
                )
            }

            val request = Request.Builder()
                .url(parsed)
                .header("User-Agent", "NETRAVPN/1.2 (Android)")
                .header("Accept", "text/yaml, text/plain, application/json, */*")
                .get()
                .build()

            try {
                client.newCall(request).execute().use { response ->
                    if (response.code in listOf(301, 302, 303, 307, 308)) {
                        val location = response.header("Location")
                            ?: return@withContext FetchResult.Failure("Redirect missing Location header")
                        val nextUrl = parsed.resolve(location)?.toString()
                            ?: return@withContext FetchResult.Failure("Invalid redirect URL")
                        currentUrl = nextUrl
                        redirects++
                        return@use
                    }

                    if (!response.isSuccessful) {
                        return@withContext FetchResult.Failure("Server returned HTTP ${response.code}")
                    }

                    val contentLength = response.body?.contentLength() ?: -1L
                    if (contentLength > maxBytes) {
                        return@withContext FetchResult.Failure(
                            "Subscription exceeds maximum allowed size (${maxBytes / 1024 / 1024} MB)",
                            isSecurityRejection = true
                        )
                    }

                    val stream = response.body?.byteStream()
                        ?: return@withContext FetchResult.Failure("Empty response body")
                    val buffer = ByteArray(8192)
                    val out = ByteArrayOutputStream()
                    var total = 0
                    while (true) {
                        val read = stream.read(buffer)
                        if (read == -1) break
                        total += read
                        if (total > maxBytes) {
                            return@withContext FetchResult.Failure(
                                "Subscription exceeded max download size during transfer",
                                isSecurityRejection = true
                            )
                        }
                        out.write(buffer, 0, read)
                    }
                    val text = out.toString(Charsets.UTF_8.name())
                    val contentType = response.header("Content-Type").orEmpty()
                    return@withContext FetchResult.Success(text, total, contentType)
                }
            } catch (t: Throwable) {
                return@withContext FetchResult.Failure(
                    "Network fetch error: ${LogRedactor.redact(t.message ?: t.javaClass.simpleName)}"
                )
            }
        }

        FetchResult.Failure("Too many redirects (max $MAX_REDIRECTS)")
    }

    companion object {
        const val DEFAULT_MAX_BYTES = 5 * 1024 * 1024 // 5 MB
        private const val MAX_REDIRECTS = 3
    }
}
