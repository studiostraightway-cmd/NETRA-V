package com.example.subscriptions

import com.example.configuration.ClashRuntimeConfigBuilder
import com.example.configuration.NodeSelectionResult
import com.example.configuration.ParsedNode
import com.example.configuration.ProtocolType
import com.example.configuration.SelectedNode
import com.example.network.HealthChecker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlin.math.abs

/**
 * Fast per-source preselector:
 * 1) probes a bounded, protocol/country-diverse TCP shortlist in parallel;
 * 2) confirms the best endpoints with a second pair of handshakes;
 * 3) keeps up to 30, reserving a few places for UDP/QUIC protocols that TCP cannot test.
 *
 * A TCP handshake is endpoint reachability, NOT proof that proxy authentication or tunneled
 * traffic works. Only the actual Concord connection can establish that.
 */
class FastNodeSelector(
    private val maxActivePerSource: Int = 30,
    private val maxScanCandidates: Int = 240,
    private val tcpProbe: suspend (String, Int, Int) -> HealthChecker.ProbeSample = { host, port, timeout ->
        HealthChecker.realTcpProbe(host, port, timeout)
    }
) {
    private data class ProbeBundle(
        val node: ParsedNode,
        val samples: List<HealthChecker.ProbeSample>
    )

    suspend fun select(nodes: List<ParsedNode>): NodeSelectionResult = coroutineScope {
        val cap = maxActivePerSource.coerceIn(1, 30)
        val unique = nodes.distinctBy { it.fingerprint.ifBlank { "${it.protocol}:${it.host}:${it.port}" } }
        val udpNodes = unique.filter(::usesUdpTransport)
        val tcpNodes = unique.filterNot(::usesUdpTransport)
        val scanLimit = maxScanCandidates.coerceAtLeast(cap)

        // Validate the generated runtime profile locally before spending any network probes.
        // Only sampled candidates are converted: very large feeds stay bounded in both CPU and
        // network work, while the source's full encrypted revision remains available for rollback.
        val tcpShortlist = diverseShortlist(tcpNodes, scanLimit)
        val udpShortlist = diverseShortlist(udpNodes, scanLimit)
        val compatibleTcp = tcpShortlist.filter(::isRuntimeCompatible)
        val compatibleUdp = udpShortlist.filter(::isRuntimeCompatible)
        val unsupportedSampled = tcpShortlist.size + udpShortlist.size - compatibleTcp.size - compatibleUdp.size

        if (compatibleTcp.isEmpty()) {
            val reserve = diverseShortlist(compatibleUdp, cap).map { udpFallback(it) }
            val warning = when {
                reserve.isEmpty() -> "No sampled candidate could be converted to a supported Concord runtime profile; the previous active list was preserved."
                else -> "No locally compatible TCP config passed preflight. Compatible UDP/QUIC candidates are retained as unverified fallbacks."
            }
            return@coroutineScope NodeSelectionResult(
                selected = reserve,
                summary = "Locally compatible: ${compatibleTcp.size} TCP and ${compatibleUdp.size} UDP/QUIC from ${tcpShortlist.size + udpShortlist.size} sampled configs; ${unsupportedSampled} unsupported config(s) skipped. Found ${reserve.size} unverified UDP/QUIC fallback(s).",
                warning = warning
            )
        }

        // Probe disjoint, evenly sampled batches. Usually one batch is enough; if fewer than
        // 60 candidates respond, expand to at most three batches (720 TCP nodes) so sparse feeds
        // still have a chance to supply 30 useful nodes without serially scanning thousands.
        val sampledFingerprints = HashSet<String>()
        val quickReachable = ArrayList<Pair<ParsedNode, HealthChecker.ProbeSample>>()
        var scannedTcpCount = 0
        var batchCount = 0
        while (batchCount < 3 && scannedTcpCount < compatibleTcp.size && quickReachable.size < 60) {
            val remaining = compatibleTcp.filterNot { node ->
                val key = node.fingerprint.ifBlank { "${node.protocol}:${node.host}:${node.port}" }
                key in sampledFingerprints
            }
            if (remaining.isEmpty()) break
            val batch = diverseShortlist(remaining, scanLimit)
            batch.forEach { node ->
                sampledFingerprints += node.fingerprint.ifBlank { "${node.protocol}:${node.host}:${node.port}" }
            }
            val batchResults = probeAll(
                nodes = batch,
                samples = 1,
                concurrency = 24,
                timeoutMs = 1_400
            )
            quickReachable += batchResults.mapNotNull { bundle ->
                bundle.samples.firstOrNull()?.takeIf { it.success && it.rttMs != null }?.let { bundle.node to it }
            }
            scannedTcpCount += batch.size
            batchCount++
        }
        val rankedReachable = quickReachable.distinctBy { it.first.fingerprint }
            .sortedWith(
                compareBy<Pair<ParsedNode, HealthChecker.ProbeSample>> { it.second.rttMs ?: Int.MAX_VALUE }
                    .thenBy { it.second.dnsMs ?: Int.MAX_VALUE }
            )

        if (rankedReachable.isEmpty()) {
            val reserve = diverseShortlist(compatibleUdp, cap).map { udpFallback(it) }
            val warning = if (reserve.isNotEmpty()) {
                "No TCP endpoint passed the quick check. UDP/QUIC nodes were kept as unverified alternatives; the previous working list should not be treated as broken."
            } else {
                "No TCP endpoint passed the quick check. The previous active server list was preserved to avoid deleting working nodes during a temporary network block."
            }
            return@coroutineScope NodeSelectionResult(
                selected = reserve,
                summary = "Quick scan: 0/${scannedTcpCount} locally compatible TCP endpoints reachable from ${compatibleTcp.size}; ${unsupportedSampled} sampled config(s) unsupported; found ${reserve.size} UDP/QUIC fallback candidate(s).",
                warning = warning
            )
        }

        // Re-test more than the final cap so one transient failure does not leave fewer than
        // 30 entries when other candidates are available.
        val confirmPool = rankedReachable.take(60).map { it.first }
        val confirmed = probeAll(
            nodes = confirmPool,
            samples = 2,
            concurrency = 12,
            timeoutMs = 1_700
        )
        val testedAt = System.currentTimeMillis()
        val rankedTcp = confirmed.mapNotNull { bundle -> toSelectedNode(bundle, testedAt) }
            .sortedWith(
                compareByDescending<SelectedNode> { score(it) }
                    .thenBy { it.latencyMs ?: Int.MAX_VALUE }
                    .thenBy { it.jitterMs ?: Int.MAX_VALUE }
            )

        if (rankedTcp.isEmpty()) {
            val reserve = diverseShortlist(compatibleUdp, cap).map { udpFallback(it) }
            val warning = if (reserve.isNotEmpty()) {
                "TCP endpoints failed the confirmation pass. UDP/QUIC alternatives are retained but not labeled verified."
            } else {
                "TCP endpoints failed the confirmation pass. Existing active nodes were preserved; refresh or test again on another network."
            }
            return@coroutineScope NodeSelectionResult(
                selected = reserve,
                summary = "Confirmation: 0/${confirmPool.size} TCP endpoints passed after scanning ${scannedTcpCount}/${compatibleTcp.size}; ${unsupportedSampled} sampled config(s) unsupported; found ${reserve.size} UDP/QUIC fallback candidate(s).",
                warning = warning
            )
        }

        val udpReserveCount = if (compatibleUdp.isEmpty()) {
            0
        } else if (rankedTcp.size >= cap) {
            minOf(5, cap / 6)
        } else {
            minOf(5, cap - rankedTcp.size)
        }
        val udpReserve = diverseShortlist(compatibleUdp, udpReserveCount)
        val tcpLimit = (cap - udpReserve.size).coerceAtLeast(0)
        val selected = rankedTcp.take(tcpLimit) + udpReserve.map { udpFallback(it) }
        val udpNote = if (udpReserve.isNotEmpty()) {
            " ${udpReserve.size} UDP/QUIC fallback(s) retained without claiming a TCP test."
        } else ""
        NodeSelectionResult(
            selected = selected.take(cap),
            summary = "Scanned ${scannedTcpCount}/${compatibleTcp.size} Concord-compatible TCP candidates (${tcpNodes.size} TCP candidates total); ${unsupportedSampled} unsupported sampled config(s) skipped; confirmed ${rankedTcp.size}; top-ranked ${rankedTcp.size} plus ${udpReserve.size} UDP/QUIC fallback candidate(s); maximum 30 per source.$udpNote"
        )
    }

    private suspend fun probeAll(
        nodes: List<ParsedNode>,
        samples: Int,
        concurrency: Int,
        timeoutMs: Int
    ): List<ProbeBundle> = coroutineScope {
        val semaphore = Semaphore(concurrency.coerceIn(1, 32))
        nodes.map { node ->
            async {
                semaphore.withPermit {
                    val results = ArrayList<HealthChecker.ProbeSample>(samples)
                    repeat(samples) {
                        try {
                            results += tcpProbe(node.host, node.port, timeoutMs)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            results += HealthChecker.ProbeSample(
                                success = false,
                                rttMs = null,
                                error = error.javaClass.simpleName
                            )
                        }
                    }
                    ProbeBundle(node, results)
                }
            }
        }.awaitAll()
    }

    private fun toSelectedNode(bundle: ProbeBundle, testedAt: Long): SelectedNode? {
        val successful = bundle.samples.filter { it.success && it.rttMs != null }
        if (successful.isEmpty()) return null
        val rtts = successful.mapNotNull { it.rttMs }
        val latency = rtts.average().toInt().coerceAtLeast(1)
        val jitter = if (rtts.size >= 2) {
            rtts.zipWithNext { a, b -> abs(a - b) }.average().toInt()
        } else 0
        val loss = ((bundle.samples.size - successful.size).toFloat() / bundle.samples.size) * 100f
        val dns = successful.mapNotNull { it.dnsMs }.takeIf { it.isNotEmpty() }?.average()?.toInt()
        val status = if (
            successful.size == bundle.samples.size &&
            latency <= 650 &&
            jitter <= 180
        ) "HEALTHY" else "DEGRADED"
        val stability = (
            (100f - loss) * 0.35f +
                (100f - jitter / 3f).coerceIn(0f, 100f) * 0.35f +
                (100f - (dns ?: 500) / 20f).coerceIn(0f, 100f) * 0.30f
            ).coerceIn(0f, 100f)
        val successRate = successful.size.toFloat() / bundle.samples.size * 100f
        val rationale = "TCP handshake: ${latency}ms; DNS: ${dns ?: -1}ms; loss: ${loss.toInt()}%; samples: ${bundle.samples.size}"
        return SelectedNode(
            node = bundle.node,
            wasTested = true,
            healthStatus = status,
            latencyMs = latency,
            jitterMs = jitter,
            packetLossPct = loss,
            dnsMs = dns,
            stabilityScore = stability,
            successRate = successRate,
            rationale = rationale,
            testedAt = testedAt
        )
    }

    private fun score(node: SelectedNode): Float {
        val latency = (100f - (node.latencyMs ?: 1_500) / 15f).coerceIn(0f, 100f)
        val jitter = (100f - (node.jitterMs ?: 500) / 4f).coerceIn(0f, 100f)
        val loss = (100f - (node.packetLossPct ?: 100f)).coerceIn(0f, 100f)
        val dns = (100f - (node.dnsMs ?: 1_000) / 20f).coerceIn(0f, 100f)
        return latency * 0.40f + loss * 0.25f + jitter * 0.15f + dns * 0.10f + node.stabilityScore * 0.10f
    }

    private fun isRuntimeCompatible(node: ParsedNode): Boolean {
        if (node.protocol == ProtocolType.UNKNOWN || node.rawConfig.isBlank()) return false
        return ClashRuntimeConfigBuilder.build(
            rawProxyBlock = node.rawConfig,
            nodeName = node.name,
            dnsPrimary = "1.1.1.1",
            dnsSecondary = "8.8.8.8",
            ipv6Enabled = false
        ) is ClashRuntimeConfigBuilder.Result.Success
    }

    private fun udpFallback(node: ParsedNode) = SelectedNode(
        node = node,
        wasTested = false,
        healthStatus = "UNKNOWN",
        rationale = "UDP/QUIC reserve: TCP preflight skipped; native protocol handshake required."
    )

    private fun usesUdpTransport(node: ParsedNode): Boolean {
        val network = node.network.lowercase()
        return node.protocol.name in setOf("HYSTERIA2", "TUIC", "WIREGUARD") ||
            network.contains("udp") || network.contains("quic")
    }

    private fun diverseShortlist(nodes: List<ParsedNode>, limit: Int): List<ParsedNode> {
        if (nodes.size <= limit) return nodes
        val buckets = nodes.groupBy { "${it.protocol.name}:${it.countryCode}" }
        val total = nodes.size.toDouble()
        val allocations = buckets.mapValues { (_, bucket) ->
            val exact = limit * bucket.size / total
            exact.toInt() to (exact - exact.toInt())
        }
        val targets = allocations.mapValues { it.value.first }.toMutableMap()
        var remaining = limit - targets.values.sum()
        allocations.entries
            .sortedByDescending { it.value.second }
            .forEach { entry ->
                if (remaining > 0) {
                    targets[entry.key] = (targets[entry.key] ?: 0) + 1
                    remaining--
                }
            }

        val result = ArrayList<ParsedNode>(limit)
        for ((key, bucket) in buckets) {
            val count = (targets[key] ?: 0).coerceIn(0, bucket.size)
            if (count == 0) continue
            if (count == bucket.size) {
                result.addAll(bucket)
            } else {
                // Evenly sample within a very large single protocol/country bucket so that
                // late entries are not ignored just because the feed is ordered by provider.
                val step = bucket.size.toDouble() / count
                repeat(count) { index ->
                    val selectedIndex = ((index + 0.5) * step).toInt().coerceIn(0, bucket.lastIndex)
                    result += bucket[selectedIndex]
                }
            }
        }
        return result.take(limit)
    }
}
