package app.carlauncher

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import java.util.Locale
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

/** The parts of one value by name; a value without parts has one with an empty name. */
internal typealias Parts = Map<String, Any?>

private const val RANGE = 100011
private const val TRIP_A = 100150
private const val TRIPS_BEFORE = 100151
private const val BATTERY = 160006
private const val COOLING = 30000
private const val FAN = 30004
private const val TEMPERATURE = 30006

/** Always listed, in this order. */
internal val MAIN = listOf(
    RANGE to R.string.car_range, FUEL_AVERAGE to R.string.car_fuel_average, FUEL_NOW to R.string.car_fuel_now, ENERGY to R.string.car_flow, BATTERY to R.string.car_battery,
    TRIP_A to R.string.car_trip, STEERING to R.string.car_steering, TURN to R.string.car_turn, LIGHTS to R.string.car_lights, REVERSE to R.string.car_reverse, DOORS to R.string.car_doors,
    COOLING to R.string.car_ac, FAN to R.string.car_fan, TEMPERATURE to R.string.car_temperature,
)

/** Listed only once the car has filled them. */
private val NAMED = linkedMapOf(
    100047 to R.string.car_fuel_last, 100149 to R.string.car_fuel_trip, 100152 to R.string.car_fuel_history, TRIPS_BEFORE to R.string.car_trip_history,
    100148 to R.string.car_fuel_scale, 100153 to R.string.car_history_scale, 30002 to R.string.car_ac_auto, 30005 to R.string.car_recirculation, 30003 to R.string.car_fan_mode,
    30023 to R.string.car_outside, 100042 to R.string.car_rpm, 100043 to R.string.car_speed, 140080 to R.string.car_gear, 40022 to R.string.car_belt,
    140007 to R.string.car_sensor_front, 140006 to R.string.car_sensor_rear, 140008 to R.string.car_sensor_left, 140009 to R.string.car_sensor_right,
)
internal val FUEL = setOf(FUEL_NOW, FUEL_AVERAGE, 100047, 100149, 100152)
private val FUEL_UNITS = listOf("mpg", "km/l", "l/100 km")

private fun short(value: Any?): String = when (value) {
    is Float, is Double -> "%.2f".format(Locale.US, value).trimEnd('0').trimEnd('.')
    is List<*> -> value.joinToString(" ", transform = ::short)
    else -> value.toString()
}

private fun says(value: Any?): Boolean = when (value) {
    null, false, "" -> false
    is Number -> value.toDouble() != 0.0
    is List<*> -> value.any(::says)
    else -> true
}

/** A value in one line. Parts that say nothing are left out, and the only number needs no name. Null when nothing is left. */
internal fun plain(parts: Parts, fuel: Boolean = false): String? {
    val said = parts.filter { (name, value) -> says(value) && !(fuel && (name == "unit" || value is Number && value.toFloat() < 0)) } // the car has no such fuel use yet when it is below zero
    val unit = if (fuel) FUEL_UNITS.getOrNull(parts["unit"] as? Int ?: 0).orEmpty() else ""
    val text = said.entries.singleOrNull()?.takeIf { it.key in setOf("", "value", "record") }?.let { short(it.value) } ?: said.entries.joinToString(" · ") { "${it.key} ${short(it.value)}" }
    return text.ifEmpty { null }?.let { "$it $unit".trim() }
}

