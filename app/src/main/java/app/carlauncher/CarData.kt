package app.carlauncher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit

private const val PACKAGE = "com.spd.carinfo"
private const val GET_INT = 9 // the calls that change something in the car have other numbers, and none is ever made here
private const val GET_FLOAT = 10
private const val GET_BUNDLE = 12
internal const val REVERSE = 140011
internal const val DOORS = 50001
internal const val TURN = 140058 // 0 off, 1 left, 2 right, 3 both
internal const val TURN_LEFT = 1
internal const val TURN_RIGHT = 2
internal const val LIGHTS = 140059
internal const val FUEL_NOW = 100002
internal const val FUEL_AVERAGE = 100003
internal const val ENERGY = 160003
internal const val STEERING = 140057 // degrees of the steering wheel divided by 540, positive to the right

/** What the car says about its lamps and gear. Its CAN box sends nothing about high beam, fog lamps or brake: a raw log showed none. */
data class Lamps(val on: Boolean, val left: Boolean, val right: Boolean, val reverse: Boolean)

/** [average] in km/l. [now] is how far the bar for this moment is filled, from 0 to 1 at 50 km/l as on the dashboard. Null is what the car does not know. */
data class Fuel(val average: Float?, val now: Float?)

private const val PER_LITRE = 1 // the unit of a car set to km/l
private const val FULL_BAR = 50f

/** From the unit the car is set to: 0 is mpg (US), 1 km/l, 2 l/100 km. Zero stands for "not known yet". */
internal fun kmPerLitre(value: Float, unit: Int): Float? = when {
    !(value > 0) -> null
    unit == 0 -> value * .42514f
    unit == PER_LITRE -> value
    unit == 2 -> 100 / value
    else -> null
}

/** In l/100 km a long bar would mean the opposite, so then there is none. [value] stays far too low without the engine, where the dashboard shows a full bar. */
internal fun fuelBar(value: Float, unit: Int, onBattery: Boolean): Float? = when {
    unit != PER_LITRE -> null
    onBattery -> 1f
    value in 0f..FULL_BAR -> value / FULL_BAR
    else -> null
}

/** The car moves without its engine: the battery drives the wheels, or the wheels charge it. [flow] tells 1 for each way the energy goes. */
internal fun onBattery(flow: (String) -> Int) =
    flow("engineBattery") == 0 && flow("engineWheel") == 0 && (flow("batteryWheel") == 1 || flow("wheelBattery") == 1)

/** How far the front wheels are turned, in degrees, to the left when positive. An HR-V turns its steering wheel about 14 times as far. */
internal fun wheelAngle(steering: Float) = if (steering.isNaN()) 0f else (-steering * 540 / 14).coerceIn(-32f, 32f)

