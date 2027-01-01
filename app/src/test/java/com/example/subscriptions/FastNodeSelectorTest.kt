package com.example.subscriptions

import com.example.configuration.ParsedNode
import com.example.configuration.ProtocolType
import com.example.network.HealthChecker
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FastNodeSelectorTest {

    @Test
    fun keepsAtMostThirtyAndRanksTcpNodesByMeasuredHandshakeLatency() = runBlocking {
        val candidates = (1..75).map { index ->
            ParsedNode(
                name = "TCP node $index",
                protocol = ProtocolType.VLESS,
                host = "edge-$index.example",
                port = 1_000 + index,
                credential = "123e4567-e89b-12d3-a456-426614174000",
                rawConfig = "vless://edge-$index",
                countryCode = if (index % 2 == 0) "DE" else "NL",
                fingerprint = "tcp-$index"
            )
        }
        val selector = FastNodeSelector(
            tcpProbe = { _, port, _ ->
                val latency = port - 1_000
                HealthChecker.ProbeSample(success = true, rttMs = latency, dnsMs = 4)
            }
        )

        val result = selector.select(candidates)

        assertEquals(30, result.selected.size)
        assertTrue(result.selected.all { it.wasTested })
        assertTrue(result.selected.zipWithNext().all { (a, b) ->
            (a.latencyMs ?: Int.MAX_VALUE) <= (b.latencyMs ?: Int.MAX_VALUE)
        })
        assertTrue(result.summary.contains("maximum 30"))
    }

    @Test
    fun samplesEvenlyAcrossLargeSingleProtocolCountryBucket() = runBlocking {
        val candidates = (1..1_000).map { index ->
            ParsedNode(
                name = "TCP node $index",
                protocol = ProtocolType.VLESS,
                host = "edge-$index.example",
                port = 2_000 + index,
                credential = "123e4567-e89b-12d3-a456-426614174000",
                rawConfig = "vless://edge-$index",
                countryCode = "DE",
                fingerprint = "single-bucket-$index"
            )
        }
        val selector = FastNodeSelector(
            maxScanCandidates = 240,
            tcpProbe = { _, port, _ ->
                val index = port - 2_000
                HealthChecker.ProbeSample(
                    success = true,
                    rttMs = kotlin.math.abs(index - 950) + 1,
                    dnsMs = 5
                )
            }
        )

        val result = selector.select(candidates)

        assertEquals(30, result.selected.size)
        assertTrue(result.selected.any {
            it.node.name.substringAfterLast(" ").toIntOrNull()?.let { index -> index in 930..970 } == true
        })
        assertTrue(result.summary.contains("Scanned 240/1000"))
    }

    @Test
    fun retainsUdpQuicAsUnverifiedFallbackInsteadOfFailingThemWithTcpProbe() = runBlocking {
        val candidates = (1..40).map { index ->
            ParsedNode(
                name = "UDP node $index",
                protocol = if (index % 2 == 0) ProtocolType.HYSTERIA2 else ProtocolType.TUIC,
                host = "udp-$index.example",
                port = 443,
                credential = "uuid:secret",
                network = "udp",
                tlsEnabled = true,
                rawConfig = "udp-node-$index",
                fingerprint = "udp-$index"
            )
        }
        val selector = FastNodeSelector(
            tcpProbe = { _, _, _ ->
                throw AssertionError("UDP/QUIC candidates must not be judged by a TCP-only probe")
            }
        )

        val result = selector.select(candidates)

        assertEquals(30, result.selected.size)
        assertTrue(result.selected.all { !it.wasTested && it.healthStatus == "UNKNOWN" })
        assertNotNull(result.warning)
    }

    @Test
    fun preservesPreviousSourceWhenNoTcpCandidatePassesAndNoUdpFallbackExists() = runBlocking {
        val candidates = listOf(
            ParsedNode(
                name = "Blocked TCP",
                protocol = ProtocolType.TROJAN,
                host = "blocked.example",
                port = 443,
                credential = "password",
                tlsEnabled = true,
                rawConfig = "trojan://blocked",
                fingerprint = "blocked-1"
            )
        )
        val selector = FastNodeSelector(
            tcpProbe = { _, _, _ ->
                HealthChecker.ProbeSample(success = false, rttMs = null, error = "timeout")
            }
        )

        val result = selector.select(candidates)

        assertTrue(result.selected.isEmpty())
        assertNotNull(result.warning)
        assertFalse(result.summary.isBlank())
    }
}