/** Every value the car tells, for whoever wants to know what could be built from it. A value that has just changed is coloured. */
@Composable
internal fun Developer(accent: Accent, message: (Int, String?) -> Unit) = Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), Arrangement.spacedBy(16.dp)) {
    val context = LocalContext.current
    val car = remember { CarValues.get(context) }
    LifecycleStartEffect(car) { car.watch(true); onStopOrDispose { car.watch(false) } }
    val values = car.readings
    val box = remember(values) { canBox(context) }
    fun saved(place: String?) = if (place != null) message(R.string.exported, place) else message(R.string.export_failed, null)
    Item(R.string.dev_record) {
        if (car.recording) Pill(stringResource(R.string.dev_mark)) { car.mark { if (it != null) message(R.string.dev_marked, "$it") else saved(null) } }
        Pill(stringResource(if (car.recording) R.string.dev_stop else R.string.dev_start), if (car.recording) accent.color else Tile, if (car.recording) accent.on else Ink) { if (car.recording) car.finish(::saved) else car.record() }
    }
    Item(R.string.dev_apps) {
        var copying by remember { mutableStateOf(false) }
        Pill(stringResource(if (copying) R.string.dev_copying else R.string.dev_copy)) { if (!copying) { copying = true; car.copyApps { copying = false; saved(it) } } }
    }
    Reader(accent, message)
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        val column = Modifier.weight(1f).card(32).padding(horizontal = 36.dp, vertical = 24.dp)
        Column(column) {
            Heading(stringResource(R.string.dev_box))
            Line(stringResource(R.string.dev_box_model), box, false, accent)
            Spacer(Modifier.height(24.dp))
            Heading(stringResource(if (values == null) R.string.dev_none else R.string.dev_main))
            if (values != null) MAIN.forEach { (what, name) ->
                val reading = values[what]
                Line(stringResource(name), reading?.let { main(what, it.parts) }, reading.isFresh, accent)
            }
        }
        if (values != null) Column(column) {
            val others = values.keys - MAIN.map { it.first }.toSet()
            Heading(stringResource(R.string.dev_others, others.size))
            (NAMED.keys.filter { it in others } + (others - NAMED.keys)).forEach { what ->
                val reading = values.getValue(what)
                val text = (plain(reading.parts, what in FUEL) ?: "0") + if (what == TRIPS_BEFORE) " km" else ""
                Line(NAMED[what]?.let { stringResource(it) } ?: stringResource(R.string.dev_number, "$what"), text, reading.isFresh, accent)
            }
        }
    }
}

/** An OBD-II reader: found, connected, and what the car answers through it. */
@Composable
private fun Reader(accent: Accent, message: (Int, String?) -> Unit) {
    val obd = Obd.get(LocalContext.current)
    val activity = LocalActivity.current
    fun refusedOnce() = activity != null && obd.missing().any(activity::shouldShowRequestPermissionRationale)
    var refused by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        obd.search()
        // after two refusals Android no longer shows its question, so go to the app's own page instead
        if (obd.missing().isNotEmpty() && !refused && !refusedOnce()) activity?.tryStart(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${activity.packageName}")))
    }
    val save = { obd.finish { if (it != null) message(R.string.exported, it) else message(R.string.export_failed, null) } }
    Item(R.string.obd) {
        (obd.step.text ?: obd.trouble)?.let { Txt(stringResource(it), 30, Dim) }
        when (obd.step) {
            Obd.Step.IDLE -> {
                if (obd.kept) Pill(stringResource(R.string.export), onClick = save)
                Pill(stringResource(R.string.obd_search)) { obd.missing().let { if (it.isEmpty()) obd.search() else { refused = refusedOnce(); ask.launch(it.toTypedArray()) } } }
            }
            Obd.Step.SEARCHING -> Pill(stringResource(R.string.obd_stop), onClick = obd::endSearch)
            Obd.Step.ENDING -> {}
            else -> {
                Pill(stringResource(R.string.dev_mark)) { obd.mark().let { if (it != null) message(R.string.dev_marked, "$it") else message(R.string.export_failed, null) } }
                Pill(stringResource(R.string.dev_stop), accent.color, accent.on, onClick = save)
            }
        }
    }
    obd.found.sortedByDescending { looksLikeReader(it.name) }.forEach { Item(it.name) { Pill(stringResource(R.string.obd_connect), if (looksLikeReader(it.name)) accent.color else Tile, if (looksLikeReader(it.name)) accent.on else Ink) { obd.connect(it) } } }
    if (obd.step == Obd.Step.READING) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        var tick by remember { mutableIntStateOf(0) }
        LaunchedEffect(Unit) { while (true) { delay(500); tick++ } } // the colour has to fade also when nothing changes any more
        ASKS.chunked((ASKS.size + 1) / 2).forEach { asks ->
            Column(Modifier.weight(1f).card(32).padding(horizontal = 36.dp, vertical = 24.dp)) {
                asks.forEach { ask ->
                    val value = obd.values[ask]
                    val text = when {
                        ask.name == R.string.obd_brake -> value?.text?.let { stringResource(if (it == "1") R.string.dev_on else R.string.dev_off) }
                        value?.text == "" -> stringResource(R.string.dev_nothing)
                        else -> value?.text
                    }
                    Line(stringResource(ask.name), text, remember(value, tick) { isFresh(value?.changedAt) }, accent)
                }
            }
        }
    }
}

