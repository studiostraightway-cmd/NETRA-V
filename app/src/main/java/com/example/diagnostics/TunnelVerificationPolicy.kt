package com.example.diagnostics

/**
 * A TUN descriptor or a native "connected" event alone is not proof of usable VPN egress.
 * PASS requires a real public-IP request through Concord's local SOCKS inbound.
 */
data class TunnelVerificationResult(
    val status: String,
    val summary: String
)

object TunnelVerificationPolicy {
    fun evaluate(
        tunActive: Boolean,
        engineConnected: Boolean,
        killSwitchHoldMode: Boolean,
        socksPort: Int?,
        tunneledEgressIp: String?
    ): TunnelVerificationResult = when {
        killSwitchHoldMode -> TunnelVerificationResult(
            "WARN",
            "Kill Switch hold mode is intentionally blocking traffic; no tunnel egress was expected."
        )
        !tunActive -> TunnelVerificationResult(
            "WARN",
            "No active Android TUN interface; tunnel egress was not tested."
        )
        !engineConnected -> TunnelVerificationResult(
            "FAIL",
            "The Android TUN exists, but Concord has not confirmed a native connection."
        )
        socksPort == null || socksPort !in 1024..65535 -> TunnelVerificationResult(
            "FAIL",
            "Concord reports connected, but the configured local SOCKS port is invalid."
        )
        tunneledEgressIp.isNullOrBlank() -> TunnelVerificationResult(
            "FAIL",
            "Concord reports connected, but a real request through its SOCKS egress failed."
        )
        else -> TunnelVerificationResult(
            "PASS",
            "A public-IP request succeeded through Concord SOCKS. This proves one tunneled request only; it does not prove all-app routing or DNS-leak absence."
        )
    }
}
