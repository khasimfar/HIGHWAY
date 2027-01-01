package com.example.location

import android.content.Context
import android.location.Geocoder
import android.os.Build
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class NearbyPlace(
    val name: String,
    val type: String,
    val lat: Double,
    val lng: Double,
    val distanceMeters: Int
) {
    val labelWithDistance: String
        get() = if (distanceMeters < 1000) {
            "$name (${distanceMeters}m)"
        } else {
            "$name (${"%.1f".format(Locale.US, distanceMeters / 1000.0)} km)"
        }
}

data class ResolvedLocationPlaces(
    val addressLabel: String = "",
    val localityLabel: String = "",
    val nearbyPlaces: List<NearbyPlace> = emptyList(),
    val lookupCompleted: Boolean = false
)

/**
 * Reverse-geocodes GPS coordinates into a human-readable street/locality label
 * and fetches nearby named landmarks (roads, fuel stations, bus stops, shops,
 * schools, hospitals, temples, villages) using Android Geocoder with
 * OpenStreetMap Nominatim + Overpass fallbacks.
 */
object PlaceLookupHelper {
    private const val TAG = "PlaceLookupHelper"
    private const val USER_AGENT = "HighwayEyeNetwork/1.0 (https://tickets.anamnetworks.com)"
    private val cache = ConcurrentHashMap<String, ResolvedLocationPlaces>()

    private fun cacheKey(lat: Double, lng: Double): String {
        // ~55m grid cell cache to avoid redundant network lookups on minor GPS drift
        val rLat = (lat * 2000.0).roundToInt() / 2000.0
        val rLng = (lng * 2000.0).roundToInt() / 2000.0
        return String.format(Locale.US, "%.4f,%.4f", rLat, rLng)
    }

    fun getCached(lat: Double, lng: Double): ResolvedLocationPlaces? {
        if (lat == 0.0 && lng == 0.0) return null
        return cache[cacheKey(lat, lng)]
    }

    suspend fun resolveLocationAndNearby(
        context: Context,
        lat: Double,
        lng: Double,
        radiusMeters: Int = 500
    ): ResolvedLocationPlaces = withContext(Dispatchers.IO) {
        if (lat == 0.0 && lng == 0.0) return@withContext ResolvedLocationPlaces(lookupCompleted = true)
        val key = cacheKey(lat, lng)
        cache[key]?.let { return@withContext it }

        var addressLabel = ""
        var localityLabel = ""

        // 1. Try Android's built-in Geocoder first (fast & offline-cached when available)
        if (Geocoder.isPresent()) {
            try {
                val geocoder = Geocoder(context.applicationContext, Locale.getDefault())
                @Suppress("DEPRECATION")
                val addresses = geocoder.getFromLocation(lat, lng, 3)
                val best = addresses?.firstOrNull()
                if (best != null) {
                    val parts = listOfNotNull(
                        best.featureName?.takeIf { it.isNotBlank() && !it.equals(best.subThoroughfare, true) },
                        best.thoroughfare?.takeIf { it.isNotBlank() },
                        best.subLocality?.takeIf { it.isNotBlank() },
                        best.locality?.takeIf { it.isNotBlank() },
                        best.subAdminArea?.takeIf { it.isNotBlank() }
                    ).distinct()
                    addressLabel = best.getAddressLine(0)?.takeIf { it.isNotBlank() }
                        ?: parts.joinToString(", ")
                    localityLabel = listOfNotNull(
                        best.subLocality?.takeIf { it.isNotBlank() },
                        best.locality?.takeIf { it.isNotBlank() }
                    ).distinct().joinToString(", ")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Android Geocoder skipped (${Build.MODEL}): ${e.message}")
            }
        }

        // 2. Fallback to OpenStreetMap Nominatim for street / area name
        if (addressLabel.isBlank()) {
            try {
                val nom = fetchNominatimReverse(lat, lng)
                if (nom.first.isNotBlank()) addressLabel = nom.first
                if (localityLabel.isBlank() && nom.second.isNotBlank()) localityLabel = nom.second
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Nominatim reverse lookup failed: ${e.message}")
            }
        }

        // 3. Fetch named nearby places/landmarks around the employee via Overpass API
        val nearby = try {
            fetchNearbyFromOverpass(lat, lng, radiusMeters)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Overpass nearby lookup failed: ${e.message}")
            emptyList()
        }

        val resolved = ResolvedLocationPlaces(
            addressLabel = addressLabel.ifBlank { localityLabel },
            localityLabel = localityLabel,
            nearbyPlaces = nearby,
            lookupCompleted = true
        )
        if (resolved.addressLabel.isNotBlank() || resolved.nearbyPlaces.isNotEmpty()) {
            cache[key] = resolved
        }
        resolved
    }

    private fun fetchNominatimReverse(lat: Double, lng: Double): Pair<String, String> {
        val urlStr = "https://nominatim.openstreetmap.org/reverse?format=jsonv2" +
            "&lat=${URLEncoder.encode(lat.toString(), "UTF-8")}" +
            "&lon=${URLEncoder.encode(lng.toString(), "UTF-8")}" +
            "&zoom=18&addressdetails=1"
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 6000
            readTimeout = 6000
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/json")
        }
        try {
            if (conn.responseCode !in 200..299) return "" to ""
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val display = json.optString("display_name", "").trim()
            val addr = json.optJSONObject("address")
            val locality = if (addr != null) {
                listOf(
                    addr.optString("road"),
                    addr.optString("neighbourhood"),
                    addr.optString("suburb"),
                    addr.optString("village"),
                    addr.optString("town"),
                    addr.optString("city")
                ).filter { it.isNotBlank() }.distinct().take(3).joinToString(", ")
            } else ""
            val shortDisplay = display.split(",").map { it.trim() }.filter { it.isNotBlank() }.take(4).joinToString(", ")
            return shortDisplay to locality
        } finally {
            conn.disconnect()
        }
    }

