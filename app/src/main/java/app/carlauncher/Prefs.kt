package app.carlauncher

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.edit
import java.util.Locale

data class Accent(val color: Color) {
    /** Text and icons drawn on top of the accent. */
    val on: Color get() = if (color.luminance() > 0.35f) Color(0xFF14100A) else Color.White
}

val PRESETS = listOf(
    Color(0xFFE5203B) to R.string.color_red, Color(0xFF2684FF) to R.string.color_blue, Color(0xFFFFAA28) to R.string.color_amber, Color(0xFFD6D9E0) to R.string.color_mono,
    Color(0xFF35C28A) to R.string.color_green, Color(0xFF9B6BFF) to R.string.color_purple, Color(0xFFFF6FA5) to R.string.color_pink,
)

/** The white the car was rendered in, so this one needs no mixing. */
val WHITE_PAINT = Color(0xFFF4F5F7)
val PAINTS = listOf(
    WHITE_PAINT to R.string.color_white, Color(0xFF060606) to R.string.color_black, Color(0xFF565C64) to R.string.color_grey, Color(0xFF9A0F1C) to R.string.color_red,
    Color(0xFF17356F) to R.string.color_blue, Color(0xFF9C9078) to R.string.color_sand, Color(0xFF24523B) to R.string.color_green,
)

/** A switch that is remembered. */
class Flag(private val sp: SharedPreferences, private val key: String, default: Boolean = true) {
    var on by mutableStateOf(sp.getBoolean(key, default))
        private set

    fun set(value: Boolean) { on = value; sp.edit { putBoolean(key, value) } }
}

/** The head unit is often left in English, so the app has its own language switch. */
fun Context.inAppLanguage(): Context =
    createConfigurationContext(resources.configuration.apply { setLocale(Locale.forLanguageTag(Prefs(this@inAppLanguage).language)) })

/** Everything the launcher remembers, except trips. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("launcher", Context.MODE_PRIVATE)

    var accent by mutableStateOf(Accent(Color(sp.getInt("accent", 0xFFE5203B.toInt()))))
        private set

    fun chooseAccent(value: Accent) {
        accent = value
        val c = value.color
        sp.edit { putInt("accent", android.graphics.Color.rgb((c.red * 255).toInt(), (c.green * 255).toInt(), (c.blue * 255).toInt())) }
    }

    /** The theme colour follows the sun, and the sky is shown behind the car. */
    val sky = Flag(sp, "sky", default = false)

    var model by mutableStateOf(CarModel.entries.firstOrNull { it.key == sp.getString("model", null) } ?: CarModel.RS25)
        private set

    fun chooseModel(value: CarModel) { model = value; sp.edit { putString("model", value.key) } }

    var paint by mutableStateOf(Color(sp.getInt("paint", WHITE_PAINT.toArgb())))
        private set

    fun choosePaint(value: Color) { paint = Color(value.toArgb()); sp.edit { putInt("paint", value.toArgb()) } }

    /** How strongly the theme colour lights the place around the car. */
    var glow by mutableFloatStateOf(sp.getFloat("glow", .5f))
        private set

    fun chooseGlow(value: Float) { glow = value; sp.edit { putFloat("glow", value) } }

    val air = Flag(sp, "show_air")
    val trip = Flag(sp, "show_trip")
    val fuel = Flag(sp, "show_fuel")
    val compass = Flag(sp, "show_compass")
    val speed = Flag(sp, "show_speed")
    /** Off at first: on a unit that shows the volume itself there would be two. */
    val volume = Flag(sp, "show_volume", default = false)
    val volumeKeys = Flag(sp, "show_volume_keys", default = false)
    val lines = Flag(sp, "road_lines")
    val asphalt = Flag(sp, "road_asphalt")
    val motion = Flag(sp, "motion")

    /** Whether Maps opens in half the screen, and each button of the home screen. Up to 1.2.2 there was one switch, "split", for all; what it said still counts. */
    val splitMaps = Flag(sp, "split_maps", sp.getBoolean("split", true))
    val splits by lazy { BAR_SLOTS.associate { it.id to Flag(sp, "split_${it.id}", sp.getBoolean("split", true)) } }

    /** Hide the system bar while this launcher is on screen. */
    val hideBar = Flag(sp, "hide_bar")

    /** Off: trips are still counted, but the route and speeds are not kept. */
    val keepRoute = Flag(sp, "keep_route")

    var language: String
        get() = sp.getString("lang", "th")!!
        set(v) = sp.edit(commit = true) { putString("lang", v) } // the activity restarts right after

    /** Component chosen for a dock button, or null for the built-in guess. */
    fun slot(id: String): String? = sp.getString("slot_$id", null)

    /** Takes the app off the button in [bar] where the user had put it before. */
    fun setSlot(slot: Slot, component: String?, bar: List<Slot>) = sp.edit {
        if (component != null) bar.filter { it.id != slot.id && slot(it.id) == component }.forEach { putString("slot_${it.id}", NO_APP) }
        putString("slot_${slot.id}", component)
    }

    fun resetSlots() {
        sp.edit { (BAR_SLOTS + HALF_SLOTS).forEach { remove("slot_${it.id}") } }
        splits.values.forEach { it.set(true) }
    }

    var askedLocation: Boolean
        get() = sp.getBoolean("asked_location", false)
        set(v) = sp.edit { putBoolean("asked_location", v) }
}
