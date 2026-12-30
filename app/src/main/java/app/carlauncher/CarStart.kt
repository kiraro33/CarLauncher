package app.carlauncher

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log

/** Asks Android, not our own switch: the user may have backed out of the system's home picker. */
fun Context.isOurHome() = packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)
    ?.activityInfo?.packageName == packageName

private fun Context.homeIntent() = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

/** Whatever wakes this app after the car starts (boot, music access), it begins here. */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) = CarStart.check(c, "screen on")
        }, IntentFilter(Intent.ACTION_SCREEN_ON))
        CarStart.check(this, "process")
        CarValues.get(this) // goes on with a recording, if there is one
    }
}

/** Android starts us through this at boot, and after an update, which closed our screen. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) CarStart.check(context, "boot completed")
        else if (context.isOurHome() && Settings.canDrawOverlays(context)) context.tryStart(context.homeIntent())
    }
}

internal enum class Start { UP, HOLD, COVERED_AGAIN, GIVE_UP, ASLEEP, ASK, REVERSE, OPEN }

/**
 * What to do about our screen after a start of the car. [upFor]: for how long it is in front, null when something else is. [sinceBoot]: during the
 * first minute the unit is still putting up screens of its own. [covered]: how often ours was covered after it [wasUp]; it could be the camera.
 * [pending]: the car has not answered yet, so [reversing] means nothing. Never opens anything before knowing whether the car is in reverse.
 */
internal fun startStep(upFor: Long?, sinceBoot: Long, touched: Boolean, wasUp: Boolean, covered: Int, tries: Int, screenOn: Boolean, pending: Boolean, reversing: Boolean): Start = when {
    upFor != null -> if (touched || (upFor > 8_000 && sinceBoot > 60_000)) Start.UP else Start.HOLD
    wasUp && covered >= 2 -> Start.COVERED_AGAIN
    tries >= 8 -> Start.GIVE_UP
    !screenOn -> Start.ASLEEP
    pending -> Start.ASK
    reversing -> Start.REVERSE
    else -> Start.OPEN
}

/**
 * Brings our home screen up once after each start of the car. Some head units open their own whatever the user chose,
 * and stop other apps when the car is switched off. Needs the permission to show over other apps: without it Android
 * does not let an app open its screen by itself.
 */
object CarStart {
    private val handler by lazy { Handler(HandlerThread("carstart").apply { start() }.looper) }
    private var busy = false // only touched on the handler's thread

    @Volatile private var inFrontSince = 0L // 0: another screen is in front
    @Volatile private var touched = false

    /** Changes with every boot, and on SPD units every time the car is switched off, also when the unit only sleeps. */
    private fun id(context: Context): String {
        val boot = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)
        return "$boot/${Settings.System.getString(context.contentResolver, "SPD_ACC_OFF_TIME").orEmpty()}"
    }

    /** Our screen came to the front, or left it. */
    fun front(context: Context, isUp: Boolean) {
        inFrontSince = if (isUp) SystemClock.elapsedRealtime() else 0
        if (isUp) check(context, "our home came up") // not the end of it: the unit may still put its own over ours
    }

    /** The user is at work here: from now on they decide what is in front. */
    fun touched() { touched = true }

    fun check(context: Context, why: String) {
        val app = context.applicationContext
        handler.post {
            if (busy || isDone(app)) return@post
            log("car started ($why)")
            if (!app.isOurHome()) return@post done(app, "we are not the home app")
            if (!Settings.canDrawOverlays(app)) return@post done(app, "not allowed to show over other apps")
            busy = true
            touched = false
            watch(app, CarData(app).apply { connect() }, tries = 0, covered = 0, wasUp = false)
        }
    }

    /** Once a second until our screen has stayed in front. The unit may put its own home over ours, but only so often: it could be the camera. */
    private fun watch(app: Context, car: CarData, tries: Int, covered: Int, wasUp: Boolean) {
        fun next(wait: Long, t: Int = tries, c: Int = covered, up: Boolean = wasUp) = handler.postDelayed({ watch(app, car, t, c, up) }, wait)
        fun end(line: String) { done(app, line); car.disconnect(); busy = false }
        val since = inFrontSince
        val now = SystemClock.elapsedRealtime()
        val pending = car.pending // before asking for the gear: an answer that comes in between must not count as "not in reverse"
        val step = startStep(
            upFor = if (since > 0) now - since else null, sinceBoot = now, touched = touched, wasUp = wasUp, covered = covered, tries = tries,
            screenOn = app.getSystemService(PowerManager::class.java).isInteractive, pending = pending, reversing = car.reversing(),
        )
        when (step) {
            Start.UP -> end("our home is up")
            Start.HOLD -> next(1_000, up = true)
            Start.COVERED_AGAIN -> end("covered again, leaving it")
            Start.GIVE_UP -> end("gave up")
            Start.ASLEEP -> next(2_000)
            Start.ASK -> next(300)
            Start.REVERSE -> { log("in reverse, waiting"); next(2_000) }
            Start.OPEN -> {
                log(if (wasUp) "covered, opening ours" else "opening ours")
                // as the home key does it: opened like any other app, the first press of that key beside a map would leave the map in front
                runCatching { app.startActivity(app.homeIntent()) }.onFailure { log("refused: $it") }
                next(2_500, t = tries + 1, c = if (wasUp) covered + 1 else covered, up = false)
            }
        }
    }

    private fun isDone(app: Context) = prefs(app).getString("done", null) == id(app)

    private fun done(app: Context, line: String) {
        if (isDone(app)) return
        prefs(app).edit().putString("done", id(app)).apply()
        log(line)
    }

    private fun prefs(context: Context) = context.getSharedPreferences("start", Context.MODE_PRIVATE)
    private fun log(line: String) { Log.i("CarStart", line) }
}