    private fun fetchNearbyFromOverpass(lat: Double, lng: Double, radiusMeters: Int): List<NearbyPlace> {
        val safeRadius = radiusMeters.coerceIn(150, 1500)
        val query = """
            [out:json][timeout:6];
            (
              node(around:$safeRadius,$lat,$lng)["name"]["amenity"];
              node(around:$safeRadius,$lat,$lng)["name"]["shop"];
              node(around:$safeRadius,$lat,$lng)["name"]["highway"="bus_stop"];
              node(around:$safeRadius,$lat,$lng)["name"]["place"];
              node(around:$safeRadius,$lat,$lng)["name"]["tourism"];
              node(around:$safeRadius,$lat,$lng)["name"]["office"];
              way(around:$safeRadius,$lat,$lng)["name"]["highway"];
              way(around:$safeRadius,$lat,$lng)["name"]["amenity"];
              way(around:$safeRadius,$lat,$lng)["name"]["building"];
            );
            out center 25;
        """.trimIndent()
        val postBody = "data=${URLEncoder.encode(query, "UTF-8")}"
        val conn = (URL("https://overpass-api.de/api/interpreter").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 7000
            readTimeout = 7000
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        }
        try {
            conn.outputStream.use { it.write(postBody.toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode !in 200..299) return emptyList()
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val elements = json.optJSONArray("elements") ?: return emptyList()
            val seen = mutableSetOf<String>()
            val result = mutableListOf<NearbyPlace>()
            for (i in 0 until elements.length()) {
                val el = elements.optJSONObject(i) ?: continue
                val tags = el.optJSONObject("tags") ?: continue
                val name = tags.optString("name", "").trim()
                if (name.length < 2) continue
                val normKey = name.lowercase(Locale.US)
                if (!seen.add(normKey)) continue
                val center = el.optJSONObject("center")
                val elLat = if (el.has("lat")) el.optDouble("lat") else center?.optDouble("lat") ?: 0.0
                val elLng = if (el.has("lon")) el.optDouble("lon") else center?.optDouble("lon") ?: 0.0
                if (elLat == 0.0 && elLng == 0.0) continue
                val type = tags.optString("amenity")
                    .ifBlank { tags.optString("shop") }
                    .ifBlank { tags.optString("place") }
                    .ifBlank { tags.optString("tourism") }
                    .ifBlank { tags.optString("office") }
                    .ifBlank { if (tags.has("highway")) "road" else "" }
                    .replace('_', ' ')
                    .ifBlank { "place" }
                val dist = distanceMeters(lat, lng, elLat, elLng)
                result.add(NearbyPlace(name = name, type = type, lat = elLat, lng = elLng, distanceMeters = dist))
            }
            return result.sortedBy { it.distanceMeters }.take(10)
        } finally {
            conn.disconnect()
        }
    }

    private fun distanceMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Int {
        val r = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLng / 2) * sin(dLng / 2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return (r * c).roundToInt()
    }
}
