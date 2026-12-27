package com.example.network

import com.example.storage.ServerEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartSelectorConnectTest {

    private fun server(
        id: Long,
        health: String = "HEALTHY",
        score: Float = 80f,
        testedAt: Long = 90_000L,
        valid: Boolean = true,
        cooldown: Long = 0L,
        lastSuccessful: Boolean = false
    ) = ServerEntity(
        id = id,
        sourceId = 1,
        fingerprint = "fp-$id",
        name = "node-$id",
        protocol = "VLESS",
        host = "node$id.example.org",
        port = 443,
        encryptedRawConfig = "encrypted",
        isValid = valid,
        healthStatus = health,
        latencyMs = if (health == "UNKNOWN") null else 100,
        stabilityScore = score,
        successRate = score,
        lastTestedAt = testedAt,
        cooldownUntil = cooldown,
        isLastSuccessful = lastSuccessful
    )

    @Test
    fun freshSelectionIgnoresStaleAndFutureMeasurements() {
        val now = 100_000L
        val fresh = server(1, score = 70f, testedAt = 95_000L)
        val staleBest = server(2, score = 99f, testedAt = 1_000L)
        val future = server(3, score = 100f, testedAt = 101_000L)

        val picked = SmartSelector.selectFreshBest(
            servers = listOf(staleBest, future, fresh),
            weights = SmartSelector.Weights(),
            freshnessWindowMs = 10_000L,
            nowMs = now
        )

        assertEquals(1L, picked?.server?.id)
    }

    @Test
    fun freshSelectionReturnsNullWhenNoServerHasFreshMeasurements() {
        val picked = SmartSelector.selectFreshBest(
            servers = listOf(server(1, testedAt = 1_000L)),
            weights = SmartSelector.Weights(),
            freshnessWindowMs = 5_000L,
            nowMs = 100_000L
        )
        assertNull(picked)
    }

    @Test
    fun probeCandidatesAreBoundedAndPrioritizeSelectedAndLastSuccessfulNodes() {
        val now = 100_000L
        val pool = listOf(
            server(1, score = 99f),
            server(2, score = 80f, lastSuccessful = true),
            server(3, score = 75f),
            server(4, score = 100f, valid = false),
            server(5, score = 100f, cooldown = now + 30_000L),
            server(6, score = 70f),
            server(7, score = 65f)
        )

        val candidates = SmartSelector.probeCandidates(
            servers = pool,
            currentServerId = 3L,
            limit = 3,
            nowMs = now
        )

        assertEquals(listOf(3L, 2L, 1L), candidates.map { it.id })
        assertTrue(candidates.all { it.isValid && it.cooldownUntil <= now })
        assertEquals(3, candidates.size)
    }

    @Test
    fun udpFallbackOnlySelectsUnverifiedUdpNodesAfterTcpCandidatesFail() {
        val udp = server(1, health = "UNKNOWN", testedAt = 100_000L).copy(
            protocol = "HYSTERIA2",
            selectionRationale = SmartSelector.UDP_DNS_VALIDATED_MARKER
        )
        val wireguard = server(2, health = "UNKNOWN", testedAt = 100_000L).copy(
            protocol = "WIREGUARD",
            selectionRationale = SmartSelector.UDP_DNS_VALIDATED_MARKER
        )
        val tcpUnknown = server(3, health = "UNKNOWN", testedAt = 100_000L)
        val invalidUdp = udp.copy(id = 4, isValid = false)
        val coolingUdp = udp.copy(id = 5, cooldownUntil = 200_000L)

        val picked = SmartSelector.selectUnverifiedUdpFallback(
            servers = listOf(tcpUnknown, invalidUdp, coolingUdp, wireguard, udp),
            currentServerId = 2L,
            nowMs = 100_000L
        )

        assertEquals(2L, picked?.id)
        assertNull(
            SmartSelector.selectUnverifiedUdpFallback(
                servers = listOf(udp.copy(selectionRationale = "DNS failed")),
                nowMs = 100_000L
            )
        )
        assertTrue(SmartSelector.isUdpNative(udp))
        assertFalse(SmartSelector.isUdpNative(tcpUnknown))
    }

    @Test
    fun probeCandidatesStillAllowUnknownNodesToBeTested() {
        val unknown = server(1, health = "UNKNOWN", testedAt = 0L)
        val candidates = SmartSelector.probeCandidates(
            servers = listOf(unknown),
            nowMs = 100_000L
        )
        assertEquals(1, candidates.size)
        assertFalse(SmartSelector.scoreServer(unknown, SmartSelector.Weights()).eligible)
    }
}
