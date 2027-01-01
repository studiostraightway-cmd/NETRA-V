package com.example.network

import com.example.storage.AppSettingsEntity
import com.example.storage.ServerEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BestLocationAdvisorTest {

    private fun server(
        id: Long,
        name: String,
        latency: Int,
        download: Float?,
        success: Float = 95f,
        loss: Float = 0f
    ) = ServerEntity(
        id = id,
        sourceId = 1,
        fingerprint = "fp-$id",
        name = name,
        protocol = "VLESS",
        host = "node$id.example",
        port = 443,
        countryCode = if (id == 1L) "DE" else "NL",
        countryName = if (id == 1L) "Germany" else "Netherlands",
        encryptedRawConfig = "",
        healthStatus = "HEALTHY",
        latencyMs = latency,
        jitterMs = 12,
        packetLossPct = loss,
        downloadMbps = download,
        stabilityScore = 92f,
        successRate = success,
        lastTestedAt = 100L
    )

    @Test
    fun prefersLowerLatencyAndMeasuredSpeedForUnmeteredWifi() {
        val servers = listOf(
            server(1, "Germany", 42, 18f),
            server(2, "Netherlands", 70, 85f)
        )
        val network = NetworkSnapshot(
            isConnected = true,
            transport = TransportType.WIFI,
            hasValidatedInternet = true,
            isMetered = false
        )
        val result = BestLocationAdvisor.recommend(servers, AppSettingsEntity(), network, nowMs = 200L)
        assertNotNull(result)
        assertEquals(2L, result!!.server.id)
        assertTrue(result.score in 0..100)
    }

    @Test
    fun cellularPrioritizesStableLowLossRouteOverRawThroughput() {
        val servers = listOf(
            server(1, "Fast but lossy", 55, 100f, success = 65f, loss = 28f),
            server(2, "Stable", 82, 28f, success = 99f, loss = 0f)
        )
        val network = NetworkSnapshot(
            isConnected = true,
            transport = TransportType.CELLULAR,
            hasValidatedInternet = true,
            isMetered = true
        )
        val result = BestLocationAdvisor.recommend(servers, AppSettingsEntity(), network, nowMs = 200L)
        assertNotNull(result)
        assertEquals(2L, result!!.server.id)
    }

    @Test
    fun unknownUntestedNodesAreNotPresentedAsRecommendations() {
        val untested = ServerEntity(
            sourceId = 1,
            fingerprint = "unknown",
            name = "Untested",
            protocol = "VLESS",
            host = "unknown.example",
            port = 443,
            encryptedRawConfig = ""
        )
        val result = BestLocationAdvisor.recommend(
            listOf(untested),
            AppSettingsEntity(),
            NetworkSnapshot(isConnected = true, transport = TransportType.WIFI),
            nowMs = 200L
        )
        assertNull(result)
    }

    @Test
    fun previouslySuccessfulUdpNodeCanRemainAnUnverifiedFallbackRecommendation() {
        val previouslyConnected = server(4, "Prior node", 120, null).copy(
            protocol = "HYSTERIA2",
            healthStatus = "UNKNOWN",
            latencyMs = null,
            isLastSuccessful = true
        )
        val result = BestLocationAdvisor.recommend(
            listOf(previouslyConnected),
            AppSettingsEntity(),
            NetworkSnapshot(isConnected = true, transport = TransportType.CELLULAR, isMetered = true),
            nowMs = 200L
        )
        assertNotNull(result)
        assertEquals(BestLocationRecommendation.Evidence.PREVIOUSLY_CONNECTED, result!!.evidence)
    }
}
