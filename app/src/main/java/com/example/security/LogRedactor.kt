package com.example.security

/**
 * Redacts secrets, credentials, private keys, UUIDs, tokens, and authorization headers
 * before writing anything to application logs, diagnostic reports, or exports.
 */
object LogRedactor {

    private val uuidRegex = Regex(
        """\b[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\b"""
    )
    private val secretKeyValueRegex = Regex(
        """(?i)(password|passwd|pwd|secret|token|uuid|private[-_]?key|public[-_]?key|pbk|sid|psk|auth|authorization|bearer|api[-_]?key)\s*([:=])\s*("[^"]*"|'[^']*'|[^\s,&;]+)""",
    )
    private val bearerRegex = Regex("""(?i)\bBearer\s+[A-Za-z0-9._~+/=-]+""")
    private val proxyUriCredentialsRegex = Regex("""(://)([^/@\s]+)(@)""")
    private val ipv4Regex = Regex("""\b(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})\b""")
    private val base64LongBlobRegex = Regex("""[A-Za-z0-9+/=_-]{48,}""")

    fun redact(input: String, redactIp: Boolean = false): String {
        if (input.isEmpty()) return input
        var out = input
        out = proxyUriCredentialsRegex.replace(out) { "${it.groupValues[1]}[REDACTED]${it.groupValues[3]}" }
        out = secretKeyValueRegex.replace(out) { "${it.groupValues[1]}${it.groupValues[2]}[REDACTED]" }
        out = bearerRegex.replace(out, "Bearer [REDACTED]")
        out = uuidRegex.replace(out, "[UUID_REDACTED]")
        out = base64LongBlobRegex.replace(out) { match ->
            // Avoid stripping long benign paths unless they look like opaque keys
            if (match.value.contains('/')) match.value else "[KEY_REDACTED]"
        }
        if (redactIp) {
            out = ipv4Regex.replace(out) { "${it.groupValues[1]}.${it.groupValues[2]}.x.x" }
        }
        return out
    }

    fun containsSensitiveData(input: String): Boolean {
        return uuidRegex.containsMatchIn(input) ||
            secretKeyValueRegex.containsMatchIn(input) ||
            bearerRegex.containsMatchIn(input) ||
            proxyUriCredentialsRegex.containsMatchIn(input)
    }
}
