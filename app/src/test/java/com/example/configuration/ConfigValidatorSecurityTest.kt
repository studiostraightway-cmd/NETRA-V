package com.example.configuration

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class ConfigValidatorSecurityTest {

    private fun node(host: String) = ParsedNode(
        name = "test endpoint",
        protocol = ProtocolType.TROJAN,
        host = host,
        port = 443,
        credential = "test-password",
        rawConfig = "test"
    )

    @Test
    fun rejectsPrivateAndSpecialUseIpv4Literals() {
        val blocked = listOf(
            "10.0.0.1",
            "172.16.0.1",
            "192.168.1.1",
            "100.64.0.1",
            "169.254.169.254",
            "192.0.2.10",
            "198.51.100.10",
            "203.0.113.10",
            "224.0.0.1",
            "0177.0.0.1"
        )
        blocked.forEach { host ->
            assertFalse("$host must not be accepted as a public proxy endpoint", ConfigValidator.validate(node(host)).isValid)
        }
    }

    @Test
    fun rejectsLocalAndSpecialUseIpv6Literals() {
        val blocked = listOf(
            "::",
            "::1",
            "fc00::1",
            "fe80::1",
            "2001:db8::1",
            "ff02::1"
        )
        blocked.forEach { host ->
            assertFalse("$host must not be accepted as a public proxy endpoint", ConfigValidator.validate(node(host)).isValid)
        }
    }

    @Test
    fun rejectsLocalHostnamesButAllowsOrdinaryPublicHostnames() {
        val blocked = listOf("localhost", "router.local", "service.internal", "metadata.google.internal")
        blocked.forEach { host ->
            assertFalse("$host must be rejected", ConfigValidator.validate(node(host)).isValid)
        }
        assertTrue(ConfigValidator.validate(node("node.example.org")).isValid)
    }

    @Test
    fun allowsOrdinaryPublicIpv6Literal() {
        assertTrue(ConfigValidator.validate(node("2001:4860:4860::8888")).isValid)
    }

    @Test
    fun rejectsNonCanonicalNumericHostForms() {
        listOf("127.1", "2130706433", "0177.0.0.1").forEach { host ->
            assertFalse("$host must be rejected", ConfigValidator.validate(node(host)).isValid)
        }
    }

    @Test
    fun sharedDnsEndpointPolicyRejectsMappedAndNat64PrivateTargets() {
        val blocked = listOf("127.0.0.1", "10.0.0.1", "::ffff:127.0.0.1", "64:ff9b::a9fe:a9fe")
        blocked.forEach { ip ->
            assertTrue(
                "$ip must be blocked by the shared endpoint policy",
                ConfigValidator.isBlockedEndpointAddress(InetAddress.getByName(ip))
            )
        }
    }

    @Test
    fun sharedDnsEndpointPolicyAllowsPublicAddresses() {
        val public = listOf("1.1.1.1", "2606:4700:4700::1111")
        public.forEach { ip ->
            assertFalse(
                "$ip should remain eligible for a real health probe",
                ConfigValidator.isBlockedEndpointAddress(InetAddress.getByName(ip))
            )
        }
    }

    @Test
    fun rejectsMalformedIpv6Literal() {
        assertFalse(ConfigValidator.validate(node("::::not-ipv6")).isValid)
    }
}
