package com.example.network

import com.example.storage.AppSettingsEntity
import com.example.storage.ServerEntity

/**
 * Ranks known server routes for the device's current physical network.
 *
 * Location is recommended from observed route quality (RTT/jitter/loss/history and,
 * when available, a user-consented VPN-routed speed test), not from GPS or a guessed
 * geographic distance. TCP-only evidence is never described as a successful VPN tunnel.
 */
data class BestLocationRecommendation(
    val server: ServerEntity,
    val score: Int,
    val network: TransportType,
    val metered: Boolean,
    val evidence: Evidence
) {
    enum class Evidence {
        PREVIOUSLY_CONNECTED,
        TCP_REACHABLE
    }
}

object BestLocationAdvisor {

    fun weightsFor(
        settings: AppSettingsEntity,
        network: NetworkSnapshot
    ): SmartSelector.Weights {
        val base = SmartSelector.Weights.fromSettings(settings)
        val cellularOrMetered = network.transport == TransportType.CELLULAR || network.isMetered

        // Honour the user's sliders, then apply a modest network-aware multiplier.
        // Cellular/metered links favour stability, loss and proven history; unmetered
        // Wi-Fi/Ethernet gives measured throughput and latency somewhat more weight.
        return if (cellularOrMetered) {
            SmartSelector.Weights(
                stability = base.stability * 1.25f,
                latency = base.latency * 1.05f,
                packetLoss = base.packetLoss * 1.30f,
                speed = base.speed * 0.50f,
                history = base.history * 1.15f
            )
        } else if (network.transport == TransportType.WIFI || network.transport == TransportType.ETHERNET) {
            SmartSelector.Weights(
                stability = base.stability,
                latency = base.latency * 1.15f,
                packetLoss = base.packetLoss,
                speed = base.speed * 1.35f,
                history = base.history
            )
        } else {
            base
        }
    }

    fun recommend(
        servers: List<ServerEntity>,
        settings: AppSettingsEntity,
        network: NetworkSnapshot,
        nowMs: Long = System.currentTimeMillis()
    ): BestLocationRecommendation? {
        val best = SmartSelector.selectBest(
            servers = servers,
            weights = weightsFor(settings, network),
            currentServerId = settings.selectedServerId,
            nowMs = nowMs,
            networkProfile = settings.networkProfile
        ) ?: return null

        val server = best.server
        val evidence = if (server.isLastSuccessful) {
            BestLocationRecommendation.Evidence.PREVIOUSLY_CONNECTED
        } else {
            BestLocationRecommendation.Evidence.TCP_REACHABLE
        }
        return BestLocationRecommendation(
            server = server,
            score = best.score.toInt().coerceIn(0, 100),
            network = network.transport,
            metered = network.isMetered,
            evidence = evidence
        )
    }
}
