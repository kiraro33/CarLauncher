package app.carlauncher

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.location.LocationManagerCompat
import java.io.Closeable
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

private const val SEARCH = 15_000L
private const val PATIENCE = 60_000L // without a word from the car; a reader that goes on asking a parked car would drain its battery
private const val LONGEST = 10_000_000L // bytes of a recording

private fun now() = SystemClock.elapsedRealtime()

/** What these readers call themselves: OBDII, V-LINK, ELM327 and the like. */
internal fun looksLikeReader(name: String) = Regex("obd|elm|v-?link|vgate|veepeak|konnwei", RegexOption.IGNORE_CASE).containsMatchIn(name)

/**
 * An OBD-II reader on Bluetooth LE, tried out from the developer page. Everything the reader says goes into a file, which grows until it is saved;
 * the reading goes on behind other screens and ends by itself when the car no longer answers.
 */
@SuppressLint("MissingPermission") // the page asks for what is missing() before it starts anything
internal class Obd private constructor(private val context: Context) {
    enum class Step(val text: Int?) { IDLE(null), SEARCHING(R.string.obd_searching), CONNECTING(R.string.obd_connecting), WAITING(R.string.obd_waiting), READING(R.string.obd_reading), ENDING(R.string.obd_ending) }
    class Found(val name: String, val device: BluetoothDevice)
    /** [text] is null when the car did not answer. */
    class Value(val text: String?, val changedAt: Long)

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val file = File(context.filesDir, "obd-recording.txt")
    private val clock = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)

    var step by mutableStateOf(Step.IDLE)
        private set
    /** Why it ended, or could not start. */
    var trouble by mutableStateOf<Int?>(null)
        private set
    val found = mutableStateListOf<Found>()
    var values by mutableStateOf<Map<Ask, Value>>(emptyMap())
        private set
    var kept by mutableStateOf(file.exists())
        private set

    private var marks = 0
    @Volatile private var wanted = false
    @Volatile private var wire: BleWire? = null
    private var heardAt = 0L // only on the worker

    /** Asked of the system itself, as a head unit may name a newer Android than it runs. */
    private val newPermissions = runCatching { context.packageManager.getPermissionInfo(Manifest.permission.BLUETOOTH_SCAN, 0) }.isSuccess

    fun missing() = (if (newPermissions) listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT) else listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        .filter { context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }

    private val scanner get() = context.getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeScanner // null while Bluetooth is off
    private val seen = object : ScanCallback() {
        override fun onScanResult(type: Int, result: ScanResult) {
            val name = (result.scanRecord?.deviceName ?: result.device.name)?.trim().orEmpty()
            if (step == Step.SEARCHING && name.isNotEmpty() && found.none { it.device == result.device }) found += Found(name, result.device)
        }
        override fun onScanFailed(code: Int) { endSearch(); trouble = R.string.obd_search_failed }
    }
    private val searched = Runnable { endSearch() }

    fun search() {
        found.clear()
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        trouble = when {
            missing().isNotEmpty() -> R.string.obd_not_allowed
            adapter == null -> R.string.obd_no_bluetooth
            !adapter.isEnabled -> R.string.obd_bluetooth_off
            // older Android finds nothing then, without saying so
            !newPermissions && !LocationManagerCompat.isLocationEnabled(context.getSystemService(LocationManager::class.java)) -> R.string.obd_gps_off
            else -> null
        }
        if (trouble != null) return
        val started = runCatching { scanner!!.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), seen) }.isSuccess
        if (!started) { trouble = R.string.obd_search_failed; return }
        step = Step.SEARCHING
        main.postDelayed(searched, SEARCH)
    }

    fun endSearch() {
        main.removeCallbacks(searched)
        runCatching { scanner?.stopScan(seen) }
        if (step == Step.SEARCHING) step = Step.IDLE
        if (found.isEmpty()) trouble = R.string.obd_not_found
    }

    fun connect(reader: Found) {
        endSearch()
        if (step != Step.IDLE) return
        found.clear()
        trouble = null
        step = Step.CONNECTING
        wanted = true
        worker.execute { read(reader) }
    }

    /** Ends the reading and hands the place of the file to [done], or null when it could not be saved; then it is kept for another try. */
    fun finish(done: (String?) -> Unit) {
        if (step != Step.IDLE) step = Step.ENDING
        kept = false // no second save of the same file while this one runs
        wanted = false
        wire?.close()
        worker.execute {
            val place = runCatching { context.saveToDownloads("obd-${stamp()}.txt", "text/plain") { out -> file.inputStream().use { it.copyTo(out) } } }.getOrNull()
            if (place != null) file.delete()
            main.post { if (place != null) marks = 0 else kept = true; done(place) }
        }
    }

    /** Notes the time of something that happens in the car right now, and tells its number, or null when it could not be written down. */
    fun mark(): Int? = (marks + 1).takeIf { note("=== $it ===") }?.also { marks = it }

    private fun note(line: String) = synchronized(file) { runCatching { file.appendText("${clock.format(Date())}  $line\n") }.isSuccess }

    private fun show(now: Step) = main.post { if (step != Step.ENDING) step = now }

    private fun goesOn() = wanted && now() - heardAt < PATIENCE && file.length() < LONGEST

    private fun read(reader: Found) {
        note("CarLauncher ${BuildConfig.VERSION_NAME}, ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (${Build.VERSION.SDK_INT}), ${Build.DISPLAY}, reader ${reader.name}")
        main.post { kept = true }
        heardAt = now()
        var end = R.string.obd_unreachable
        val misses = HashMap<String, Int>()
        while (goesOn()) {
            show(Step.CONNECTING)
            try {
                BleWire(context, reader.device, ::note).use { w ->
                    wire = w
                    if (!wanted || !w.open()) return@use
                    end = R.string.obd_no_reader
                    val elm = w.channels().firstNotNullOfOrNull { c -> if (w.listen(c)) Elm(w, misses, ::note).takeIf { it.reset() } else null } ?: return@use
                    end = R.string.obd_car_silent
                    talk(elm)
                }
            } catch (e: RuntimeException) { // Bluetooth was switched off under us: no reason to take the home screen down
                note("$e")
            }
            wire = null
            if (goesOn()) Thread.sleep(2_000)
        }
        if (file.length() >= LONGEST) end = R.string.obd_full
        val stopped = !wanted
        wanted = false
        note("end")
        main.post { step = Step.IDLE; values = emptyMap(); trouble = end.takeIf { !stopped } }
    }

    private fun talk(elm: Elm) {
        show(Step.WAITING)
        while (!elm.wake()) {
            if (elm.missed || !goesOn()) return
            Thread.sleep(2_000)
        }
        heardAt = now()
        show(Step.READING)
        for ((command, ecu) in ONCE) if (!elm.missed) elm.ask(command, ecu)
        val (often, rare) = ASKS.partition { it.often }
        var turn = 0
        while (!elm.missed && goesOn()) for (ask in often + rare[turn++ % rare.size]) {
            val told = elm.ask(ask.command, ask.ecu)
            if (elm.missed) return // also when the connection is lost: read() makes a new one
            if (told.isNotEmpty()) heardAt = now()
            val text = told.mapNotNull(ask::says).let { all -> if (ask.command == "03") all.filter { it.isNotEmpty() }.distinct().joinToString(" ").takeIf { all.isNotEmpty() } else all.firstOrNull() }
            main.post {
                val old = values[ask]
                if (step == Step.READING && (old == null || old.text != text)) values = values + (ask to Value(text, if (old == null) 0 else System.nanoTime()))
            }
        }
    }

    companion object {
        @SuppressLint("StaticFieldLeak") // the application, not a screen
        private var instance: Obd? = null
        @Synchronized
        fun get(context: Context) = instance ?: Obd(context.applicationContext).also { instance = it }
    }
}

