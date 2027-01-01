package com.example

import com.example.configuration.ConfigFormat
import com.example.configuration.ConfigNormalizer
import com.example.configuration.ConfigParser
import com.example.configuration.ConfigValidator
import com.example.configuration.ParsedNode
import com.example.configuration.ProtocolType
import com.example.diagnostics.ErrorAnalyzer
import com.example.diagnostics.ExportManager
import com.example.network.AutoRecoveryPolicy
import com.example.network.SmartSelector
import com.example.security.KillSwitchConfig
import com.example.security.KillSwitchPolicy
import com.example.security.LogRedactor
import com.example.storage.ConnectionHistoryEntity
import com.example.storage.ServerEntity
import com.example.subscriptions.SourceFetcher
import com.example.ui.components.OfflineWorldMapData
import com.example.ui.components.ServerMapLocationResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class YaldaUnitTests {

    @Test
    fun parserRecognizesTuicAsUdpProtocolNotAnUnknownNode() {
        val uri = "tuic://123e4567-e89b-12d3-a456-426614174000:secret@edge.example:443" +
            "?congestion_control=bbr&udp_relay_mode=native&sni=cdn.example#TUIC"
        val report = ConfigParser.parse(uri)
        assertEquals(1, report.validNodes.size)
        assertEquals(ProtocolType.TUIC, report.validNodes.first().protocol)
        assertTrue(report.validNodes.first().tlsEnabled)
    }

    @Test
    fun parseClashYaml_extractsValidDeduplicatesAndFlagsInvalid() {
        val yaml = """
            proxies:
              - name: "🇩🇪 Germany Fast"
                type: vless
                server: de.example.com
                port: 443
                uuid: 123e4567-e89b-12d3-a456-426614174000
                network: ws
                tls: true
              - name: "🇩🇪 Germany Duplicate"
                type: vless
                server: de.example.com
                port: 443
                uuid: 123e4567-e89b-12d3-a456-426614174000
                network: ws
                tls: true
              - { name: "🇳🇱 Amsterdam Trojan", type: trojan, server: nl.example.com, port: 443, password: "secret-password-1" }
              - { name: "Bad Loopback", type: trojan, server: 127.0.0.1, port: 443, password: "x" }
              - { name: "Bad Port", type: trojan, server: ok.example.com, port: 99999, password: "x" }
        """.trimIndent()

        val report = ConfigParser.parse(yaml)
        assertEquals(ConfigFormat.CLASH_YAML, report.detectedFormat)
        assertEquals(5, report.extractedNodes.size)
        assertEquals(2, report.validNodes.size)
        assertEquals(1, report.duplicateCount)
        assertEquals(2, report.invalidEntries.size)
        assertEquals("DE", report.validNodes[0].countryCode)
        assertEquals("NL", report.validNodes[1].countryCode)
    }

    @Test
    fun parseUriList_parsesVlessTrojanAndRejectsIncomplete() {
        val uris = """
            vless://123e4567-e89b-12d3-a456-426614174000@us.example.org:443?security=reality&type=tcp#US%20Reality
            trojan://strongpass@fi.example.org:8443#FI%20Helsinki
            vless://not-a-uuid@bad.example.org:443#InvalidUUID
        """.trimIndent()

        val report = ConfigParser.parse(uris)
        assertEquals(ConfigFormat.URI_LIST, report.detectedFormat)
        assertEquals(2, report.validNodes.size)
        assertEquals(1, report.invalidEntries.size)
        assertEquals("US", report.validNodes[0].countryCode)
        assertEquals("FI", report.validNodes[1].countryCode)
    }

    @Test
    fun validator_detectsAnomalyOnSuddenDrop() {
        val warning = ConfigValidator.detectAnomaly(
            previousCount = 20,
            newValidCount = 2,
            previousBytes = 2048,
            newBytes = 2048
        )
        assertNotNull(warning)
        assertNull(ConfigValidator.detectAnomaly(10, 9, 2048, 2000))
    }

    @Test
    fun normalizer_doesNotGuessCountryWhenNoHint() {
        val (code, name) = ConfigNormalizer.inferCountry("Node-Alpha-01")
        assertEquals("UN", code)
        assertEquals("Unknown", name)
    }

    @Test
    fun normalizer_recognizesInternationalFlagAndIsoCountryHints() {
        assertEquals("JP", ConfigNormalizer.inferCountry("🇯🇵 Tokyo Premium").first)
        assertEquals("Brazil", ConfigNormalizer.inferCountry("São Paulo Brazil Node").second)
        assertEquals("BR", ConfigNormalizer.inferCountry("[br] Sao Paulo").first)
        assertEquals("UN", ConfigNormalizer.inferCountry("Node-Alpha-01").first)
    }

    @Test
    fun offlineServerMap_usesExplicitCityOrApproximateCountryAndBundledGeometry() {
        val server = ServerEntity(
            id = 101,
            sourceId = 1,
            fingerprint = "map-test-de",
            name = "Germany node",
            protocol = "VLESS",
            host = "node.example",
            port = 443,
            encryptedRawConfig = "",
            countryCode = "DE",
            countryName = "Germany"
        )
        val countryPoint = ServerMapLocationResolver.resolve(server)
        assertNotNull(countryPoint)
        assertFalse(countryPoint!!.isCityLevel)
        assertEquals("Germany", countryPoint.label)

        val cityPoint = ServerMapLocationResolver.resolve(server.copy(name = "Frankfurt-01"))
        assertNotNull(cityPoint)
        assertTrue(cityPoint!!.isCityLevel)
        assertEquals("Frankfurt", cityPoint.label)
        assertEquals(50.11f, cityPoint.latitude, 0.05f)

        val extendedCountry = ServerMapLocationResolver.resolve(
            server.copy(
                id = 102,
                name = "Tanzania node",
                countryCode = "TZ",
                countryName = "Tanzania"
            )
        )
        assertNotNull(extendedCountry)
        assertFalse(extendedCountry!!.isCityLevel)
        assertEquals("Tanzania", extendedCountry.label)

        assertTrue(OfflineWorldMapData.rings.isNotEmpty())
        assertTrue(OfflineWorldMapData.rings.all { ring ->
            ring.size >= 6 && ring.size % 2 == 0 && ring.indices.all { i ->
                if (i % 2 == 0) ring[i] in -180f..180f else ring[i] in -90f..90f
            }
        })
    }

    @Test
    fun smartSelector_scoresAndAppliesCooldownAndHysteresis() {
        val now = 100_000L
        val fastStable = ServerEntity(
            id = 1, sourceId = 1, fingerprint = "fp1", name = "DE Fast",
            protocol = "VLESS", host = "de.test", port = 443,
            encryptedRawConfig = "", healthStatus = "HEALTHY",
            latencyMs = 45, jitterMs = 8, packetLossPct = 0f,
            stabilityScore = 95f, successRate = 98f, downloadMbps = 40f
        )
        val slowLossy = ServerEntity(
            id = 2, sourceId = 1, fingerprint = "fp2", name = "Slow Node",
            protocol = "TROJAN", host = "slow.test", port = 443,
            encryptedRawConfig = "", healthStatus = "DEGRADED",
            latencyMs = 480, jitterMs = 110, packetLossPct = 35f,
            stabilityScore = 40f, successRate = 60f, downloadMbps = 5f
        )
        val coolingDown = fastStable.copy(id = 3, fingerprint = "fp3", name = "Cooldown", cooldownUntil = now + 30_000L)
        val unreachable = fastStable.copy(id = 4, fingerprint = "fp4", name = "Dead", healthStatus = "UNREACHABLE")

        val best = SmartSelector.selectBest(
            servers = listOf(slowLossy, coolingDown, unreachable, fastStable),
            weights = SmartSelector.Weights(),
            nowMs = now
        )
        assertNotNull(best)
        assertEquals(1L, best!!.server.id)
        assertTrue(best.rationale.contains("45ms"))
        assertFalse(SmartSelector.scoreServer(coolingDown, SmartSelector.Weights(), now).eligible)
        assertFalse(SmartSelector.scoreServer(unreachable, SmartSelector.Weights(), now).eligible)

        // Hysteresis retains slightly lower-scoring current server to avoid flapping
        val closeCompetitor = fastStable.copy(id = 5, fingerprint = "fp5", latencyMs = 38)
        val retained = SmartSelector.selectBest(
            servers = listOf(fastStable, closeCompetitor),
            weights = SmartSelector.Weights(),
            currentServerId = 1L,
            minImprovementMargin = 8f,
            nowMs = now
        )
        assertEquals(1L, retained!!.server.id)
        assertTrue(retained.rationale.contains("retained"))
    }

    @Test
    fun sourceFetcher_blocksHttpAndPrivateSsrfAddresses() {
        val fetcher = SourceFetcher()
        assertNotNull(fetcher.validateUrl("http://example.com/sub.yaml"))
        assertNotNull(fetcher.validateUrl("file:///etc/passwd"))
        assertNotNull(fetcher.validateUrl("https://localhost/sub.yaml"))
        assertNull(fetcher.validateUrl("https://sub.example.org/config.yaml"))

        assertTrue(fetcher.isBlockedAddress(InetAddress.getByName("127.0.0.1")))
        assertTrue(fetcher.isBlockedAddress(InetAddress.getByName("10.0.0.5")))
        assertTrue(fetcher.isBlockedAddress(InetAddress.getByName("192.168.1.10")))
        assertTrue(fetcher.isBlockedAddress(InetAddress.getByName("169.254.169.254")))
        assertTrue(fetcher.isBlockedAddress(InetAddress.getByName("::1")))
        assertFalse(fetcher.isBlockedAddress(InetAddress.getByName("1.1.1.1")))
    }

    @Test
    fun logRedactor_stripsCredentialsUuidsAndTokens() {
        val raw = "vless://123e4567-e89b-12d3-a456-426614174000@1.2.3.4:443 password=SuperSecret123 Bearer abc.def.ghi"
        val redacted = LogRedactor.redact(raw, redactIp = true)
        assertFalse(redacted.contains("SuperSecret123"))
        assertFalse(redacted.contains("123e4567-e89b-12d3-a456-426614174000"))
        assertFalse(redacted.contains("abc.def.ghi"))
        assertTrue(redacted.contains("1.2.x.x"))
    }

    @Test
    fun killSwitchAndAutoRecovery_behaveDeterministically() {
        val ksState = KillSwitchPolicy.evaluate(
            config = KillSwitchConfig(killSwitchEnabled = true, dnsProtectionEnabled = true, ipv6Policy = "BLOCK", routingMode = "RULE_BASED"),
            tunnelActive = false,
            isRecovering = true
        )
        assertTrue(ksState.active)
        assertTrue(ksState.trafficBlockedDuringRecovery)
        assertTrue(ksState.ipv6Blocked)

        val pkgs = KillSwitchPolicy.parseBypassPackages("com.bank.app, invalid!!, org.local.tool")
        assertEquals(listOf("com.bank.app", "org.local.tool"), pkgs)

        val policy = AutoRecoveryPolicy(maxAttempts = 4, baseDelayMs = 2000L, maxDelayMs = 15000L)
        assertEquals(2000L, policy.nextDelayMs(1))
        assertEquals(4000L, policy.nextDelayMs(2))
        assertEquals(8000L, policy.nextDelayMs(3))
        assertEquals(15000L, policy.nextDelayMs(4))
        assertTrue(policy.shouldRetry(3))
        assertFalse(policy.shouldRetry(4))
    }

    @Test
    fun exportManagerAndErrorAnalyzer_produceSanitizedOutputs() {
        val history = listOf(
            ConnectionHistoryEntity(
                id = 1, serverId = 1, serverName = "DE token=secret", protocol = "VLESS",
                countryCode = "DE", startedAt = 1000L, endedAt = 2000L, durationSec = 60L,
                endReason = "USER_DISCONNECT", avgQualityScore = 88.5f
            )
        )
        val csv = ExportManager.historyToCsv(history)
        assertFalse(csv.contains("secret"))
        assertTrue(csv.contains("VLESS"))

        val insight = ErrorAnalyzer.analyze("libconcord.so missing")
        assertEquals("CORE_MISSING", insight.code)
        assertEquals("SOURCE_BLOCKED", ErrorAnalyzer.analyze("Blocked SSRF IP").code)
    }

    @Test
    fun validator_flagsIncompleteNode() {
        val node = ParsedNode(
            name = "Incomplete VLESS",
            protocol = ProtocolType.VLESS,
            host = "example.com",
            port = 443,
            credential = "",
            rawConfig = "vless://@example.com:443"
        )
        val res = ConfigValidator.validate(node)
        assertFalse(res.isValid)
        assertTrue(res.isIncomplete)
    }

    @Test
    fun speedTester_requiresConsentAndComputesMbps() = kotlinx.coroutines.runBlocking {
        val tester = com.example.network.SpeedTester()
        val denied = tester.runBoundedTest(limitMb = 5, userConsented = false)
        assertFalse(denied.success)
        assertEquals(0L, denied.bytesTransferred)
        assertNotNull(denied.error)

        // 1,000,000 bytes in 1.0 second = 8.0 Mbps
        assertEquals(8.0f, com.example.network.SpeedTester.computeMbps(1_000_000L, 1.0), 0.01f)
        assertEquals(0.0f, com.example.network.SpeedTester.computeMbps(0L, 1.0), 0.01f)
    }
}
