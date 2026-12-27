package com.example.network

import com.example.configuration.ConfigValidator
import com.example.storage.ServerEntity
import com.example.storage.ServerHealthDao
import com.example.storage.ServerHealthEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.math.abs

/**
 * Real TCP/DNS server health probe measuring:
 * - DNS resolution time (ms)
 * - TCP handshake RTT across multiple samples (average latency)
 * - Jitter (average consecutive RTT delta)
 * - Probe packet loss percentage
 * - Stability ratio & historical success rate
 * Never fabricates pings or speeds; marks un-testable targets as UNKNOWN instead of falsely healthy/broken.
 */
class HealthChecker(
    private val healthDao: ServerHealthDao,
    private val dnsResolver: (String) -> Array<InetAddress> = { InetAddress.getAllByName(it) },
    private val tcpProber: suspend (host: String, port: Int, timeoutMs: Int) -> ProbeSample = { host, port, timeout ->
        realTcpProbe(host, port, timeout)
    }
) {
    data class ProbeSample(
        val success: Boolean,
        val rttMs: Int?,
        val dnsMs: Int? = null,
        val error: String? = null
    )

    data class HealthMeasurement(
        val status: String, // "UNKNOWN", "HEALTHY", "DEGRADED", "UNREACHABLE"
        val latencyMs: Int?,
        val jitterMs: Int?,
        val packetLossPct: Float?,
        val dnsMs: Int?,
        val stabilityScore: Float,
        val successRate: Float,
        val errorReason: String?
    )

    suspend fun probeServer(
        server: ServerEntity,
        samples: Int = 3,
        timeoutMs: Int = 2500
    ): HealthMeasurement = withContext(Dispatchers.IO) {
        if (server.host.isBlank() || server.port !in 1..65535) {
            return@withContext HealthMeasurement(
                status = "UNKNOWN",
                latencyMs = null,
                jitterMs = null,
                packetLossPct = null,
                dnsMs = null,
                stabilityScore = 0f,
                successRate = server.successRate,
                errorReason = "Invalid host or port — cannot probe"
            )
        }

        if (SmartSelector.isUdpNative(server)) {
            val dnsStart = System.nanoTime()
            val addresses = try {
                dnsResolver(server.host).distinct()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                return@withContext HealthMeasurement(
                    status = "UNKNOWN",
                    latencyMs = null,
                    jitterMs = null,
                    packetLossPct = null,
                    dnsMs = null,
                    stabilityScore = server.stabilityScore,
                    successRate = server.successRate,
                    errorReason = "UDP endpoint DNS validation failed: ${error.message ?: "resolution error"}"
                )
            }
            val dnsMs = ((System.nanoTime() - dnsStart) / 1_000_000L).toInt().coerceAtLeast(1)
            if (addresses.isEmpty() || addresses.any(ConfigValidator::isBlockedEndpointAddress)) {
                return@withContext HealthMeasurement(
                    status = "UNKNOWN",
                    latencyMs = null,
                    jitterMs = null,
                    packetLossPct = null,
                    dnsMs = dnsMs,
                    stabilityScore = server.stabilityScore,
                    successRate = server.successRate,
                    errorReason = "Blocked or empty UDP endpoint DNS answer; no connection attempt is allowed."
                )
            }
            return@withContext HealthMeasurement(
                status = "UNKNOWN",
                latencyMs = null,
                jitterMs = null,
                packetLossPct = null,
                dnsMs = dnsMs,
                stabilityScore = server.stabilityScore,
                successRate = server.successRate,
                errorReason = "${SmartSelector.UDP_DNS_VALIDATED_MARKER}; TCP preflight is not applicable. Concord handshake must verify the endpoint."
            )
        }

        val results = mutableListOf<ProbeSample>()
        val boundedTimeoutMs = timeoutMs.coerceIn(250, 10_000)
        repeat(samples.coerceIn(1, 5)) {
            val sample = try {
                tcpProber(server.host, server.port, boundedTimeoutMs)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                ProbeSample(
                    success = false,
                    rttMs = null,
                    error = "${error.javaClass.simpleName}: ${error.message ?: "probe failed"}"
                )
            }
            results.add(sample)
        }

        val successes = results.filter { it.success && it.rttMs != null }
        val rtts = successes.mapNotNull { it.rttMs }
        val dnsTimes = results.mapNotNull { it.dnsMs }

        val lossPct = ((results.size - successes.size).toFloat() / results.size.toFloat()) * 100f
        val avgRtt = if (rtts.isNotEmpty()) rtts.average().toInt() else null
        val avgDns = if (dnsTimes.isNotEmpty()) dnsTimes.average().toInt() else null
        val jitter = if (rtts.size >= 2) {
            rtts.zipWithNext { a, b -> abs(a - b) }.average().toInt()
        } else if (rtts.size == 1) {
            0
        } else null

        val lastError = results.firstOrNull { !it.success }?.error
        val isDnsFailureOnly = lastError?.contains("UnknownHost", ignoreCase = true) == true ||
            lastError?.contains("DNS", ignoreCase = true) == true
        val isEndpointPolicyRejection = lastError?.contains("Blocked non-public endpoint", ignoreCase = true) == true

        val status = when {
            successes.isEmpty() && (isDnsFailureOnly || isEndpointPolicyRejection) -> "UNKNOWN"
            successes.isEmpty() -> "UNREACHABLE"
            lossPct >= 40f || (avgRtt != null && avgRtt > 650) || (jitter != null && jitter > 180) -> "DEGRADED"
            else -> "HEALTHY"
        }

        val attemptSuccess = successes.isNotEmpty()
        healthDao.insert(
            ServerHealthEntity(
                serverId = server.id,
                status = status,
                latencyMs = avgRtt,
                jitterMs = jitter,
                packetLossPct = lossPct,
                dnsMs = avgDns,
                downloadMbps = null, // Speed is only recorded after explicit user-consented speed test
                uploadMbps = null,
                success = attemptSuccess,
                errorReason = lastError
            )
        )

        val recent = healthDao.getRecentForServer(server.id, limit = 20)
        val histRate = if (recent.isNotEmpty()) {
            recent.count { it.success }.toFloat() / recent.size.toFloat() * 100f
        } else if (attemptSuccess) 100f else 0f

        val stability = computeStability(lossPct, jitter, histRate)

        HealthMeasurement(
            status = status,
            latencyMs = avgRtt,
            jitterMs = jitter,
            packetLossPct = lossPct,
            dnsMs = avgDns,
            stabilityScore = stability,
            successRate = histRate,
            errorReason = lastError
        )
    }

    suspend fun probeBatch(
        servers: List<ServerEntity>,
        maxConcurrency: Int = 5,
        samples: Int = 3,
        timeoutMs: Int = 2500,
        onProgress: ((done: Int, total: Int) -> Unit)? = null
    ): Map<Long, HealthMeasurement> = coroutineScope {
        val semaphore = Semaphore(maxConcurrency.coerceIn(1, 8))
        var completed = 0
        val lock = Any()
        servers.map { server ->
            async {
                semaphore.withPermit {
                    val m = probeServer(server, samples = samples, timeoutMs = timeoutMs)
                    val snapshot = synchronized(lock) { ++completed }
                    onProgress?.invoke(snapshot, servers.size)
                    server.id to m
                }
            }
        }.awaitAll().toMap()
    }

    private fun computeStability(lossPct: Float, jitterMs: Int?, histSuccessPct: Float): Float {
        if (jitterMs == null) return (histSuccessPct * 0.4f).coerceIn(0f, 100f)
        val jitterComponent = (100f - (jitterMs.toFloat() / 2.5f)).coerceIn(0f, 100f)
        val lossComponent = (100f - lossPct).coerceIn(0f, 100f)
        return (jitterComponent * 0.35f + lossComponent * 0.35f + histSuccessPct * 0.30f).coerceIn(0f, 100f)
    }

    companion object {
        suspend fun realTcpProbe(host: String, port: Int, timeoutMs: Int): ProbeSample = withContext(Dispatchers.IO) {
            val dnsStart = System.nanoTime()
            val resolvedAddresses: Array<InetAddress> = try {
                InetAddress.getAllByName(host)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Exception) {
                return@withContext ProbeSample(false, null, null, "DNS/UnknownHost: ${t.message ?: host}")
            }
            val dnsMs = ((System.nanoTime() - dnsStart) / 1_000_000L).toInt().coerceAtLeast(1)

            if (resolvedAddresses.isEmpty()) {
                return@withContext ProbeSample(false, null, dnsMs, "DNS returned no endpoint addresses")
            }
            if (resolvedAddresses.any(ConfigValidator::isBlockedEndpointAddress)) {
                return@withContext ProbeSample(
                    success = false,
                    rttMs = null,
                    dnsMs = dnsMs,
                    error = "Blocked non-public endpoint IP in DNS response"
                )
            }

            // Connect to the exact address just checked; do not resolve the hostname again.
            val resolved = resolvedAddresses.first()
            val socket = Socket()
            return@withContext try {
                val start = System.nanoTime()
                socket.connect(InetSocketAddress(resolved, port), timeoutMs)
                val rttMs = ((System.nanoTime() - start) / 1_000_000L).toInt().coerceAtLeast(1)
                ProbeSample(success = true, rttMs = rttMs, dnsMs = dnsMs)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Exception) {
                ProbeSample(success = false, rttMs = null, dnsMs = dnsMs, error = "${t.javaClass.simpleName}: ${t.message ?: "timeout"}")
            } finally {
                runCatching { socket.close() }
            }
        }
    }
}
