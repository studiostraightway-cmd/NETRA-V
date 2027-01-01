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
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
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
                rawConfig = "vless://123e4567-e89b-12d3-a456-426614174000@edge-$index.example:${2_000 + index}?encryption=none&security=tls&sni=cdn.example&type=grpc&serviceName=netra",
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
        assertTrue(result.summary.contains("maximum 30 per source"))
    }

    @Test
    fun expandsToNextEvenlySampledBatchWhenFirstBatchFindsTooFewReachableNodes() = runBlocking {
        val candidates = (1..5).map { index ->
            ParsedNode(
                name = "Sparse candidate $index",
                protocol = ProtocolType.VLESS,
                host = "sparse-$index.example",
                port = 8_000 + index,
                credential = "123e4567-e89b-12d3-a456-426614174000",
                rawConfig = "vless://123e4567-e89b-12d3-a456-426614174000@sparse-$index.example:${8_000 + index}?security=tls&sni=cdn.example",
                countryCode = "DE",
                fingerprint = "sparse-$index"
            )
        }
        val selector = FastNodeSelector(
            maxActivePerSource = 1,
            maxScanCandidates = 1,
            tcpProbe = { _, port, _ ->
                if (port == 8_004) {
                    HealthChecker.ProbeSample(success = true, rttMs = 12, dnsMs = 2)
                } else {
                    HealthChecker.ProbeSample(success = false, rttMs = null, error = "blocked")
                }
            }
        )

        val result = selector.select(candidates)

        assertEquals(1, result.selected.size)
        assertEquals("Sparse candidate 4", result.selected.single().node.name)
        assertTrue(result.selected.single().wasTested)
        assertTrue(result.summary.contains("Scanned 3/5"))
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
                rawConfig = "vless://123e4567-e89b-12d3-a456-426614174000@edge-$index.example:${1_000 + index}?encryption=none&security=tls&sni=cdn.example&type=grpc&serviceName=netra",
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
    fun unsupportedEngineTransportIsRemovedBeforeNetworkProbe() = runBlocking {
        val unsupported = ParsedNode(
            name = "Unsupported XHTTP",
            protocol = ProtocolType.VLESS,
            host = "edge.example",
            port = 443,
            credential = "123e4567-e89b-12d3-a456-426614174000",
            tlsEnabled = true,
            network = "xhttp",
            rawConfig = "vless://123e4567-e89b-12d3-a456-426614174000@edge.example:443?security=tls&type=xhttp",
            fingerprint = "unsupported-xhttp"
        )
        val selector = FastNodeSelector(
            tcpProbe = { _, _, _ ->
                throw AssertionError("Engine-incompatible config must be rejected before any network probe")
            }
        )

        val result = selector.select(listOf(unsupported))

        assertTrue(result.selected.isEmpty())
        assertNotNull(result.warning)
        assertTrue(result.summary.contains("unsupported config"))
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
                rawConfig = if (index % 2 == 0) "hysteria2://password@udp-$index.example:443?sni=cdn.example" else "tuic://123e4567-e89b-12d3-a456-426614174000:password@udp-$index.example:443?sni=cdn.example&alpn=h3",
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
                rawConfig = "trojan://password@blocked.example:443?sni=blocked.example",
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
