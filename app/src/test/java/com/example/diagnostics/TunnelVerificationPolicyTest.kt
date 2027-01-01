package com.example.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Test

class TunnelVerificationPolicyTest {
    @Test
    fun passRequiresNativeConnectionAndSuccessfulSocksEgress() {
        val result = TunnelVerificationPolicy.evaluate(
            tunActive = true,
            engineConnected = true,
            killSwitchHoldMode = false,
            socksPort = 1080,
            tunneledEgressIp = "203.0.113.20"
        )
        assertEquals("PASS", result.status)
        assertEquals(true, result.summary.contains("one tunneled request only"))
    }

    @Test
    fun tunWithoutNativeConnectionCannotPass() {
        val result = TunnelVerificationPolicy.evaluate(
            tunActive = true,
            engineConnected = false,
            killSwitchHoldMode = false,
            socksPort = 1080,
            tunneledEgressIp = "203.0.113.20"
        )
        assertEquals("FAIL", result.status)
    }

    @Test
    fun nativeConnectedWithoutSocksEgressCannotPass() {
        val result = TunnelVerificationPolicy.evaluate(
            tunActive = true,
            engineConnected = true,
            killSwitchHoldMode = false,
            socksPort = 1080,
            tunneledEgressIp = null
        )
        assertEquals("FAIL", result.status)
    }

    @Test
    fun killSwitchHoldIsNotReportedAsConnectedOrBrokenTunnel() {
        val result = TunnelVerificationPolicy.evaluate(
            tunActive = true,
            engineConnected = false,
            killSwitchHoldMode = true,
            socksPort = 1080,
            tunneledEgressIp = null
        )
        assertEquals("WARN", result.status)
        assertEquals(true, result.summary.contains("intentionally blocking"))
    }

    @Test
    fun disconnectedDeviceDoesNotClaimTunnelFailure() {
        val result = TunnelVerificationPolicy.evaluate(
            tunActive = false,
            engineConnected = false,
            killSwitchHoldMode = false,
            socksPort = null,
            tunneledEgressIp = null
        )
        assertEquals("WARN", result.status)
    }
}
