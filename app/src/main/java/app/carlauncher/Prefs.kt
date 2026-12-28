package app.carlauncher

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.core.content.edit
import java.util.Locale

data class Accent(val color: Color) {
    /** Text and icons drawn on top of the accent. */
    val on: Color get() = if (color.luminance() > 0.35f) Color(0xFF14100A) else Color.White
}

val PRESETS = listOf(
    "RS Red" to Accent(Color(0xFFE5203B)),
    "e:HEV Blue" to Accent(Color(0xFF2684FF)),
    "Amber" to Accent(Color(0xFFFFAA28)),
    "Mono" to Accent(Color(0xFFD6D9E0)),
)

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

    /** Hide the system bar while this launcher is on screen. */
    var hideBar by mutableStateOf(sp.getBoolean("hide_bar", true))
        private set

    fun chooseHideBar(hide: Boolean) {
        hideBar = hide
        sp.edit { putBoolean("hide_bar", hide) }
    }

    /** Off: trips are still counted, but the route and speeds are not kept. */
    var keepRoute by mutableStateOf(sp.getBoolean("keep_route", true))
        private set

    fun chooseKeepRoute(keep: Boolean) {
        keepRoute = keep
        sp.edit { putBoolean("keep_route", keep) }
    }

    var language: String
        get() = sp.getString("lang", "th")!!
        set(v) = sp.edit(commit = true) { putString("lang", v) } // the activity restarts right after

    /** Component chosen for a dock button, or null for the built-in guess. */
    fun slot(id: String): String? = sp.getString("slot_$id", null) ?: if (id.startsWith("half_")) slot(id.removePrefix("half_")) else null
    fun setSlot(id: String, component: String?) = sp.edit { putString("slot_$id", component) }

    var askedLocation: Boolean
        get() = sp.getBoolean("asked_location", false)
        set(v) = sp.edit { putBoolean("asked_location", v) }
}
