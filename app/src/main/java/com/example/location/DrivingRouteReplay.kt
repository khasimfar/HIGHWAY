package com.example.location

import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.example.data.AttendanceRecord
import com.example.data.CustomerNotification
import com.example.data.StaffLocationRecord
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.*

data class DrivingRoutePoint(
    val lat: Double,
    val lng: Double,
    val speedKmh: Double,
    val timestampMs: Long,
    val distanceKm: Double = 0.0,
    val label: String = "",
    val isOverspeed: Boolean = false
)

object DrivingRouteStore {
    private const val PREFS_NAME = "highway_eye_route_replay"
    private const val MAX_POINTS_PER_STAFF = 300
    private const val MIN_RECORD_INTERVAL_MS = 10_000L

    private fun keyFor(userId: String): String = "route_${userId.trim()}"

    fun appendPoint(
        context: Context,
        userId: String,
        lat: Double,
        lng: Double,
        speedKmh: Double,
        timestampMs: Long,
        distanceKm: Double,
        overspeedThresholdKmh: Int = 60,
        label: String = "GPS"
    ) {
        if (userId.isBlank() || (lat == 0.0 && lng == 0.0)) return
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val key = keyFor(userId)
        val arr = runCatching { JSONArray(prefs.getString(key, "[]") ?: "[]") }.getOrDefault(JSONArray())
        if (arr.length() > 0) {
            val prev = arr.optJSONObject(arr.length() - 1)
            val prevTs = prev?.optLong("t", 0L) ?: 0L
            val prevLat = prev?.optDouble("lat", 0.0) ?: 0.0
            val prevLng = prev?.optDouble("lng", 0.0) ?: 0.0
            val distMoved = haversineKm(prevLat, prevLng, lat, lng)
            // Always record overspeed immediately; otherwise throttle to ~10s or >15m moved
            if (speedKmh <= overspeedThresholdKmh &&
                (timestampMs - prevTs) < MIN_RECORD_INTERVAL_MS &&
                distMoved < 0.015
            ) {
                return
            }
        }
        val obj = JSONObject().apply {
            put("lat", lat)
            put("lng", lng)
            put("spd", speedKmh.coerceIn(0.0, 400.0))
            put("t", timestampMs)
            put("d", distanceKm.coerceAtLeast(0.0))
            put("l", label.take(40))
            put("ov", speedKmh > overspeedThresholdKmh)
        }
        arr.put(obj)
        val trimmed = if (arr.length() > MAX_POINTS_PER_STAFF) {
            JSONArray().apply {
                for (i in (arr.length() - MAX_POINTS_PER_STAFF) until arr.length()) {
                    put(arr.get(i))
                }
            }
        } else arr
        prefs.edit().putString(key, trimmed.toString()).apply()
    }

    fun readPoints(context: Context, userId: String): List<DrivingRoutePoint> {
        if (userId.isBlank()) return emptyList()
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(keyFor(userId), "[]") ?: "[]"
        val arr = runCatching { JSONArray(raw) }.getOrDefault(JSONArray())
        val out = ArrayList<DrivingRoutePoint>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val lat = o.optDouble("lat", 0.0)
            val lng = o.optDouble("lng", 0.0)
            if (lat == 0.0 && lng == 0.0) continue
            out.add(
                DrivingRoutePoint(
                    lat = lat,
                    lng = lng,
                    speedKmh = o.optDouble("spd", 0.0),
                    timestampMs = o.optLong("t", 0L),
                    distanceKm = o.optDouble("d", 0.0),
                    label = o.optString("l", "GPS"),
                    isOverspeed = o.optBoolean("ov", false)
                )
            )
        }
        return out
    }

    fun clearPoints(context: Context, userId: String) {
        if (userId.isBlank()) return
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().remove(keyFor(userId)).apply()
    }

    fun clearAllPoints(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().apply()
    }

    fun haversineKm(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        if (lat1 == 0.0 && lng1 == 0.0) return 0.0
        if (lat2 == 0.0 && lng2 == 0.0) return 0.0
        val r = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2).pow(2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return r * c
    }
}

