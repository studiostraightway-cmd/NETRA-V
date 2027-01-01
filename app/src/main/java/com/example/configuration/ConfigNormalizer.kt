package com.example.configuration

import java.security.MessageDigest
import java.util.Locale

/**
 * Normalizes node names, infers ISO country codes from flags/keywords without guessing IPs,
 * and generates stable SHA-256 fingerprints for accurate deduplication.
 */
object ConfigNormalizer {

    private data class CountryHint(val code: String, val name: String, val tokens: List<String>)

    private val countryHints = listOf(
        CountryHint("DE", "Germany", listOf("🇩🇪", "germany", "frankfurt", "berlin", "munich", "nuremberg", "de-", " de ", "[de]")),
        CountryHint("NL", "Netherlands", listOf("🇳🇱", "netherlands", "amsterdam", "holland", "nl-", " nl ", "[nl]")),
        CountryHint("US", "United States", listOf("🇺🇸", "united states", "usa", "new york", "los angeles", "dallas", "seattle", "chicago", "ashburn", "us-", " us ", "[us]")),
        CountryHint("GB", "United Kingdom", listOf("🇬🇧", "united kingdom", "london", "manchester", "uk", "gb-", " gb ", "[gb]")),
        CountryHint("FR", "France", listOf("🇫🇷", "france", "paris", "strasbourg", "fr-", " fr ", "[fr]")),
        CountryHint("SE", "Sweden", listOf("🇸🇪", "sweden", "stockholm", "se-", " se ", "[se]")),
        CountryHint("FI", "Finland", listOf("🇫🇮", "finland", "helsinki", "fi-", " fi ", "[fi]")),
        CountryHint("CH", "Switzerland", listOf("🇨🇭", "switzerland", "zurich", "geneva", "ch-", " ch ", "[ch]")),
        CountryHint("TR", "Turkey", listOf("🇹🇷", "turkey", "türkiye", "istanbul", "ankara", "tr-", " tr ", "[tr]")),
        CountryHint("AE", "UAE", listOf("🇦🇪", "dubai", "uae", "abu dhabi", "ae-", " ae ", "[ae]")),
        CountryHint("CA", "Canada", listOf("🇨🇦", "canada", "toronto", "montreal", "vancouver", "ca-", " ca ", "[ca]")),
        CountryHint("SG", "Singapore", listOf("🇸🇬", "singapore", "sg-", " sg ", "[sg]")),
        CountryHint("JP", "Japan", listOf("🇯🇵", "japan", "tokyo", "osaka", "jp-", " jp ", "[jp]")),
        CountryHint("AT", "Austria", listOf("🇦🇹", "austria", "vienna", "at-", " at ", "[at]")),
        CountryHint("PL", "Poland", listOf("🇵🇱", "poland", "warsaw", "pl-", " pl ", "[pl]")),
        CountryHint("IT", "Italy", listOf("🇮🇹", "italy", "milan", "rome", "it-", " it ", "[it]")),
        CountryHint("ES", "Spain", listOf("🇪🇸", "spain", "madrid", "es-", " es ", "[es]")),
        CountryHint("IR", "Iran", listOf("🇮🇷", "iran", "tehran", "ir-", " ir ", "[ir]")),
        CountryHint("RU", "Russia", listOf("🇷🇺", "russia", "moscow", "ru-", " ru ", "[ru]"))
    )

    fun normalize(node: ParsedNode): ParsedNode {
        val cleanName = node.name.trim().ifEmpty { "${node.protocol.displayName}-${node.host}" }.take(80)
        val cleanHost = node.host.trim().lowercase(Locale.US)
        val cleanNetwork = node.network.trim().lowercase(Locale.US).ifEmpty { "tcp" }
        val (code, countryName) = inferCountry(cleanName)
        val fingerprint = computeFingerprint(
            protocol = node.protocol,
            host = cleanHost,
            port = node.port,
            credential = node.credential,
            network = cleanNetwork,
            tlsEnabled = node.tlsEnabled
        )
        return node.copy(
            name = cleanName,
            host = cleanHost,
            network = cleanNetwork,
            countryCode = code,
            countryName = countryName,
            fingerprint = fingerprint
        )
    }

    /**
     * Infers country ONLY from explicit node label hints (flags or country/city names).
     * Never guesses geolocation when the label contains no country hint.
     */
    fun inferCountry(label: String): Pair<String, String> {
        val lower = label.lowercase(Locale.US)

        // Prefer an explicit flag: unlike a short text token it is an unambiguous country hint.
        val flagMatch = Regex("""([\uD83C][\uDDE6-\uDDFF]){2}""").find(label)
        if (flagMatch != null) {
            val firstFlag = Character.codePointAt(flagMatch.value, 0)
            val secondFlag = Character.codePointAt(flagMatch.value, Character.charCount(firstFlag))
            val code = buildString {
                append((firstFlag - 0x1F1E6 + 'A'.code).toChar())
                append((secondFlag - 0x1F1E6 + 'A'.code).toChar())
            }
            if (code in Locale.getISOCountries()) {
                return code to Locale("", code).getDisplayCountry(Locale.ENGLISH)
            }
        }

        // Keep curated city aliases for common node labels, then cover every ISO country name.
        for (hint in countryHints) {
            if (hint.tokens.any { token ->
                    val clean = token.trim().trim('[', ']', '-')
                    if (clean.length in 2..3 && clean.all { it in 'a'..'z' }) {
                        Regex("""(^|[^a-z])${Regex.escape(clean)}([^a-z]|$)""").containsMatchIn(lower)
                    } else {
                        lower.contains(token)
                    }
                }) {
                return hint.code to hint.name
            }
        }

        val isoCountries = Locale.getISOCountries().asSequence()
            .map { code -> code to Locale("", code).getDisplayCountry(Locale.ENGLISH) }
            .filter { it.second.isNotBlank() }
            .sortedByDescending { it.second.length }
        for ((code, countryName) in isoCountries) {
            if (lower.contains(countryName.lowercase(Locale.US))) return code to countryName
            if (Regex("""\[${code.lowercase(Locale.US)}\]""").containsMatchIn(lower)) {
                return code to countryName
            }
        }
        return "UN" to "Unknown"
    }

    fun flagEmoji(code: String): String {
        val upper = code.uppercase(Locale.US)
        if (upper.length != 2 || upper == "UN" || !upper.all { it in 'A'..'Z' }) return "🌐"
        val first = Character.codePointAt(upper, 0) - 0x41 + 0x1F1E6
        val second = Character.codePointAt(upper, 1) - 0x41 + 0x1F1E6
        return String(Character.toChars(first)) + String(Character.toChars(second))
    }

    fun computeFingerprint(
        protocol: ProtocolType,
        host: String,
        port: Int,
        credential: String,
        network: String,
        tlsEnabled: Boolean
    ): String {
        val canonical = "${protocol.name}|$host|$port|${credential.trim()}|$network|$tlsEnabled"
        return sha256Hex(canonical).take(32)
    }

    fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