@Composable
private fun Heading(text: String) = Txt(text, 30, Dim, bold = true)

private val Reading?.isFresh get() = isFresh(this?.changedAt)
private fun isFresh(changedAt: Long?) = changedAt != null && changedAt != 0L && System.nanoTime() - changedAt < 2_000_000_000

/** [said] is null for what the car, or the unit, does not tell. */
@Composable
private fun Line(name: String, said: String?, fresh: Boolean, accent: Accent) {
    Box(Modifier.padding(top = 4.dp).fillMaxWidth().height(2.dp).background(Tile))
    Row(Modifier.fillMaxWidth().height(80.dp), Arrangement.spacedBy(20.dp), Alignment.CenterVertically) {
        Txt(name, 30, modifier = Modifier.weight(1f))
        Txt(said ?: stringResource(R.string.dev_no_value), if (said == null) 26 else 32, if (fresh) accent.color else if (said == null) Dim else Ink, Modifier.widthIn(max = 380.dp), bold = fresh)
    }
}

@Composable
private fun main(what: Int, parts: Parts): String? {
    val number = (parts[""] ?: parts["value"]) as? Number
    @Composable fun either(on: Int, off: Int = R.string.dev_off) = number?.let { stringResource(if (it.toInt() != 0) on else off) }
    @Composable fun those(vararg names: Pair<String, Int>) =
        names.filter { says(parts[it.first]) }.map { stringResource(it.second) }.joinToString(", ").ifEmpty { stringResource(R.string.dev_nothing) }
    return when (what) {
        RANGE, TRIP_A -> plain(mapOf("" to number))?.let { "$it km" }
        in FUEL -> plain(parts, fuel = true)
        ENERGY -> those("engineBattery" to R.string.flow_engine_battery, "engineWheel" to R.string.flow_engine_wheel, "batteryWheel" to R.string.flow_battery_wheel, "wheelBattery" to R.string.flow_wheel_battery)
        STEERING -> number?.let {
            val degrees = (it.toFloat() * 540).roundToInt()
            "${abs(degrees)}°" + if (degrees == 0) "" else " " + stringResource(if (degrees > 0) R.string.dev_right else R.string.dev_left)
        }
        TURN -> when (number?.toInt()) { null -> null; TURN_LEFT -> stringResource(R.string.dev_left); TURN_RIGHT -> stringResource(R.string.dev_right); 3 -> stringResource(R.string.dev_both); else -> stringResource(R.string.dev_off) }
        DOORS -> those("frontLeft" to R.string.door_fl, "frontRight" to R.string.door_fr, "rearLeft" to R.string.door_rl, "rearRight" to R.string.door_rr, "trunk" to R.string.door_trunk, "hood" to R.string.door_hood)
        LIGHTS, REVERSE, COOLING -> either(R.string.dev_on)
        TEMPERATURE -> plain(mapOf("" to number))?.let { "$it °C" }
        else -> number?.let(::short)
    }
}
