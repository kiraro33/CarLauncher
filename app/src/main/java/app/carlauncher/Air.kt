package app.carlauncher

import android.location.Location
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.math.cos
import kotlin.math.hypot

/** [time] is how the station writes the hour of its reading, [at] the same as a moment. */
data class Station(val lat: Double, val lon: Double, val pm25: Double, val time: String, val at: Long) {
    fun kmFrom(lat: Double, lon: Double) = hypot((this.lat - lat) * 111.2, (this.lon - lon) * 111.2 * cos(Math.toRadians(lat)))
}

/**
 * PM2.5 measured by the Pollution Control Department's stations (Air4Thai). The whole country is downloaded and the
 * nearest station is picked here, so the car's position is not sent anywhere.
 */
class Air {
    private var stations = emptyList<Station>()
    private var loadedAt = 0L

    /** Nearest station and how many km away it is; null until known, or when none is within 150 km. */
    var nearest by mutableStateOf<Pair<Station, Double>?>(null)
        private set

    suspend fun refresh(l: Location?) {
        val now = SystemClock.elapsedRealtime()
        if (stations.isEmpty() || now - loadedAt > 30 * 60_000) {
            withContext(Dispatchers.IO) { runCatching { parseStations(httpGet("https://air4thai.pcd.go.th/services/getNewAQI_JSON.php")) }.getOrNull() }
                ?.takeIf { it.isNotEmpty() }?.let { stations = it; loadedAt = now }
        }
        nearest = l?.let { nearestStation(stations, it.latitude, it.longitude, System.currentTimeMillis()) }
    }
}

/** A station that fell silent keeps its last reading in the list for days, and readings hours old would mislead in the burning season. */
fun nearestStation(stations: List<Station>, lat: Double, lon: Double, now: Long): Pair<Station, Double>? =
    stations.filter { now - it.at <= 4 * 3600_000L }.map { it to it.kmFrom(lat, lon) }.minByOrNull { it.second }?.takeIf { it.second <= 150 }

fun parseStations(json: String): List<Station> {
    val all = JSONObject(json.removePrefix("\uFEFF")).getJSONArray("stations")
    val clock = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply { timeZone = TimeZone.getTimeZone("Asia/Bangkok") }
    return (0 until all.length()).mapNotNull { i ->
        val s = all.getJSONObject(i)
        val last = s.optJSONObject("AQILast") ?: return@mapNotNull null
        // "-1", "N/A" and "-" mean the station has no reading right now
        val pm = last.optJSONObject("PM25")?.optString("value")?.toDoubleOrNull()?.takeIf { it >= 0 } ?: return@mapNotNull null
        val lat = s.optString("lat").toDoubleOrNull() ?: return@mapNotNull null
        val lon = s.optString("long").toDoubleOrNull() ?: return@mapNotNull null
        val time = last.optString("time")
        val at = runCatching { clock.parse("${last.optString("date")} $time") }.getOrNull() ?: return@mapNotNull null
        Station(lat, lon, pm, time, at.time)
    }
}

/** Thai AQI bands for PM2.5 in µg/m³: the text to show and its official colour. */
fun airLevel(pm25: Double): Pair<Int, Color> = when {
    pm25 <= 15.0 -> R.string.air_very_good to Color(0xFF4FC3F7)
    pm25 <= 25.0 -> R.string.air_good to Color(0xFF66D17A)
    pm25 <= 37.5 -> R.string.air_moderate to Color(0xFFFFD23F)
    pm25 <= 75.0 -> R.string.air_high to Color(0xFFFF9A3C)
    else -> R.string.air_very_high to Color(0xFFFF4D4D)
}
