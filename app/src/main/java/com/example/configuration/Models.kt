package com.example.configuration

enum class ConfigFormat {
    CLASH_YAML,
    URI_LIST,
    BASE64_URI_LIST,
    JSON,
    UNKNOWN
}

enum class ProtocolType(val displayName: String) {
    VLESS("VLESS"),
    VMESS("VMess"),
    TROJAN("Trojan"),
    SHADOWSOCKS("Shadowsocks"),
    HYSTERIA2("Hysteria2"),
    TUIC("TUIC"),
    WIREGUARD("WireGuard"),
    SOCKS5("SOCKS5"),
    HTTP("HTTP"),
    UNKNOWN("Unknown");

    companion object {
        fun fromString(raw: String): ProtocolType = when (raw.trim().lowercase()) {
            "vless" -> VLESS
            "vmess" -> VMESS
            "trojan" -> TROJAN
            "ss", "shadowsocks" -> SHADOWSOCKS
            "hy2", "hysteria2", "hysteria" -> HYSTERIA2
            "tuic" -> TUIC
            "wg", "wireguard" -> WIREGUARD
            "socks", "socks5" -> SOCKS5
            "http", "https" -> HTTP
            else -> UNKNOWN
        }
    }
}

data class ParsedNode(
    val name: String,
    val protocol: ProtocolType,
    val host: String,
    val port: Int,
    val credential: String = "",
    val network: String = "tcp",
    val tlsEnabled: Boolean = false,
    val rawConfig: String,
    val countryCode: String = "UN",
    val countryName: String = "Unknown",
    val fingerprint: String = "",
    val isIncomplete: Boolean = false,
    val notes: List<String> = emptyList()
)

data class ValidationResult(
    val isValid: Boolean,
    val isIncomplete: Boolean,
    val issues: List<String>
)

data class ParseReport(
    val detectedFormat: ConfigFormat,
    val extractedNodes: List<ParsedNode>,
    val validNodes: List<ParsedNode>,
    val invalidEntries: List<String>,
    val incompleteCount: Int,
    val duplicateCount: Int,
    val contentHash: String,
    val anomalyWarning: String? = null,
    val selectionSummary: String? = null,
    val activeNodeCount: Int? = null
)
