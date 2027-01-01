package com.example.ui.components

import com.example.configuration.ConfigNormalizer
import com.example.storage.ServerEntity
import java.util.Locale

data class ServerGeoPoint(
    val latitude: Float,
    val longitude: Float,
    val label: String,
    val isCityLevel: Boolean
)

/**
 * Offline location hints for map pins.
 * City points are used only when the node label explicitly names that city;
 * otherwise the map uses a country centroid and must be described as approximate.
 */
object ServerMapLocationResolver {
    private data class CityHint(val aliases: List<String>, val label: String, val lat: Float, val lon: Float)

    private val cities = listOf(
        CityHint(listOf("frankfurt", "frk"), "Frankfurt", 50.11f, 8.68f),
        CityHint(listOf("berlin"), "Berlin", 52.52f, 13.40f),
        CityHint(listOf("munich", "muenchen", "münchen"), "Munich", 48.14f, 11.58f),
        CityHint(listOf("amsterdam"), "Amsterdam", 52.37f, 4.90f),
        CityHint(listOf("rotterdam"), "Rotterdam", 51.92f, 4.48f),
        CityHint(listOf("london"), "London", 51.51f, -0.13f),
        CityHint(listOf("manchester"), "Manchester", 53.48f, -2.24f),
        CityHint(listOf("paris"), "Paris", 48.86f, 2.35f),
        CityHint(listOf("marseille"), "Marseille", 43.30f, 5.37f),
        CityHint(listOf("stockholm"), "Stockholm", 59.33f, 18.07f),
        CityHint(listOf("helsinki"), "Helsinki", 60.17f, 24.94f),
        CityHint(listOf("zurich", "zürich"), "Zurich", 47.38f, 8.54f),
        CityHint(listOf("geneva", "genève"), "Geneva", 46.20f, 6.14f),
        CityHint(listOf("istanbul"), "Istanbul", 41.01f, 28.98f),
        CityHint(listOf("ankara"), "Ankara", 39.93f, 32.86f),
        CityHint(listOf("dubai"), "Dubai", 25.20f, 55.27f),
        CityHint(listOf("abu dhabi"), "Abu Dhabi", 24.45f, 54.65f),
        CityHint(listOf("toronto"), "Toronto", 43.65f, -79.38f),
        CityHint(listOf("montreal", "montréal"), "Montreal", 45.50f, -73.57f),
        CityHint(listOf("vancouver"), "Vancouver", 49.28f, -123.12f),
        CityHint(listOf("singapore", "sgp"), "Singapore", 1.35f, 103.82f),
        CityHint(listOf("tokyo"), "Tokyo", 35.68f, 139.69f),
        CityHint(listOf("osaka"), "Osaka", 34.69f, 135.50f),
        CityHint(listOf("vienna", "wien"), "Vienna", 48.21f, 16.37f),
        CityHint(listOf("warsaw", "warszawa"), "Warsaw", 52.23f, 21.01f),
        CityHint(listOf("milan", "milano"), "Milan", 45.46f, 9.19f),
        CityHint(listOf("rome", "roma"), "Rome", 41.90f, 12.50f),
        CityHint(listOf("madrid"), "Madrid", 40.42f, -3.70f),
        CityHint(listOf("barcelona"), "Barcelona", 41.39f, 2.17f),
        CityHint(listOf("tehran"), "Tehran", 35.69f, 51.39f),
        CityHint(listOf("moscow", "moskva"), "Moscow", 55.76f, 37.62f),
        CityHint(listOf("new york", "nyc"), "New York", 40.71f, -74.01f),
        CityHint(listOf("los angeles", "la-"), "Los Angeles", 34.05f, -118.24f),
        CityHint(listOf("dallas"), "Dallas", 32.78f, -96.80f),
        CityHint(listOf("seattle"), "Seattle", 47.61f, -122.33f),
        CityHint(listOf("ashburn"), "Ashburn", 39.04f, -77.49f),
        CityHint(listOf("chicago"), "Chicago", 41.88f, -87.63f),
        CityHint(listOf("sydney"), "Sydney", -33.87f, 151.21f),
        CityHint(listOf("melbourne"), "Melbourne", -37.81f, 144.96f)
    )

    private val countryCenters = mapOf(
        "AE" to (24.4f to 54.3f), "AT" to (47.5f to 14.5f), "AU" to (-25.0f to 133.0f),
        "BE" to (50.5f to 4.5f), "BR" to (-10.0f to -55.0f), "BG" to (42.7f to 25.5f),
        "CA" to (56.0f to -106.0f), "CH" to (46.8f to 8.2f), "CL" to (-33.0f to -71.0f),
        "CN" to (35.0f to 103.0f), "CO" to (4.0f to -72.0f), "CZ" to (49.8f to 15.5f),
        "DE" to (51.1f to 10.4f), "DK" to (56.0f to 9.5f), "ES" to (40.3f to -3.7f),
        "FI" to (64.0f to 26.0f), "FR" to (46.2f to 2.2f), "GB" to (54.5f to -2.5f),
        "GR" to (39.0f to 22.0f), "HK" to (22.3f to 114.2f), "HU" to (47.0f to 19.0f),
        "ID" to (-2.0f to 118.0f), "IE" to (53.0f to -8.0f), "IL" to (31.5f to 34.8f),
        "IN" to (22.0f to 79.0f), "IR" to (32.0f to 53.0f), "IT" to (42.5f to 12.5f),
        "JP" to (36.2f to 138.2f), "KR" to (36.4f to 127.8f), "MX" to (23.0f to -102.0f),
        "MY" to (4.0f to 102.0f), "NL" to (52.1f to 5.3f), "NO" to (62.0f to 10.0f),
        "NZ" to (-41.0f to 174.0f), "PL" to (52.0f to 19.0f), "PT" to (39.5f to -8.0f),
        "RO" to (45.9f to 24.9f), "RU" to (61.0f to 100.0f), "SA" to (24.0f to 45.0f),
        "SE" to (60.1f to 18.6f), "SG" to (1.35f to 103.8f), "TH" to (15.0f to 101.0f),
        "TR" to (39.0f to 35.0f), "TW" to (23.7f to 121.0f), "UA" to (48.5f to 31.0f),
        "US" to (39.8f to -98.6f), "ZA" to (-29.0f to 24.0f)
    )

    fun resolve(server: ServerEntity): ServerGeoPoint? {
        val label = server.name.lowercase(Locale.ROOT)
        val city = cities.firstOrNull { hint -> hint.aliases.any { alias -> label.contains(alias) } }
        if (city != null) return ServerGeoPoint(city.lat, city.lon, city.label, isCityLevel = true)

        val storedCode = server.countryCode.uppercase(Locale.ROOT)
        val inferred = if (storedCode.isBlank() || storedCode == "UN") {
            ConfigNormalizer.inferCountry(server.name)
        } else storedCode to server.countryName
        val code = inferred.first
        val center = countryCenters[code] ?: CountryMapData.labelPoints[code] ?: return null
        val labelCountry = inferred.second.takeIf { it.isNotBlank() && !it.equals("Unknown", true) }
            ?: code
        return ServerGeoPoint(center.first, center.second, labelCountry, isCityLevel = false)
    }
}