private fun short(id: String) = UUID.fromString("0000$id-0000-1000-8000-00805f9b34fb")
private val SWITCH_ON = short("2902") // where a reader is told to send by itself
private val NOT_A_LINE = setOf("1800", "1801", "180a", "180f").map(::short)
private val KNOWN_LINES = listOf("fff0", "ffe0", "18f0").map(::short)
private const val TELLS = BluetoothGattCharacteristic.PROPERTY_NOTIFY or BluetoothGattCharacteristic.PROPERTY_INDICATE
private const val TAKES = BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE

/** A line of text over Bluetooth LE. Made for one thread that waits; only [close] may come from another. */
@SuppressLint("MissingPermission")
@Suppress("DEPRECATION", "OVERRIDE_DEPRECATION") // what replaces them needs Android 13
private class BleWire(context: Context, device: BluetoothDevice, private val note: (String) -> Unit) : Wire, Closeable {
    class Channel(val write: BluetoothGattCharacteristic, val hear: BluetoothGattCharacteristic)

    private val steps = LinkedBlockingQueue<Boolean>()
    private val heard = LinkedBlockingQueue<String>()
    private var channel: Channel? = null
    @Volatile var lost = false
        private set

    private val events = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, state: Int) {
            note("bluetooth ${if (state == BluetoothProfile.STATE_CONNECTED) "connected" else "disconnected"}, status $status")
            if (state == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) steps.offer(true) else letGo()
        }
        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) { steps.offer(status == BluetoothGatt.GATT_SUCCESS) }
        override fun onDescriptorWrite(gatt: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) { steps.offer(status == BluetoothGatt.GATT_SUCCESS) }
        override fun onCharacteristicChanged(gatt: BluetoothGatt, c: BluetoothGattCharacteristic) { c.value?.let(::take) }
        override fun onCharacteristicChanged(gatt: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) = take(value) // Android 13 calls this one instead
    }
    private val gatt: BluetoothGatt? = device.connectGatt(context, false, events, BluetoothDevice.TRANSPORT_LE)

    private fun take(bytes: ByteArray) { heard.offer(String(bytes, Charsets.ISO_8859_1)) }

    private fun letGo() { lost = true; steps.offer(false); heard.offer("") }

    private fun step(millis: Long, start: () -> Boolean): Boolean {
        steps.clear()
        return !lost && start() && steps.poll(millis, TimeUnit.MILLISECONDS) == true
    }

    fun open(): Boolean {
        val near = gatt != null && steps.poll(20, TimeUnit.SECONDS) == true
        if (!near || !step(10_000) { gatt!!.discoverServices() }) { note(if (near) "no services" else "no connection"); return false }
        for (s in gatt!!.services) note("service ${s.uuid}: " + s.characteristics.joinToString { "${it.uuid} (${it.properties})" })
        return true
    }

    /** Each maker has its own numbers for the line, so whatever could be one is tried, the usual ones first. */
    fun channels() = gatt?.services.orEmpty().filter { it.uuid !in NOT_A_LINE }.sortedBy { s -> KNOWN_LINES.indexOf(s.uuid).let { if (it < 0) KNOWN_LINES.size else it } }.mapNotNull { s ->
        val hear = s.characteristics.firstOrNull { it.properties and TELLS != 0 } ?: return@mapNotNull null
        val write = s.characteristics.filter { it.properties and TAKES != 0 }.minByOrNull { it === hear } ?: return@mapNotNull null
        Channel(write, hear)
    }

    fun listen(c: Channel): Boolean {
        if (gatt?.setCharacteristicNotification(c.hear, true) != true) return false
        channel = c
        val switch = c.hear.getDescriptor(SWITCH_ON) ?: return true
        switch.value = if (c.hear.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE else BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
        return step(30_000) { gatt.writeDescriptor(switch) } // Android may ask for the reader's PIN here
    }

    override fun ask(line: String, millis: Long): String? {
        val c = channel?.write ?: return null
        heard.clear()
        c.value = "$line\r".toByteArray()
        c.writeType = if (c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0) BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT else BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        var tries = 0
        while (gatt?.writeCharacteristic(c) != true) { // still busy with the line before
            if (lost || ++tries > 20) return null
            Thread.sleep(50)
        }
        val end = now() + millis
        val all = StringBuilder()
        while (!lost) {
            all.append(heard.poll(end - now(), TimeUnit.MILLISECONDS) ?: return null)
            if ('>' in all) return all.substring(0, all.indexOf(">")).filter { it != '\u0000' }
        }
        return null
    }

    override fun close() {
        letGo()
        gatt?.disconnect()
        gatt?.close()
    }
}
