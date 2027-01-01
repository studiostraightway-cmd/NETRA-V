package com.example.network

import com.example.storage.AppSettingsEntity
import com.example.storage.ServerEntity
import kotlin.math.roundToInt

/**
 * Configurable, normalized multi-criteria Smart Server Selection Engine.
 * Default weights: Stability 30%, Latency 25%, Packet Loss 20%, Speed 15%, History 10%.
 * Includes cooldown protection, anti-flapping hysteresis, and transparent rationale output.
 */
object SmartSelector {

    data class Weights(
        val stability: Float = 30f,
        val latency: Float = 25f,
        val packetLoss: Float = 20f,
        val speed: Float = 15f,
        val history: Float = 10f
    ) {
        fun normalized(): Weights {
            val total = (stability + latency + packetLoss + speed + history).coerceAtLeast(0.001f)
            return Weights(
                stability = stability / total,
                latency = latency / total,
                packetLoss = packetLoss / total,
                speed = speed / total,
                history = history / total
            )
        }

        companion object {
            fun fromSettings(s: AppSettingsEntity): Weights = Weights(
                stability = s.weightStability.coerceAtLeast(0f),
                latency = s.weightLatency.coerceAtLeast(0f),
                packetLoss = s.weightPacketLoss.coerceAtLeast(0f),
                speed = s.weightSpeed.coerceAtLeast(0f),
                history = s.weightHistory.coerceAtLeast(0f)
            )
        }
    }

    data class ScoredServer(
        val server: ServerEntity,
        val score: Float,
        val rationale: String,
        val eligible: Boolean
    )

    fun scoreServer(
        server: ServerEntity,
        weights: Weights,
        nowMs: Long = System.currentTimeMillis(),
        networkProfile: String = "AUTO"
    ): ScoredServer {
        val w = weights.normalized()

        if (!server.isValid) {
            return ScoredServer(server, 0f, "Excluded: invalid config", eligible = false)
        }
        if (!isAllowedForNetworkProfile(server, networkProfile)) {
            return ScoredServer(server, 0f, "Excluded: UDP/QUIC is disabled by TCP-only mode", eligible = false)
        }
        if (server.healthStatus == "UNREACHABLE" && !server.isLastSuccessful) {
            return ScoredServer(server, 0f, "Excluded: unreachable on last probe", eligible = false)
        }
        if (server.cooldownUntil > nowMs) {
            val secsLeft = ((server.cooldownUntil - nowMs) / 1000L).coerceAtLeast(1L)
            return ScoredServer(server, 0f, "Cooling down after failure (${secsLeft}s left)", eligible = false)
        }
        if (server.healthStatus == "UNKNOWN" && server.latencyMs == null && !server.isLastSuccessful) {
            return ScoredServer(server, 0f, "Untested — probe required before ranking", eligible = false)
        }

        val stabilityNorm = server.stabilityScore.coerceIn(0f, 100f)
        val latencyNorm = server.latencyMs?.let { rtt ->
            // 0ms -> 100, 1000ms+ -> 0
            (100f - (rtt.toFloat() / 10f)).coerceIn(0f, 100f)
        } ?: if (server.isLastSuccessful) 55f else 0f
        val lossNorm = server.packetLossPct?.let { (100f - it).coerceIn(0f, 100f) } ?: 50f
        val speedNorm = server.downloadMbps?.let { (it * 2f).coerceIn(0f, 100f) } ?: 45f // Neutral until user runs speed test
        val historyNorm = server.successRate.coerceIn(0f, 100f)

        val rawScore = (
            stabilityNorm * w.stability +
                latencyNorm * w.latency +
                lossNorm * w.packetLoss +
                speedNorm * w.speed +
                historyNorm * w.history
            )
        val restrictedPenalty = if (
            networkProfile.equals("RESTRICTED", ignoreCase = true) && isUdpFirst(server)
        ) 18f else 0f
        val totalScore = (rawScore - restrictedPenalty).coerceIn(0f, 100f)

        val reasons = mutableListOf<String>()
        if (restrictedPenalty > 0f) reasons.add("UDP/QUIC deprioritized for restricted networks")
        server.latencyMs?.let { reasons.add("${it}ms RTT") }
        server.jitterMs?.let { if (it <= 25) reasons.add("low jitter (${it}ms)") }
        server.packetLossPct?.let { reasons.add("${it.roundToInt()}% loss") }
        if (server.successRate >= 80f) reasons.add("${server.successRate.roundToInt()}% uptime")
        if (server.isLastSuccessful) reasons.add("last successful")
        val rationale = "Score ${totalScore.roundToInt()}/100 — " + reasons.joinToString(", ").ifEmpty { "baseline metrics" }

        return ScoredServer(
            server = server.copy(compositeScore = totalScore, selectionRationale = rationale),
            score = totalScore,
            rationale = rationale,
            eligible = true
        )
    }

    /**
     * Picks the best eligible server, applying hysteresis to prevent rapid flapping
     * unless the candidate meaningfully outperforms the current server by >= [minImprovementMargin].
     */
    fun selectBest(
        servers: List<ServerEntity>,
        weights: Weights,
        countryFilter: String? = null,
        protocolFilter: String? = null,
        currentServerId: Long? = null,
        minImprovementMargin: Float = 8f,
        nowMs: Long = System.currentTimeMillis(),
        networkProfile: String = "AUTO"
    ): ScoredServer? {
        val candidates = servers
            .asSequence()
            .filter { countryFilter.isNullOrBlank() || it.countryCode.equals(countryFilter, true) }
            .filter { protocolFilter.isNullOrBlank() || it.protocol.equals(protocolFilter, true) }
            .map { scoreServer(it, weights, nowMs, networkProfile) }
            .filter { it.eligible }
            .sortedByDescending { it.score }
            .toList()

        val top = candidates.firstOrNull() ?: return null
        if (currentServerId != null) {
            val current = candidates.firstOrNull { it.server.id == currentServerId }
            if (current != null && (top.score - current.score) < minImprovementMargin) {
                return current.copy(rationale = "${current.rationale} (retained to avoid flapping)")
            }
        }
        return top
    }

    fun isUdpFirst(server: ServerEntity): Boolean {
        val protocol = server.protocol.trim().uppercase()
        if (protocol in setOf("HYSTERIA", "HYSTERIA2", "TUIC", "WIREGUARD", "MASQUE", "SHADOWQUIC")) {
            return true
        }
        val network = server.network.trim().lowercase()
        return network == "udp" || network.contains("udp") || network.contains("quic")
    }

    fun isAllowedForNetworkProfile(server: ServerEntity, profile: String): Boolean =
        !profile.equals("TCP_ONLY", ignoreCase = true) || !isUdpFirst(server)

    fun cooldownForFailures(consecutiveFailures: Int, nowMs: Long = System.currentTimeMillis()): Long {
        val seconds = when (consecutiveFailures) {
            0 -> 0L
            1 -> 30L
            2 -> 90L
            3 -> 300L
            else -> 900L // max 15 min
        }
        return nowMs + seconds * 1000L
    }
}