/** Asks the car service of SPD head units about the car. Reading only. */
class CarData(private val context: Context) {
    @Volatile private var service: IBinder? = null
    @Volatile private var bound = false
    @Volatile private var askedAt = 0L

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) { service = binder }
        override fun onServiceDisconnected(name: ComponentName) { service = null }
    }

    /** The car service exists but has not answered yet, so [reversing] cannot be trusted. During boot it may start after us. */
    val pending get() = bound && service == null && SystemClock.elapsedRealtime() - askedAt < 8_000

    /** Flag 0: joins the service if it runs, and never starts it. */
    fun connect() {
        askedAt = SystemClock.elapsedRealtime()
        if (!bound) bound = runCatching { context.bindService(Intent("$PACKAGE.service").setPackage(PACKAGE), connection, 0) }.getOrDefault(false)
    }

    fun disconnect() {
        if (bound) runCatching { context.unbindService(connection) }
        bound = false
        service = null
    }

    /** False also when the service does not say, or when this is another kind of head unit. */
    fun reversing() = (getInt(REVERSE) ?: 0) != 0

    fun turn() = getInt(TURN)

    fun lamps(): Lamps? {
        val turn = turn() ?: return null
        return Lamps(on = getInt(LIGHTS) == 1, left = turn == TURN_LEFT || turn == 3, right = turn == TURN_RIGHT || turn == 3, reverse = reversing())
    }

    fun doors(): Set<Door> {
        val state = getBundle(DOORS) ?: return emptySet()
        return Door.entries.filter { state.getInt(it.key) != 0 }.toSet()
    }

    /** Null while the car has not said anything: the service answers zero then, and below zero when the car has no average. */
    fun fuel(): Fuel? {
        val average = getBundle(FUEL_AVERAGE)?.takeIf { it.getFloat("value") != 0f } ?: return null
        val electric = getBundle(ENERGY)?.let { onBattery(it::getInt) } == true
        return Fuel(kmPerLitre(average.getFloat("value"), average.getInt("unit", -1)), getBundle(FUEL_NOW)?.let { fuelBar(it.getFloat("value", -1f), it.getInt("unit", -1), electric) })
    }

    fun steering(): Float = call(GET_FLOAT, STEERING) { it.readFloat() } ?: 0f

    val connected get() = service != null

    private val kinds = HashMap<Int, Int>()

    /** Any value, whatever its kind, by the names of its parts. Null when the service has none. */
    fun anything(what: Int): Map<String, Any?>? {
        for (kind in kinds[what]?.let(::listOf) ?: listOf(GET_INT, GET_FLOAT, GET_BUNDLE)) {
            val found = when (kind) {
                GET_INT -> getInt(what)?.let { mapOf("" to it) }
                GET_FLOAT -> call(GET_FLOAT, what) { it.readFloat() }?.let { mapOf("" to it) }
                else -> getBundle(what)?.let { b -> @Suppress("DEPRECATION") b.keySet().associateWith { comparable(b.get(it)) } } // the parts are of different types
            }
            if (found != null) return found.also { kinds[what] = kind }
        }
        return null
    }

    /** Two arrays are never equal, two lists with the same numbers are. */
    private fun comparable(value: Any?) = when (value) {
        is IntArray -> value.toList()
        is FloatArray -> value.toList()
        is ByteArray -> value.toList()
        is Array<*> -> value.toList()
        else -> value
    }

    private fun getInt(what: Int) = call(GET_INT, what) { it.readInt() }
    private fun getBundle(what: Int) = call(GET_BUNDLE, what) { if (it.readInt() != 0) Bundle.CREATOR.createFromParcel(it) else null }

    private fun <T> call(code: Int, what: Int, read: (Parcel) -> T?): T? {
        if (code != GET_INT && code != GET_FLOAT && code != GET_BUNDLE) return null
        val binder = service ?: return null
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken("$PACKAGE.ICarInfoAidlInterface")
            data.writeInt(what)
            data.writeInt(0)
            if (!binder.transact(code, data, reply, 0)) return null
            reply.readException()
            if (reply.dataAvail() > 0) read(reply) else null // empty when the value is of another kind
        } catch (_: Exception) { // the service went away
            null
        } finally {
            data.recycle()
            reply.recycle()
        }
    }
}

/** Lamps, doors, steering and fuel use of the car, looked up a few times a second while our screen is on. No lamps when the unit does not tell. */
class CarLive(context: Context) {
    private companion object { val handler by lazy { Handler(HandlerThread("carlive").apply { start() }.looper) } } // one for all screens: each split screen is a new one
    private val car = CarData(context)
    private val main = Handler(Looper.getMainLooper())
    private var leftAt = 0L
    private var rightAt = 0L

    var lamps by mutableStateOf<Lamps?>(null)
        private set
    var doors by mutableStateOf(emptySet<Door>())
        private set
    var steer by mutableFloatStateOf(0f)
        private set
    private val store = context.getSharedPreferences("car", Context.MODE_PRIVATE)

    /** Stays once the car has told an average for the first time, also over a restart, so that nothing on the screen comes and goes. */
    var fuel by mutableStateOf(store.getFloat("fuel", 0f).takeIf { it > 0 }?.let { Fuel(it, null) })
        private set
    private var round = 0

    private val look = object : Runnable {
        override fun run() {
            handler.postDelayed(this, 125)
            val wheels = wheelAngle(car.steering())
            main.post { steer = wheels }
            if (round++ % 2 != 0) return // the steering wheel moves faster than anything else
            if (round % 8 == 1) car.fuel().let { main.post { show(it) } }
            val now = SystemClock.elapsedRealtime()
            val seen = car.lamps()
            if (seen?.left == true) leftAt = now
            if (seen?.right == true) rightAt = now
            // the car may report each blink; we blink by ourselves, so bridge the dark halves
            val steady = seen?.copy(left = leftAt > 0 && now - leftAt < 900, right = rightAt > 0 && now - rightAt < 900)
            val open = car.doors()
            main.post { lamps = steady; doors = open }
        }
    }

    private fun show(told: Fuel?) {
        val average = told?.average
        if (average != null && average != fuel?.average) store.edit { putFloat("fuel", average) }
        fuel = if (told == null || average == null && fuel == null) fuel?.copy(now = null) else told
    }

    fun start() {
        car.connect()
        handler.removeCallbacks(look)
        handler.post(look)
    }

    fun stop() {
        handler.removeCallbacks(look)
        car.disconnect()
    }
}
