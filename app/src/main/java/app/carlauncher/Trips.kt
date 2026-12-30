package app.carlauncher

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteOpenHelper
import android.location.Location
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import java.io.File
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Times are GPS satellite time in milliseconds, not the head unit's clock. [end] is the last moment the car moved. */
data class Trip(val id: Long, val start: Long, val end: Long, val meters: Double, val maxKmh: Float) {
    val averageKmh get() = if (end > start) meters / (end - start) * 3600 else 0.0
}

/** [kmh] is the speed the GPS receiver measured itself; [accuracy] is its position error in metres. */
data class Point(val t: Long, val lat: Double, val lon: Double, val kmh: Float, val accuracy: Float)

const val TRIP_BREAK_MS = 30 * 60_000L
private const val KEEP_MS = 365 * 24 * 3600_000L

/** Trips that ended before this are deleted: a year back from the newest trip or from the clock, whichever is earlier. Either may be wrong, and must not wipe the history. */
fun keptSince(newest: Long, clock: Long) = minOf(newest, clock) - KEEP_MS

/** A longer stop starts a new trip; so does a clock that went backwards. */
fun startsNewTrip(last: Trip?, t: Long) = last == null || t - last.end > TRIP_BREAK_MS || t < last.start

/** Adds one reading. [meters] is the distance from [previous], the reading before it. */
fun advance(trip: Trip, previous: Point?, p: Point, meters: Double): Trip {
    val moving = p.kmh >= 3
    val gap = if (previous == null) 0 else p.t - previous.t
    // standing still, positions wander: only count that when the signal was away, as in a tunnel
    val counts = gap > 0 && (moving || gap > 10_000) && meters / gap * 3600 < 250
    return trip.copy(
        end = if (moving) maxOf(trip.end, p.t) else trip.end,
        meters = trip.meters + if (counts) meters else 0.0,
        maxKmh = if (p.accuracy <= 25) maxOf(trip.maxKmh, p.kmh) else trip.maxKmh,
    )
}

/** The reading nearest to a place on the time axis, 0 = first and 1 = last. Whole milliseconds: a Float cannot hold a date. */
fun indexAt(points: List<Point>, fraction: Float): Int {
    val t = points.first().t + (fraction.coerceIn(0f, 1f).toDouble() * (points.last().t - points.first().t)).toLong()
    val i = points.binarySearchBy(t) { it.t }
    if (i >= 0) return i
    val after = (-i - 1).coerceAtMost(points.lastIndex)
    val before = (after - 1).coerceAtLeast(0)
    return if (t - points[before].t <= points[after].t - t) before else after
}

/** One line per reading, with both local and UTC time so the file explains itself. */
fun tripCsv(points: List<Point>, zone: TimeZone): String {
    val local = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).apply { timeZone = zone }
    val utc = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
    return buildString {
        append("time_local,time_utc_gps,latitude,longitude,speed_kmh,position_error_m\n")
        points.forEach { append(String.format(Locale.US, "%s,%s,%.6f,%.6f,%.1f,%.0f\n", local.format(Date(it.t)), utc.format(Date(it.t)), it.lat, it.lon, it.kmh, it.accuracy)) }
    }
}

