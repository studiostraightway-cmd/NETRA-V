package com.example.security

/**
 * Defines strict tunnel routing and fail-closed Kill Switch rules applied by YaldaVpnService.
 */
data class KillSwitchConfig(
    val killSwitchEnabled: Boolean,
    val dnsProtectionEnabled: Boolean,
    val ipv6Policy: String, // "BLOCK", "TUNNEL", "ALLOW"
    val routingMode: String, // "RULE_BASED", "GLOBAL", "BYPASS_LAN"
    val bypassPackages: List<String> = emptyList()
)

data class KillSwitchState(
    val active: Boolean,
    val trafficBlockedDuringRecovery: Boolean,
    val ipv6Blocked: Boolean,
    val dnsForcedInsideTunnel: Boolean,
    val note: String
)

object KillSwitchPolicy {

    fun evaluate(
        config: KillSwitchConfig,
        tunnelActive: Boolean,
        isRecovering: Boolean
    ): KillSwitchState {
        val blockDuringRecovery = config.killSwitchEnabled && isRecovering
        val active = config.killSwitchEnabled && (tunnelActive || isRecovering)
        return KillSwitchState(
            active = active,
            trafficBlockedDuringRecovery = blockDuringRecovery,
            ipv6Blocked = config.ipv6Policy.equals("BLOCK", ignoreCase = true),
            dnsForcedInsideTunnel = config.dnsProtectionEnabled,
            note = when {
                blockDuringRecovery -> "Kill Switch holding fail-closed route during recovery."
                active -> "Kill Switch armed. Direct fallback routes blocked."
                config.killSwitchEnabled -> "Kill Switch enabled (arms when tunnel starts; system Always-on VPN recommended for OS-level enforcement)."
                else -> "Kill Switch disabled — traffic may fall back directly on disconnect."
            }
        )
    }

    /**
     * Parses comma/newline-separated package names safely for split tunneling.
     */
    fun parseBypassPackages(raw: String): List<String> {
        val pkgRegex = Regex("""^[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z][a-zA-Z0-9_]*)+$""")
        return raw.split(",", "\n", ";", " ")
            .map { it.trim() }
            .filter { it.isNotEmpty() && pkgRegex.matches(it) }
            .distinct()
    }
}
