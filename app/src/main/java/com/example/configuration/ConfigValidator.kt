package com.example.configuration

/**
 * Strictly validates parsed VPN/Proxy nodes before persistence or core handoff.
 * Rejects malformed hosts, invalid ports, unsupported protocols, and incomplete credentials.
 */
object ConfigValidator {

    private val ipv4Pattern = Regex("""^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$""")
    private val hostnamePattern = Regex("""^(?=.{1,253}$)[a-zA-Z0-9]([a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?(\.[a-zA-Z0-9]([a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?)*$""")
    private val uuidPattern = Regex("""^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$""")

    fun validate(node: ParsedNode): ValidationResult {
        val issues = mutableListOf<String>()
        var incomplete = node.isIncomplete

        if (node.protocol == ProtocolType.UNKNOWN) {
            issues.add("Unsupported or unknown protocol")
        }

        val host = node.host.trim().removePrefix("[").removeSuffix("]")
        if (host.isEmpty()) {
            issues.add("Missing server host")
            incomplete = true
        } else if (!isValidHost(host)) {
            issues.add("Invalid hostname or IP address")
        } else if (isLoopbackOrMetadata(host)) {
            issues.add("Suspicious local/metadata server host rejected")
        }

        if (node.port !in 1..65535) {
            issues.add("Port out of valid range (1-65535)")
        }

        when (node.protocol) {
            ProtocolType.VLESS, ProtocolType.VMESS -> {
                if (node.credential.isBlank()) {
                    issues.add("Missing UUID credential")
                    incomplete = true
                } else if (!uuidPattern.matches(node.credential.trim())) {
                    issues.add("Credential is not a valid UUID")
                }
            }
            ProtocolType.TROJAN, ProtocolType.HYSTERIA2 -> {
                if (node.credential.isBlank()) {
                    issues.add("Missing authentication password")
                    incomplete = true
                }
            }
            ProtocolType.SHADOWSOCKS -> {
                if (node.credential.isBlank()) {
                    issues.add("Missing cipher/password credentials")
                    incomplete = true
                }
            }
            ProtocolType.WIREGUARD -> {
                if (node.credential.isBlank()) {
                    issues.add("Missing WireGuard private/public key")
                    incomplete = true
                }
            }
            else -> Unit
        }

        return ValidationResult(
            isValid = issues.isEmpty(),
            isIncomplete = incomplete,
            issues = issues
        )
    }

    /**
     * Checks for abrupt/anomalous changes between previous and newly parsed subscription contents.
     */
    fun detectAnomaly(previousCount: Int, newValidCount: Int, previousBytes: Int, newBytes: Int): String? {
        if (previousCount >= 5 && newValidCount == 0) {
            return "All $previousCount previously valid nodes disappeared in this update."
        }
        if (previousCount >= 5 && newValidCount < (previousCount * 0.4).toInt()) {
            return "Sudden node drop detected ($previousCount -> $newValidCount valid nodes)."
        }
        if (previousBytes > 512 && newBytes > previousBytes * 6) {
            return "Unexpectedly large payload jump (${previousBytes}B -> ${newBytes}B)."
        }
        return null
    }

    private fun isValidHost(host: String): Boolean {
        if (host.contains(':')) {
            // Basic IPv6 sanity check
            return host.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' || it == ':' || it == '.' } &&
                host.count { it == ':' } >= 2
        }
        val ipMatch = ipv4Pattern.matchEntire(host)
        if (ipMatch != null) {
            return ipMatch.groupValues.drop(1).all { it.toIntOrNull() in 0..255 }
        }
        return hostnamePattern.matches(host)
    }

    private fun isLoopbackOrMetadata(host: String): Boolean {
        val h = host.lowercase()
        return h == "localhost" ||
            h.startsWith("127.") ||
            h == "0.0.0.0" ||
            h == "::1" ||
            h == "169.254.169.254" ||
            h.startsWith("169.254.")
    }
}
