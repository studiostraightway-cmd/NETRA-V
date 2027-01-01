package com.example.configuration

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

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
            ProtocolType.TROJAN, ProtocolType.HYSTERIA2, ProtocolType.TUIC -> {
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
            if (!host.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' || it == ':' || it == '.' }) {
                return false
            }
            return runCatching { InetAddress.getByName(host) is Inet6Address }.getOrDefault(false)
        }
        val ipMatch = ipv4Pattern.matchEntire(host)
        if (ipMatch != null) {
            return ipMatch.groupValues.drop(1).all { part ->
                val octet = part.toIntOrNull()
                octet != null && octet in 0..255 && part == octet.toString()
            }
        }
        // Reject non-canonical numeric host forms such as 127.1 or 2130706433.
        val labels = host.split('.')
        if (labels.all { label -> label.isNotEmpty() && label.all(Char::isDigit) }) return false
        return hostnamePattern.matches(host)
    }

    /**
     * Shared endpoint policy for parsed literals and DNS answers used by network probes.
     * Returns true for non-public, local, reserved, or special-use addresses.
     */
    fun isBlockedEndpointAddress(address: InetAddress): Boolean {
        if (address.isAnyLocalAddress || address.isLoopbackAddress ||
            address.isLinkLocalAddress || address.isSiteLocalAddress ||
            address.isMulticastAddress
        ) return true

        val bytes = address.address
        if (address is Inet4Address && bytes.size == 4) {
            val a = bytes[0].toInt() and 0xFF
            val b = bytes[1].toInt() and 0xFF
            val c = bytes[2].toInt() and 0xFF
            return a == 0 || a == 10 || a == 127 ||
                a == 100 && b in 64..127 ||
                a == 169 && b == 254 ||
                a == 172 && b in 16..31 ||
                a == 192 && ((b == 0 && (c == 0 || c == 2)) || b == 168) ||
                a == 198 && (b == 18 || b == 19 || b == 51 && c == 100) ||
                a == 203 && b == 0 && c == 113 ||
                a >= 224
        }

        if (address is Inet6Address && bytes.size == 16) {
            val mapped = bytes.take(10).all { it.toInt() == 0 } &&
                (bytes[10].toInt() and 0xFF) == 0xFF &&
                (bytes[11].toInt() and 0xFF) == 0xFF
            val wellKnownNat64 = (bytes[0].toInt() and 0xFF) == 0x00 &&
                (bytes[1].toInt() and 0xFF) == 0x64 &&
                (bytes[2].toInt() and 0xFF) == 0xFF &&
                (bytes[3].toInt() and 0xFF) == 0x9B
            if (mapped || wellKnownNat64) {
                val embeddedV4 = InetAddress.getByAddress(bytes.copyOfRange(12, 16))
                if (isBlockedEndpointAddress(embeddedV4)) return true
            }

            val first = bytes[0].toInt() and 0xFF
            val second = bytes[1].toInt() and 0xFF
            if ((first and 0xFE) == 0xFC) return true // fc00::/7
            if (first == 0x20 && second == 0x01 &&
                (bytes[2].toInt() and 0xFF) == 0x0D &&
                (bytes[3].toInt() and 0xFF) == 0xB8
            ) return true // 2001:db8::/32
            if (first == 0x01 && second == 0x00 &&
                bytes.drop(2).take(6).all { it.toInt() == 0 }
            ) return true // 100::/64 discard-only
        }
        return false
    }

    /**
     * Rejects literal non-public endpoints and local-only hostnames. Hostnames are not
     * resolved here: doing so synchronously would add network I/O and still leave a
     * DNS-rebinding window in the native core's later connection lookup.
     */
    private fun isLoopbackOrMetadata(host: String): Boolean {
        val h = host.lowercase().trimEnd('.')
        if (h == "localhost" || h.endsWith(".localhost") ||
            h.endsWith(".local") || h.endsWith(".internal") ||
            h == "metadata.google.internal"
        ) return true

        val isIpv4Literal = ipv4Pattern.matches(h)
        val isIpv6Literal = h.contains(':')
        if (!isIpv4Literal && !isIpv6Literal) return false

        val address = runCatching { InetAddress.getByName(h) }.getOrNull() ?: return true
        return isBlockedEndpointAddress(address)
    }
}
