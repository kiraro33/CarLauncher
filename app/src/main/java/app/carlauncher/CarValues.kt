package app.carlauncher

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.setValue
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.concurrent.thread

/** Every number under which the car service may keep a value. */
private val EVERYTHING = listOf(
    10000..10100, 30000..30104, 40000..40034, 50000..50064, 60000..60016, 70000..70021, 80000..80005, 90000..90002,
    100000..100320, 110000..110093, 120000..120374, 140000..140110, 150000..150007, 160000..160095,
).flatten()

/** The unit's own apps that know the car: its settings and the service that understands the CAN box. */
private val CAR_APPS = listOf("com.spd.setting", "com.spd.spdsettings", "com.spd.iot", "com.spd.carinfo")

private const val LONGEST = 10_000_000L // bytes; a recording that was forgotten ends here

/** For the names of files. */
internal fun stamp() = SimpleDateFormat("yyyy-MM-dd-HHmmss", Locale.US).format(Date())

internal class Reading(val parts: Parts, val changedAt: Long)

/** The unit keeps here what the CAN box calls itself, as HD-RZ-01-1040-B1, and empties it when another car is chosen. */
internal fun canBox(context: Context) = runCatching { Settings.System.getString(context.contentResolver, "SETTING_CANBOX_VERSION") }.getOrNull()?.trim()?.ifEmpty { null }

/** The unit's settings about the car. No others, as those may be private, and no passwords. */
internal fun aboutCar(setting: String) = (setting.startsWith("SETTING_") || setting.startsWith("SPD_")) && "PASSWORD" !in setting

/**
 * What the car service holds, looked up while the developer page is open or a recording runs: the values listed twice a second, all others in turns.
 * Reading only. A recording is a file that grows with each change; as long as it exists it goes on, also after the car was switched off.
 */
internal class CarValues private constructor(private val context: Context) {
    private val handler = Handler(HandlerThread("carvalues").apply { start() }.looper)
    private val main = Handler(Looper.getMainLooper())
    private val file = File(context.filesDir, "car-recording.txt")

    /** Null without a car service. Drawn anew with every look, also when nothing changed: a colour has to fade and GPS may have gone. */
    var readings by mutableStateOf<Map<Int, Reading>?>(null, neverEqualPolicy())
        private set
    var recording by mutableStateOf(file.exists())
        private set

    // below: only touched on the handler's thread
    private val car = CarData(context)
    private val before = HashMap<Int, Parts>()
    private val listed = sortedMapOf<Int, Reading>()
    private val lines = StringBuilder()
    private val turns = EVERYTHING.chunked(EVERYTHING.size / 5 + 1)
    private val clock = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    private var turn = 0
    private var marks = 0
    private var watched = false
    private var writing = false

    init { if (recording) handler.post { begin() } }

    fun watch(on: Boolean) { handler.post { watched = on; restart() } }

    fun record() { recording = true; handler.post { begin() } }

    /** Notes the time of something that happens in the car right now, and tells its number, or null when it could not be written down. */
    fun mark(done: (Int?) -> Unit) {
        handler.post {
            val number = ++marks
            note("=== $number ===")
            val kept = write()
            main.post { done(number.takeIf { kept }) }
        }
    }

    private fun begin() {
        writing = true
        before.clear() // so that every value is written down once
        note("CarLauncher ${BuildConfig.VERSION_NAME}, ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}, ${Build.DISPLAY}, CAN box ${canBox(context)}")
        runCatching {
            context.contentResolver.query(Settings.System.CONTENT_URI, arrayOf("name", "value"), null, null, "name")?.use {
                while (it.moveToNext()) if (aboutCar(it.getString(0))) note("${it.getString(0)} = ${it.getString(1)}")
            }
        }
        restart()
    }

    private fun restart() {
        handler.removeCallbacks(look)
        if (watched || writing) return look.run()
        car.disconnect()
        before.clear()
        listed.clear()
        main.post { readings = null }
    }

    private val look = object : Runnable {
        override fun run() {
            car.connect()
            for (what in MAIN.map { it.first } + listed.keys + turns[turn++ % turns.size]) {
                val now = car.anything(what) ?: continue
                val old = before.put(what, now)
                val changed = old != null && old != now
                val says = plain(now, what in FUEL) != null
                if (changed || what !in listed && (says || MAIN.any { it.first == what })) listed[what] = Reading(now, if (changed) System.nanoTime() else 0)
                if (changed || old == null && says) note("$what ${now.entries.joinToString(" ") { (part, value) -> "$part=$value".removePrefix("=") }}")
            }
            write()
            val all = if (car.connected) listed.toMap() else null
            main.post { readings = all }
            handler.removeCallbacks(this) // write() may have started the next look
            if (watched || writing) handler.postDelayed(this, 500) // or ended the recording
        }
    }

    private fun note(line: String) {
        if (writing) lines.append(clock.format(Date())).append("  ").append(line.replace('\n', ' ')).append('\n')
    }

    private fun write(): Boolean {
        if (!writing) return false
        val kept = runCatching { file.appendText(lines.toString()) }.isSuccess // without room for it, that part is lost
        lines.clear()
        if (file.length() <= LONGEST || save {}) return kept
        writing = false // not to be copied again and again: the file waits for the button, or for the next start
        restart()
        return kept
    }

    /** Ends the recording and hands its place to [done], or null when it could not be saved; then it goes on. */
    fun finish(done: (String?) -> Unit) { handler.post { write(); if (writing || file.exists()) save(done) } }

    private fun save(done: (String?) -> Unit): Boolean {
        val place = runCatching { context.saveToDownloads("canbus-${stamp()}.txt", "text/plain") { out -> file.inputStream().use { it.copyTo(out) } } }.getOrNull()
        if (place != null) {
            file.delete()
            writing = false
            marks = 0
            restart()
        }
        main.post { recording = place == null; done(place) }
        return place != null
    }

    /** Copies the unit's car apps, as they are, into one zip. Null when there are none or it cannot be written. */
    fun copyApps(done: (String?) -> Unit) {
        thread {
            val apps = CAR_APPS.mapNotNull { runCatching { context.packageManager.getApplicationInfo(it, 0) }.getOrNull() }
            val place = if (apps.isEmpty()) null else runCatching {
                context.saveToDownloads("car-settings-${stamp()}.zip", "application/zip") { out ->
                    val zip = ZipOutputStream(out).apply { setLevel(Deflater.BEST_SPEED) }
                    for (app in apps) for (path in listOf(app.sourceDir) + app.splitSourceDirs.orEmpty()) File(path).inputStream().use {
                        zip.putNextEntry(ZipEntry("${app.packageName}/${File(path).name}"))
                        it.copyTo(zip)
                        zip.closeEntry()
                    }
                    zip.finish()
                }
            }.getOrNull()
            main.post { done(place) }
        }
    }

    companion object {
        private var instance: CarValues? = null
        @Synchronized
        fun get(context: Context) = instance ?: CarValues(context.applicationContext).also { instance = it }
    }
}