/** Writes a file into Download/CarLauncher, where any file manager finds it, and returns that place. */
fun Context.saveToDownloads(name: String, type: String, write: (OutputStream) -> Unit): String {
    if (Build.VERSION.SDK_INT < 29) {
        val file = File(getExternalFilesDir(null), name)
        file.outputStream().use(write)
        return file.path
    }
    val folder = Environment.DIRECTORY_DOWNLOADS + "/CarLauncher"
    val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
        put(MediaStore.Downloads.DISPLAY_NAME, name)
        put(MediaStore.Downloads.MIME_TYPE, type)
        put(MediaStore.Downloads.RELATIVE_PATH, folder)
    }) ?: error("no storage")
    try {
        contentResolver.openOutputStream(uri)!!.use(write)
    } catch (e: Exception) {
        contentResolver.delete(uri, null, null) // half a file looks like a good one
        throw e
    }
    // Android has given it another name when there was such a file already
    val given = runCatching { contentResolver.query(uri, arrayOf(MediaStore.Downloads.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull()
    return "$folder/${given ?: name}"
}

/** Records trips and answers for the history. Everything stays in a database on the head unit. */
class TripLog private constructor(private val context: Context) {
    private val db = Db(context).apply { setWriteAheadLoggingEnabled(true) }
    private val main = Handler(Looper.getMainLooper())
    private val store = context.getSharedPreferences("trips", Context.MODE_PRIVATE)
    private var trip: Trip? = null
    private var previous: Point? = null
    private var stored: Point? = null
    private var loaded = false

    /** The trip on the card, null before the first one. */
    var current by mutableStateOf<Trip?>(null)
        private set

    /** Null when the database cannot be read or written, as with a full storage. That may cost a trip, but never the home screen. */
    private fun <T> safely(what: () -> T): T? = try {
        what()
    } catch (e: SQLiteException) {
        null.also { Log.w("Trips", "database: $e") }
    }

    @Synchronized
    fun load() { safely(::open) }

    private fun open() {
        if (loaded) return
        val last = read("id DESC LIMIT 1").firstOrNull() // the last one recorded, whatever its date
        show(last?.takeIf { it.start != store.getLong("finished", 0) })
        loaded = true // not before: what could not be read is tried again
        val old = keptSince(last?.end ?: 0, System.currentTimeMillis())
        db.writableDatabase.run {
            delete("point", "trip IN (SELECT id FROM trip WHERE stop < ?)", arrayOf("$old"))
            delete("trip", "stop < ?", arrayOf("$old"))
        }
    }

    @Synchronized
    fun add(l: Location, keepRoute: Boolean) { safely { record(l, keepRoute) } }

    private fun record(l: Location, keepRoute: Boolean) {
        open()
        val p = Point(l.time, l.latitude, l.longitude, l.speed * 3.6f, l.accuracy)
        val meters = previous?.let { FloatArray(1).apply { Location.distanceBetween(it.lat, it.lon, p.lat, p.lon, this) }[0].toDouble() } ?: 0.0
        var t = trip
        if (startsNewTrip(t, p.t)) {
            if (p.kmh < 5) { previous = p; return } // parked: wait for the car to drive off
            t = Trip(0, p.t, p.t, 0.0, 0f)
            t = t.copy(id = db.writableDatabase.insertOrThrow("trip", null, values(t)))
            previous = null
            stored = null
        }
        val next = advance(t!!, previous, p, meters)
        previous = p
        show(next) // goes on counting also when it cannot be written down
        val s = stored
        // every reading while moving, a few while standing at a light
        if (s == null || p.kmh >= 3 || s.kmh >= 3 || p.t - s.t >= 30_000) {
            stored = p
            db.writableDatabase.run {
                beginTransaction()
                try {
                    if (keepRoute) insertWithOnConflict("point", null, ContentValues().apply {
                        put("trip", next.id); put("t", p.t); put("lat", p.lat); put("lon", p.lon); put("kmh", p.kmh); put("acc", p.accuracy)
                    }, SQLiteDatabase.CONFLICT_IGNORE)
                    update("trip", values(next), "id=?", arrayOf("${next.id}"))
                    setTransactionSuccessful()
                } finally {
                    endTransaction()
                }
            }
        }
    }

    /** The next drive starts a new trip, however short the stop, also when the car is switched off before it. */
    @Synchronized
    fun finish() {
        trip?.let { store.edit { putLong("finished", it.start) } } // not its id: that is given again after deleting
        show(null)
    }

    /** Null when they cannot be read, which is not the same as none. */
    @Synchronized
    fun trips(): List<Trip>? = safely { read("start DESC") }

    private fun read(order: String): List<Trip> =
        db.readableDatabase.rawQuery("SELECT id,start,stop,meters,max FROM trip ORDER BY $order", null).use { c ->
            List(c.count) { c.moveToNext(); Trip(c.getLong(0), c.getLong(1), c.getLong(2), c.getDouble(3), c.getFloat(4)) }
        }

    @Synchronized
    fun points(id: Long): List<Point>? = safely {
        db.readableDatabase.rawQuery("SELECT t,lat,lon,kmh,acc FROM point WHERE trip=? ORDER BY t", arrayOf("$id")).use { c ->
            List(c.count) { c.moveToNext(); Point(c.getLong(0), c.getDouble(1), c.getDouble(2), c.getFloat(3), c.getFloat(4)) }
        }
    }

    /** Null deletes all of them. False when it did not work. */
    @Synchronized
    fun delete(id: Long?): Boolean = safely {
        val which = id?.let { arrayOf("$it") }
        db.writableDatabase.delete("point", which?.let { "trip=?" }, which)
        db.writableDatabase.delete("trip", which?.let { "id=?" }, which)
        if (id == null || id == trip?.id) finish()
        true
    } ?: false

    /** Writes the trip where a file manager finds it, and returns that place. */
    fun export(trip: Trip): String {
        val name = "trip-" + SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.US).format(Date(trip.start)) + ".csv"
        val points = points(trip.id) ?: error("not readable")
        return context.saveToDownloads(name, "text/csv") { it.write(tripCsv(points, TimeZone.getDefault()).toByteArray()) }
    }

    private fun show(t: Trip?) {
        trip = t
        main.post { current = t }
    }

    private fun values(t: Trip) = ContentValues().apply {
        put("start", t.start); put("stop", t.end); put("meters", t.meters); put("max", t.maxKmh)
    }

    private class Db(context: Context) : SQLiteOpenHelper(context, "trips.db", null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE trip(id INTEGER PRIMARY KEY, start INTEGER NOT NULL, stop INTEGER NOT NULL, meters REAL NOT NULL, max REAL NOT NULL)")
            db.execSQL("CREATE TABLE point(trip INTEGER, t INTEGER, lat REAL, lon REAL, kmh REAL, acc REAL, PRIMARY KEY(trip, t)) WITHOUT ROWID")
        }
        override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {}
    }

    companion object {
        private var instance: TripLog? = null
        @Synchronized
        fun get(context: Context) = instance ?: TripLog(context.applicationContext).also { instance = it }
    }
}
