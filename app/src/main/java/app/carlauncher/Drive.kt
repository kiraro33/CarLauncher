package app.carlauncher

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.math.roundToInt

/** [uv] is the UV index, 0 at night and 11 or more at its strongest; null when the service does not tell. */
data class Weather(val celsius: Int, val textRes: Int, val uv: Float? = null) {
    val icon get() = when (textRes) {
        R.string.wx_clear -> Icons.Sun
        R.string.wx_clear_night -> Icons.ScreenOff
        R.string.wx_fog -> Icons.Fog
        R.string.wx_rain -> Icons.Rain
        R.string.wx_storm -> Icons.Storm
        R.string.wx_snow -> Icons.Snow
        else -> Icons.Cloud
    }
}

/** Position, speed and weather for the screen. Weather gets a rounded position; the map (MapCard) loads the tiles around the car. */
class Drive(private val context: Context) {
    private companion object { // one for all screens: each split screen is a new one, and must not ask again
        var weatherAt = 0L
        var known by mutableStateOf<Weather?>(null)
    }
    private val manager = context.getSystemService(LocationManager::class.java)

    var hasPermission by mutableStateOf(false)
        private set
    /** The head unit's own location switch, separate from this app's permission. */
    private var switchedOn by mutableStateOf(true)
    val ready get() = hasPermission && switchedOn
    var location by mutableStateOf<Location?>(null)
        private set

    /** When GPS last told a speed, on the clock of [SystemClock.elapsedRealtime]; at first the start of the app. */
    var speedAt = SystemClock.elapsedRealtime()
        private set
    private val store = context.getSharedPreferences("drive", Context.MODE_PRIVATE)

    /** Where the car points, in degrees from north. Standing still GPS cannot tell, so the last one stays, also over a restart. Null before the first drive. */
    var heading by mutableStateOf(store.getFloat("heading", -1f).takeIf { it >= 0 })
        private set
    val weather get() = known

    private val listener = object : LocationListener {
        override fun onLocationChanged(l: Location) {
            // a coarse network fix must not replace a recent GPS one
            val old = location
            if (l.provider != LocationManager.GPS_PROVIDER && old?.provider == LocationManager.GPS_PROVIDER && ageMs(old) < 15_000) return
            take(l)
        }
        override fun onProviderEnabled(provider: String) { switchedOn = manager.isLocationEnabled }
        override fun onProviderDisabled(provider: String) { switchedOn = manager.isLocationEnabled }
        @Suppress("OVERRIDE_DEPRECATION") // Android 9 crashes without it
        override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}
    }

    private fun take(l: Location) {
        // some receivers stamp their readings with a time still to come; such a reading would never grow old, so it counts from its arrival
        l.elapsedRealtimeNanos = minOf(l.elapsedRealtimeNanos, SystemClock.elapsedRealtimeNanos())
        if (l.hasSpeed()) speedAt = maxOf(speedAt, l.elapsedRealtimeNanos / 1_000_000)
        val old = location
        if (l.provider == LocationManager.GPS_PROVIDER && l.speed > 2f) {
            if (l.hasBearing() && l.bearing != 0f) heading = l.bearing
            else if (old != null && old.distanceTo(l) > 5) heading = old.bearingTo(l).mod(360f) // a receiver that does not tell
        }
        location = l
    }

    @SuppressLint("MissingPermission") // checked first
    fun start() {
        switchedOn = manager.isLocationEnabled
        hasPermission = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!hasPermission) return
        manager.removeUpdates(listener)
        for (p in listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)) {
            if (p !in manager.allProviders) continue
            manager.getLastKnownLocation(p)?.let { l -> if (location.let { it == null || it.elapsedRealtimeNanos < l.elapsedRealtimeNanos }) take(l) }
            manager.requestLocationUpdates(p, 500L, 0f, listener, Looper.getMainLooper())
        }
    }

    fun stop() {
        manager.removeUpdates(listener)
        heading?.let { store.edit { putFloat("heading", it) } }
    }

    suspend fun refreshWeather() {
        val l = location ?: return
        val now = SystemClock.elapsedRealtime()
        if (weather != null && now - weatherAt < 30 * 60_000) return
        val fresh = withContext(Dispatchers.IO) { runCatching { fetchWeather(l.latitude, l.longitude) }.getOrNull() }
        if (fresh != null) { known = fresh; weatherAt = now } else if (now - weatherAt > 3 * 60 * 60_000) known = null
    }
}

fun ageMs(l: Location) = (SystemClock.elapsedRealtimeNanos() - l.elapsedRealtimeNanos) / 1_000_000

/** km/h, or null when there is no recent GPS reading. Tiny speeds are GPS noise while parked. */
fun speedKmh(metersPerSecond: Float, hasSpeed: Boolean, ageMs: Long): Int? = when {
    !hasSpeed || ageMs > 5_000 -> null
    metersPerSecond < 0.8f -> 0
    else -> (metersPerSecond * 3.6f).roundToInt()
}

/** The angle [to] seen from [from], the short way round: from 350 to 10 is 370. */
fun turnTo(from: Float, to: Float) = from + ((to - from).mod(360f).let { if (it > 180) it - 360 else it })

fun kmhNow(gps: Location?): Int? = gps?.let { speedKmh(it.speed, it.hasSpeed(), ageMs(it)) }

private fun fetchWeather(lat: Double, lon: Double): Weather {
    // one decimal is about 11 km: plenty for weather, too coarse to show where the car is
    val url = "https://api.open-meteo.com/v1/forecast?latitude=%.1f&longitude=%.1f&current=temperature_2m,weather_code,is_day,uv_index".format(Locale.US, lat, lon)
    return parseWeather(httpGet(url))
}

/** Blocking. Throws on any failure, including an error status. */
fun httpGet(url: String): String {
    val c = URL(url).openConnection() as HttpURLConnection
    c.connectTimeout = 8_000
    c.readTimeout = 15_000
    try {
        return c.inputStream.bufferedReader().readText()
    } finally {
        c.disconnect()
    }
}

fun parseWeather(json: String): Weather {
    val o = JSONObject(json).getJSONObject("current")
    return Weather(o.getDouble("temperature_2m").roundToInt(), weatherText(o.getInt("weather_code"), o.getInt("is_day") == 1), o.optDouble("uv_index").toFloat().takeIf { it >= 0 })
}

/** WMO weather codes as used by Open-Meteo. */
fun weatherText(code: Int, day: Boolean): Int = when (code) {
    0, 1 -> if (day) R.string.wx_clear else R.string.wx_clear_night
    2, 3 -> R.string.wx_cloudy
    45, 48 -> R.string.wx_fog
    in 51..67, in 80..82 -> R.string.wx_rain
    in 71..77, 85, 86 -> R.string.wx_snow
    in 95..99 -> R.string.wx_storm
    else -> R.string.wx_cloudy
}
