package com.example.subscriptions

import com.example.security.LogRedactor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.Proxy
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/**
 * Fetches mutable community subscriptions as untrusted input.
 *
 * Security properties:
 * - HTTPS only; rejects URL credentials and fragments.
 * - Resolves the hostname, rejects non-public destinations, and pins that exact
 *   approved DNS answer into OkHttp for the connection (prevents DNS-rebinding TOCTOU).
 * - Disables ambient HTTP proxies so the pinned address is the address actually dialed.
 * - Validates every redirect as a fresh URL and performs a fresh DNS check.
 * - Enforces bounded redirects, timeouts, and a hard response-body byte limit.
 */
class SourceFetcher(
    private val maxBytes: Int = DEFAULT_MAX_BYTES,
    private val timeoutSeconds: Long = 15L,
    private val dnsResolver: (String) -> Array<InetAddress> = { InetAddress.getAllByName(it) }
) {

    init {
        require(maxBytes in 1..MAX_ALLOWED_BYTES) { "maxBytes must be between 1 byte and 20 MiB" }
        require(timeoutSeconds in 1L..60L) { "timeoutSeconds must be between 1 and 60" }
    }

    sealed class FetchResult {
        data class Success(val body: String, val byteSize: Int, val contentType: String) : FetchResult()
        data class Failure(val reason: String, val isSecurityRejection: Boolean = false) : FetchResult()
    }

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(timeoutSeconds, TimeUnit.SECONDS)
        .readTimeout(timeoutSeconds, TimeUnit.SECONDS)
        .callTimeout(timeoutSeconds + 5L, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .proxy(Proxy.NO_PROXY)
        .build()

    fun validateUrl(rawUrl: String): String? {
        if (rawUrl.length > MAX_URL_LENGTH) return "URL is too long"
        val parsed = rawUrl.trim().toHttpUrlOrNull() ?: return "Malformed URL"
        if (!parsed.isHttps) return "Only HTTPS URLs are allowed for security"
        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) {
            return "URLs containing embedded credentials are blocked"
        }
        if (parsed.fragment != null) return "URL fragments are not allowed"
        val host = parsed.host.lowercase()
        if (host == "localhost" || host.endsWith(".localhost") ||
            host.endsWith(".local") || host.endsWith(".internal")
        ) {
            return "Internal/local hostnames are blocked (SSRF protection)"
        }
        return null
    }

    fun isBlockedAddress(address: InetAddress): Boolean {
        if (address.isAnyLocalAddress || address.isLoopbackAddress ||
            address.isLinkLocalAddress || address.isSiteLocalAddress ||
            address.isMulticastAddress
        ) return true

        val bytes = address.address
        if (address is Inet4Address && bytes.size == 4) {
            val a = bytes[0].toInt() and 0xFF
            val b = bytes[1].toInt() and 0xFF
            val c = bytes[2].toInt() and 0xFF
            // Unspecified, shared address space, metadata/link-local, protocol assignments,
            // benchmarking, documentation-only and reserved IPv4 ranges.
            if (a == 0 || a == 10 || a == 127 || a >= 224) return true
            if (a == 100 && b in 64..127) return true
            if (a == 169 && b == 254) return true
            if (a == 172 && b in 16..31) return true
            if (a == 192 && ((b == 0 && (c == 0 || c == 2)) || b == 168)) return true
            if (a == 198 && (b == 18 || b == 19 || (b == 51 && c == 100))) return true
            if (a == 203 && b == 0 && c == 113) return true
            if (a == 255) return true
        }
        if (address is Inet6Address && bytes.size == 16) {
            // IPv4-mapped IPv6 and well-known NAT64 addresses can still target private IPv4.
            val isIpv4Mapped = bytes.take(10).all { it.toInt() == 0 } &&
                (bytes[10].toInt() and 0xFF) == 0xFF &&
                (bytes[11].toInt() and 0xFF) == 0xFF
            val isWellKnownNat64 = (bytes[0].toInt() and 0xFF) == 0x00 &&
                (bytes[1].toInt() and 0xFF) == 0x64 &&
                (bytes[2].toInt() and 0xFF) == 0xFF &&
                (bytes[3].toInt() and 0xFF) == 0x9B
            if (isIpv4Mapped || isWellKnownNat64) {
                val embeddedV4 = InetAddress.getByAddress(bytes.copyOfRange(12, 16))
                if (isBlockedAddress(embeddedV4)) return true
            }

            val first = bytes[0].toInt() and 0xFF
            val second = bytes[1].toInt() and 0xFF
            // Unique-local fc00::/7, documentation 2001:db8::/32,
            // and the discard-only 100::/64 range.
            if ((first and 0xFE) == 0xFC) return true
            if (first == 0x20 && second == 0x01 &&
                (bytes[2].toInt() and 0xFF) == 0x0D &&
                (bytes[3].toInt() and 0xFF) == 0xB8
            ) return true
            if (first == 0x01 && second == 0x00 &&
                bytes.drop(2).take(6).all { it.toInt() == 0 }
            ) return true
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

            val approvedAddresses = try {
                dnsResolver(parsed.host).distinct()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Exception) {
                return@withContext FetchResult.Failure(
                    "DNS resolution failed: ${LogRedactor.redact(t.message ?: "unknown")}"
                )
            }

            if (approvedAddresses.isEmpty()) {
                return@withContext FetchResult.Failure("Host resolved to no IP addresses")
            }
            if (approvedAddresses.any(::isBlockedAddress)) {
                return@withContext FetchResult.Failure(
                    "Blocked private, reserved, loopback, or metadata IP (SSRF protection)",
                    isSecurityRejection = true
                )
            }

            val request = Request.Builder()
                .url(parsed)
                .header("User-Agent", "NETRAVPN/2.0 (Android)")
                .header("Accept", "text/yaml, text/plain, application/json, */*")
                .get()
                .build()

            // Pin the exact addresses that were checked above. OkHttp must not perform
            // a second DNS lookup that could return a different (private) address.
            val pinnedClient = client.newBuilder()
                .dns(object : Dns {
                    override fun lookup(hostname: String): List<InetAddress> {
                        if (!hostname.equals(parsed.host, ignoreCase = true)) {
                            throw UnknownHostException("Unexpected hostname during pinned source fetch")
                        }
                        return approvedAddresses.toList()
                    }
                })
                .build()

            try {
                pinnedClient.newCall(request).execute().use { response ->
                    if (response.code in REDIRECT_CODES) {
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

                    val body = response.body
                        ?: return@withContext FetchResult.Failure("Empty response body")
                    val contentLength = body.contentLength()
                    if (contentLength > maxBytes) {
                        return@withContext FetchResult.Failure(
                            "Subscription exceeds maximum allowed size (${maxBytes / 1024 / 1024} MB)",
                            isSecurityRejection = true
                        )
                    }

                    val output = ByteArrayOutputStream(minOf(maxBytes, 64 * 1024))
                    val buffer = ByteArray(8192)
                    var total = 0
                    body.byteStream().use { stream ->
                        while (true) {
                            val read = stream.read(buffer)
                            if (read == -1) break
                            if (read > maxBytes - total) {
                                return@withContext FetchResult.Failure(
                                    "Subscription exceeded max download size during transfer",
                                    isSecurityRejection = true
                                )
                            }
                            output.write(buffer, 0, read)
                            total += read
                        }
                    }

                    val text = output.toString(Charsets.UTF_8.name())
                    val contentType = response.header("Content-Type").orEmpty()
                    return@withContext FetchResult.Success(text, total, contentType)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Exception) {
                return@withContext FetchResult.Failure(
                    "Network fetch error: ${LogRedactor.redact(t.message ?: t.javaClass.simpleName)}"
                )
            }
        }

        FetchResult.Failure("Too many redirects (max $MAX_REDIRECTS)")
    }

    companion object {
        const val DEFAULT_MAX_BYTES = 5 * 1024 * 1024
        private const val MAX_ALLOWED_BYTES = 20 * 1024 * 1024
        private const val MAX_URL_LENGTH = 2048
        private const val MAX_REDIRECTS = 3
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    }
}