object DrivingRouteReplayBuilder {
    private val gpsRegex = Regex("""GPS:\s*(-?\d+(?:\.\d+)?)\s*,\s*(-?\d+(?:\.\d+)?)""")
    private val speedRegex = Regex("""at\s+(\d+(?:\.\d+)?)\s*km/h""", RegexOption.IGNORE_CASE)
    private val distRegex = Regex("""Odometer:\s*(\d+(?:\.\d+)?)\s*km""", RegexOption.IGNORE_CASE)
    private val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    fun buildRoutePoints(
        staffUid: String,
        dateFilter: String?,
        recordedPoints: List<DrivingRoutePoint>,
        attendance: List<AttendanceRecord>,
        staffLocations: List<StaffLocationRecord>,
        speedAlerts: List<CustomerNotification>,
        overspeedThresholdKmh: Int = 60
    ): List<DrivingRoutePoint> {
        if (staffUid.isBlank()) return emptyList()
        val rawPoints = mutableListOf<DrivingRoutePoint>()

        // 1. High-resolution recorded GPS breadcrumbs
        recordedPoints.forEach { pt ->
            if (pt.lat != 0.0 || pt.lng != 0.0) {
                rawPoints.add(pt.copy(isOverspeed = pt.isOverspeed || pt.speedKmh > overspeedThresholdKmh))
            }
        }

        // 2. Attendance shift waypoints (check-in, live position, check-out)
        attendance.filter { it.userId == staffUid }.forEach { att ->
            if (att.checkInLat != 0.0 || att.checkInLng != 0.0) {
                rawPoints.add(
                    DrivingRoutePoint(
                        lat = att.checkInLat,
                        lng = att.checkInLng,
                        speedKmh = 0.0,
                        timestampMs = att.checkInTimeMs,
                        distanceKm = 0.0,
                        label = "Check-In",
                        isOverspeed = false
                    )
                )
            }
            if (att.liveLatitude != 0.0 || att.liveLongitude != 0.0) {
                val ts = maxOf(att.lastTelemetryAtMs, att.checkInTimeMs)
                rawPoints.add(
                    DrivingRoutePoint(
                        lat = att.liveLatitude,
                        lng = att.liveLongitude,
                        speedKmh = att.lastSpeedKmh,
                        timestampMs = ts,
                        distanceKm = att.gpsDistanceKm,
                        label = if (att.lastSpeedKmh > overspeedThresholdKmh) "Overspeed Live" else "Live GPS",
                        isOverspeed = att.lastSpeedKmh > overspeedThresholdKmh
                    )
                )
            }
            if (att.checkOutLat != 0.0 || att.checkOutLng != 0.0) {
                val ts = maxOf(att.checkOutTimeMs, att.lastTelemetryAtMs, att.checkInTimeMs)
                rawPoints.add(
                    DrivingRoutePoint(
                        lat = att.checkOutLat,
                        lng = att.checkOutLng,
                        speedKmh = 0.0,
                        timestampMs = ts,
                        distanceKm = att.gpsDistanceKm,
                        label = "Check-Out",
                        isOverspeed = false
                    )
                )
            }
        }

        // 3. Current staff_locations record waypoints
        staffLocations.filter { it.userId == staffUid }.forEach { loc ->
            if (loc.checkInLat != 0.0 || loc.checkInLng != 0.0) {
                rawPoints.add(
                    DrivingRoutePoint(
                        lat = loc.checkInLat,
                        lng = loc.checkInLng,
                        speedKmh = 0.0,
                        timestampMs = (loc.timestampMs - 60_000L).coerceAtLeast(1L),
                        distanceKm = 0.0,
                        label = "Shift Start",
                        isOverspeed = false
                    )
                )
            }
            if (loc.latitude != 0.0 || loc.longitude != 0.0) {
                rawPoints.add(
                    DrivingRoutePoint(
                        lat = loc.latitude,
                        lng = loc.longitude,
                        speedKmh = loc.speedKmh,
                        timestampMs = loc.timestampMs,
                        distanceKm = loc.gpsDistanceKm,
                        label = if (loc.speedKmh > overspeedThresholdKmh) "Overspeed" else "Current",
                        isOverspeed = loc.speedKmh > overspeedThresholdKmh
                    )
                )
            }
            if (loc.checkOutLat != 0.0 || loc.checkOutLng != 0.0) {
                rawPoints.add(
                    DrivingRoutePoint(
                        lat = loc.checkOutLat,
                        lng = loc.checkOutLng,
                        speedKmh = 0.0,
                        timestampMs = loc.timestampMs + 1_000L,
                        distanceKm = loc.gpsDistanceKm,
                        label = "Shift End",
                        isOverspeed = false
                    )
                )
            }
        }

        // 4. Overspeed alert waypoints parsed from customer_notifications SPEED_ALERT messages
        speedAlerts.filter { it.type == "SPEED_ALERT" && it.createdBy == staffUid }.forEach { alert ->
            val gpsMatch = gpsRegex.find(alert.message) ?: return@forEach
            val lat = gpsMatch.groupValues[1].toDoubleOrNull() ?: return@forEach
            val lng = gpsMatch.groupValues[2].toDoubleOrNull() ?: return@forEach
            val spd = speedRegex.find(alert.message)?.groupValues?.get(1)?.toDoubleOrNull() ?: (overspeedThresholdKmh + 1).toDouble()
            val dist = distRegex.find(alert.message)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
            val ts = (alert.createdAt?.seconds ?: 0L) * 1000L
            rawPoints.add(
                DrivingRoutePoint(
                    lat = lat,
                    lng = lng,
                    speedKmh = spd,
                    timestampMs = ts,
                    distanceKm = dist,
                    label = "Overspeed Alert",
                    isOverspeed = true
                )
            )
        }

        val dateFiltered = if (!dateFilter.isNullOrBlank()) {
            rawPoints.filter { pt ->
                pt.timestampMs > 0L && dateFmt.format(Date(pt.timestampMs)) == dateFilter
            }
        } else {
            rawPoints
        }

        val sorted = dateFiltered
            .filter { it.lat != 0.0 || it.lng != 0.0 }
            .sortedBy { it.timestampMs }

        // Deduplicate nearly identical back-to-back points (<3s & <5m apart)
        val deduped = mutableListOf<DrivingRoutePoint>()
        sorted.forEach { pt ->
            val prev = deduped.lastOrNull()
            if (prev != null &&
                abs(pt.timestampMs - prev.timestampMs) < 3_000L &&
                DrivingRouteStore.haversineKm(prev.lat, prev.lng, pt.lat, pt.lng) < 0.005 &&
                !pt.isOverspeed
            ) {
                return@forEach
            }
            deduped.add(pt)
        }

        // Fill cumulative distance if any point lacks distanceKm
        var runningKm = 0.0
        return deduped.mapIndexed { idx, pt ->
            if (idx > 0) {
                val prev = deduped[idx - 1]
                runningKm += DrivingRouteStore.haversineKm(prev.lat, prev.lng, pt.lat, pt.lng)
            }
            val effectiveDist = if (pt.distanceKm > 0.0) pt.distanceKm else ((runningKm * 100.0).roundToLong() / 100.0)
            pt.copy(distanceKm = effectiveDist)
        }
    }

    fun availableDatesForStaff(
        staffUid: String,
        recordedPoints: List<DrivingRoutePoint>,
        attendance: List<AttendanceRecord>,
        speedAlerts: List<CustomerNotification>
    ): List<String> {
        val dates = linkedSetOf<String>()
        attendance.filter { it.userId == staffUid && it.dateKey.isNotBlank() }.forEach { dates.add(it.dateKey) }
        recordedPoints.filter { it.timestampMs > 0L }.forEach { dates.add(dateFmt.format(Date(it.timestampMs))) }
        speedAlerts.filter { it.type == "SPEED_ALERT" && it.createdBy == staffUid }.forEach { a ->
            val ts = (a.createdAt?.seconds ?: 0L) * 1000L
            if (ts > 0L) dates.add(dateFmt.format(Date(ts)))
        }
        return dates.sortedDescending()
    }
}

fun openBatteryOptimizationSettings(context: Context): Boolean {
    return runCatching {
        val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        true
    }.getOrDefault(false)
}
