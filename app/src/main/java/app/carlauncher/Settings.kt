package app.carlauncher

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp

/** The pages of the settings, as listed on the left. */
enum class Section(val icon: ImageVector, val title: Int) {
    LOOK(Icons.Palette, R.string.set_look), BUTTONS(Icons.AllApps, R.string.set_buttons), SCREEN(Icons.Screen, R.string.set_screen),
    SYSTEM(Icons.Settings, R.string.set_system), ABOUT(Icons.Info, R.string.set_about),
    DEVELOPER(Icons.Code, R.string.set_developer),
}

/** What Android has allowed so far. */
class Allowed(val location: Boolean, val music: Boolean, val isHome: Boolean, val opensItself: Boolean)

class SettingsActions(
    val show: (Section) -> Unit,
    val setLanguage: (String) -> Unit,
    val changeSlot: (Slot) -> Unit,
    val resetSlots: () -> Unit,
    val allowLocation: () -> Unit,
    val allowMusic: () -> Unit,
    val setHome: (Boolean) -> Unit,
    val openItself: () -> Unit,
    val unitSettings: () -> Unit,
    val message: (Int, String?) -> Unit,
    val close: () -> Unit,
)

@Composable
fun SettingsSheet(section: Section, prefs: Prefs, accent: Accent, sky: Sky?, slots: Map<String, Button>, live: CarLive, allowed: Allowed, act: SettingsActions, preview: @Composable () -> Unit) =
    Sheet(stringResource(R.string.settings), act.close) {
        Row(Modifier.fillMaxSize().padding(bottom = 44.dp), Arrangement.spacedBy(40.dp)) {
            Column(Modifier.width(400.dp).fillMaxHeight(), Arrangement.spacedBy(12.dp)) {
                Section.entries.forEach { s ->
                    val on = s == section
                    Row(
                        Modifier.fillMaxWidth().height(116.dp).card(28, if (on) Tile else Color.Transparent).tap(28) { act.show(s) }.padding(horizontal = 28.dp),
                        Arrangement.spacedBy(24.dp), Alignment.CenterVertically,
                    ) {
                        Glyph(s.icon, null, 48, if (on) accent.color else Dim)
                        Txt(stringResource(s.title), 34, if (on) Ink else Dim, Modifier.weight(1f), bold = on)
                        if (s == Section.SYSTEM && !(allowed.location && allowed.music) || s == Section.ABOUT && Updates.waiting || s == Section.DEVELOPER && (CarValues.get(LocalContext.current).recording || Obd.get(LocalContext.current).kept)) Dot()
                    }
                }
            }
            when (section) {
                Section.LOOK -> Look(prefs, live, accent, sky)
                Section.BUTTONS -> Buttons(prefs, slots, accent, act)
                Section.SCREEN -> Screen(prefs, live.fuel != null, accent, act.setLanguage, preview)
                Section.SYSTEM -> Group {
                    Permission(R.string.perm_gps, allowed.location, accent, act.allowLocation)
                    Permission(R.string.perm_music, allowed.music, accent, act.allowMusic)
                    Toggle(R.string.use_as_home, allowed.isHome, accent, act.setHome)
                    if (allowed.isHome) Permission(R.string.auto_home, allowed.opensItself, accent, act.openItself)
                    Toggle(R.string.keep_route, prefs.keepRoute, accent)
                    Item(R.string.unit_settings) { Pill(stringResource(R.string.set_open), onClick = act.unitSettings) }
                }
                Section.ABOUT -> Group {
                    About("CarLauncher ${BuildConfig.VERSION_NAME}", "github.com/kiraro33/CarLauncher") { Update(accent) }
                    About(stringResource(R.string.about_car), stringResource(R.string.credits_car))
                    About(stringResource(R.string.about_car22), stringResource(R.string.credits_car22))
                    About(stringResource(R.string.about_altis), stringResource(R.string.credits_altis))
                    About(stringResource(R.string.about_map), "© OpenStreetMap, OpenMapTiles, OpenFreeMap")
                    About(stringResource(R.string.about_weather), "Open-Meteo.com")
                    About(stringResource(R.string.air), stringResource(R.string.credits_air))
                }
                Section.DEVELOPER -> Developer(accent, act.message)
            }
        }
    }

/** The car as it will be, with its colours right below. */
@Composable
private fun Look(prefs: Prefs, live: CarLive, accent: Accent, sky: Sky?) = Column(Modifier.fillMaxSize(), Arrangement.spacedBy(24.dp)) {
    Box(Modifier.fillMaxWidth().weight(1f).clip(androidx.compose.foundation.shape.RoundedCornerShape(40.dp)), Alignment.BottomCenter) {
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density * .92f, 1f)) { // the picture is a little higher than its place here
            Box(Modifier.fillMaxSize(), Alignment.BottomCenter) {
                Studio(accent.color, sky, middle = 775, up = -235, glow = prefs.glow)
                CarScene(accent, live.lamps, live.doors, live.steer, { 0 }, prefs.model, prefs.paint, prefs.lines.on, prefs.asphalt.on, Modifier.offset(y = 12.dp))
            }
        }
        Column(Modifier.align(Alignment.CenterStart).padding(start = 32.dp), Arrangement.spacedBy(16.dp)) {
            CarModel.entries.forEach { m -> Choice(m.title, m == prefs.model, accent) { prefs.chooseModel(m) } }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        val card = Modifier.weight(1f).card().padding(horizontal = 32.dp, vertical = 24.dp)
        Column(card, Arrangement.spacedBy(20.dp)) {
            Box(Modifier.height(72.dp), Alignment.Center) { Heading(R.string.set_paint, PAINTS.firstOrNull { it.first == prefs.paint }?.second) }
            Swatches(PAINTS.map { it.first }, prefs.paint, prefs::choosePaint)
            HueBar(prefs.paint, prefs::choosePaint)
            ShadeBar(prefs.paint, prefs::choosePaint)
        }
        Column(card, Arrangement.spacedBy(20.dp)) {
            val choose = { c: Color -> prefs.sky.set(false); prefs.chooseAccent(Accent(c)) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt(stringResource(R.string.accent), 34, bold = true, modifier = Modifier.weight(1f))
                Row(
                    Modifier.height(72.dp).card(24, if (sky != null) accent.color else Tile).tap(24) { prefs.sky.set(sky == null) }.padding(horizontal = 24.dp),
                    Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
                ) {
                    val ink = if (sky != null) accent.on else Ink
                    Glyph(Icons.Sun, null, 40, ink)
                    Txt(stringResource(R.string.set_sky), 30, ink, bold = true)
                }
            }
            Swatches(PRESETS.map { it.first }, accent.color, choose)
            HueBar(accent.color, choose)
            SlideBar(Brush.horizontalGradient(listOf(Color(0xFF26282F), accent.color)), prefs.glow, prefs::chooseGlow) // how strongly it lights the studio
        }
    }
}

/** The home screen as it will be on the left, and what can be switched on the right, where the driver sits. */
@Composable
private fun Screen(prefs: Prefs, fuelKnown: Boolean, accent: Accent, setLanguage: (String) -> Unit, preview: @Composable () -> Unit) = Row(Modifier.fillMaxSize(), Arrangement.spacedBy(24.dp)) {
    Column(Modifier.weight(1f).fillMaxHeight(), Arrangement.spacedBy(24.dp)) {
        Box(Modifier.weight(1f)) { preview() }
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Item(R.string.language) { listOf("th" to "ไทย", "en" to "English").forEach { (code, name) -> Choice(name, code == prefs.language, accent) { setLanguage(code) } } }
            Toggle(R.string.top_bar, !prefs.hideBar.on, accent) { prefs.hideBar.set(!it) }
        }
    }
    Column(Modifier.width(580.dp).fillMaxHeight().card().padding(vertical = 20.dp)) {
        @Composable fun line(label: Int, flag: Flag, known: Boolean = true) =
            Row(Modifier.fillMaxWidth().weight(1f).then(if (known) Modifier.tap(28) { flag.set(!flag.on) } else Modifier).padding(horizontal = 36.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Txt(stringResource(label), 32)
                    if (!known) Txt(stringResource(R.string.set_fuel_none), 26, Dim) // so that nobody looks for the switch
                }
                if (known) Switch(flag.on, accent)
            }
        line(R.string.air, prefs.air)
        line(R.string.set_trip, prefs.trip)
        line(R.string.set_compass, prefs.compass)
        line(R.string.set_speed, prefs.speed)
        line(R.string.set_fuel, prefs.fuel, fuelKnown)
        line(R.string.volume, prefs.volume)
        line(R.string.volume_keys, prefs.volumeKeys)
        line(R.string.set_lines, prefs.lines)
        line(R.string.set_asphalt, prefs.asphalt)
        line(R.string.set_motion, prefs.motion)
    }
}

@Composable
private fun Buttons(prefs: Prefs, slots: Map<String, Button>, accent: Accent, act: SettingsActions) = Column(Modifier.fillMaxSize(), Arrangement.spacedBy(24.dp)) {
    val context = LocalContext.current
    @Composable fun bar(title: Int, bar: List<Slot>, below: @Composable () -> Unit = {}) = Column(Modifier.fillMaxWidth().card().padding(horizontal = 32.dp, vertical = 28.dp), Arrangement.spacedBy(20.dp)) {
        Heading(title, null)
        Row(Modifier.height(168.dp), Arrangement.spacedBy(16.dp)) {
            bar.forEach { SlotTile(it, slots, Tile, act.changeSlot, act.changeSlot) }
            repeat(BAR_SLOTS.size - bar.size) { Spacer(Modifier.weight(1f)) }
        }
        below()
    }
    bar(R.string.home_screen, BAR_SLOTS) {
        Row(Modifier.height(112.dp), Arrangement.spacedBy(16.dp)) {
            BAR_SLOTS.forEach { s ->
                val button = slots.getValue(s.id)
                val able = remember(button.app) { button.app?.let(context::splits) == true }
                val flag = prefs.splits.getValue(s.id)
                Column(Modifier.weight(1f).fillMaxHeight().then(if (able) Modifier.tap(24) { flag.set(!flag.on) } else Modifier), Arrangement.spacedBy(4.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                    if (able) Switch(flag.on, accent)
                    if (!button.empty) Txt(stringResource(if (able && flag.on) R.string.split_half else R.string.split_full), 26, Dim)
                }
            }
        }
    }
    bar(R.string.set_half, HALF_SLOTS)
    Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { Toggle(R.string.set_split_maps, prefs.splitMaps, accent) }
        Pill(stringResource(R.string.set_reset), onClick = act.resetSlots)
    }
}

@Composable
private fun Group(content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), Arrangement.spacedBy(16.dp), content = content)

/** One line: what it is on the left, its switch or button on the right, where the driver sits. */
@Composable
internal fun Item(label: Int, press: Modifier = Modifier, control: @Composable RowScope.() -> Unit) = Item(stringResource(label), press, control)

@Composable
internal fun Item(label: String, press: Modifier = Modifier, control: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth().height(132.dp).card(32).then(press).padding(horizontal = 36.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Txt(label, 34, modifier = Modifier.weight(1f))
        control()
    }

@Composable
private fun Toggle(label: Int, flag: Flag, accent: Accent) = Toggle(label, flag.on, accent, flag::set)

/** The whole line can be pressed, not only the switch. */
@Composable
private fun Toggle(label: Int, on: Boolean, accent: Accent, set: (Boolean) -> Unit) = Item(label, Modifier.tap(32) { set(!on) }) {
    Switch(on, accent)
}

@Composable
private fun Switch(on: Boolean, accent: Accent) =
    Box(Modifier.size(124.dp, 68.dp).background(if (on) accent.color else Color(0xFF3A3D46), CircleShape).padding(7.dp), if (on) Alignment.CenterEnd else Alignment.CenterStart) {
        Box(Modifier.size(54.dp).background(if (on) accent.on else Ink, CircleShape))
    }

@Composable
private fun Permission(label: Int, granted: Boolean, accent: Accent, allow: () -> Unit) = Item(label) {
    if (granted) Glyph(Icons.Check, stringResource(R.string.on), 56, Color(0xFF66D17A)) else Pill(stringResource(R.string.turn_on), accent.color, accent.on, onClick = allow)
}

@Composable
private fun About(title: String, text: String, control: @Composable () -> Unit = {}) = Row(Modifier.fillMaxWidth().card(32).padding(horizontal = 36.dp, vertical = 24.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
        Txt(title, 34, bold = true)
        Txt(text, 28, Dim)
    }
    control()
}

/** One button that is always the next step to a newer version. */
@Composable
private fun Update(accent: Accent) {
    val context = LocalContext.current
    when (val s = Updates.state) {
        Updates.State.Idle -> Pill(stringResource(R.string.update_check)) { Updates.check(context) }
        Updates.State.Latest -> Pill(stringResource(R.string.update_latest)) { Updates.check(context) }
        Updates.State.Failed -> Pill(stringResource(R.string.update_failed)) { Updates.check(context) }
        Updates.State.Checking -> Txt(stringResource(R.string.update_checking), 30, Dim)
        is Updates.State.Loading -> Txt("${s.percent}%", 34, bold = true)
        is Updates.State.Found -> Pill(stringResource(R.string.update_get, s.release.version), accent.color, accent.on) { Updates.get(context, s.release) }
        is Updates.State.Ready -> Pill(stringResource(R.string.update_install, s.release.version), accent.color, accent.on) { Updates.install(context) }
    }
}

@Composable
private fun Heading(title: Int, chosen: Int?) = Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
    Txt(stringResource(title), 34, bold = true)
    Txt(stringResource(chosen ?: R.string.set_custom).takeIf { title != R.string.home_screen && title != R.string.set_half }.orEmpty(), 30, Dim)
}

@Composable
private fun Choice(name: String, on: Boolean, accent: Accent, choose: () -> Unit) =
    Pill(name, if (on) accent.color else Tile, if (on) accent.on else Ink) { if (!on) choose() }

@Composable
private fun Swatches(colors: List<Color>, chosen: Color, choose: (Color) -> Unit) = Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
    colors.forEach { c ->
        Box(Modifier.size(88.dp).border(4.dp, if (c == chosen) Ink else Color.Transparent, CircleShape).clip(CircleShape).tap(44) { choose(c) }, Alignment.Center) {
            Box(Modifier.size(68.dp).background(c, CircleShape).border(2.dp, Color(0x40FFFFFF), CircleShape))
        }
    }
}

private fun hsv(c: Color) = FloatArray(3).also { android.graphics.Color.colorToHSV(c.toArgb(), it) }
private const val FULL = .82f // the strongest colour offered; more looks like a toy
private fun isGrey(h: FloatArray) = h[1] < .2f

@Composable
private fun HueBar(color: Color, choose: (Color) -> Unit) {
    val h = hsv(color)
    SlideBar(Brush.horizontalGradient((0..12).map { Color.hsv(it * 30f % 360f, FULL, 1f) }), if (isGrey(h)) null else h[0] / 359f) { at -> choose(Color.hsv(at * 359f, FULL, if (isGrey(h)) .85f else h[2].coerceAtLeast(.35f))) }
}

/** From black over the colour to white. */
@Composable
private fun ShadeBar(color: Color, choose: (Color) -> Unit) {
    val h = hsv(color)
    val grey = isGrey(h)
    fun shade(at: Float) = if (grey) Color.hsv(h[0], h[1], at) else if (at < .6f) Color.hsv(h[0], FULL, (at / .6f).coerceAtLeast(.08f)) /* black would forget its colour */ else Color.hsv(h[0], FULL * (1 - (at - .6f) / .4f * .8f), 1f)
    SlideBar(Brush.horizontalGradient((0..10).map { shade(it / 10f) }), if (grey) h[2] else if (h[2] < .995f) h[2] * .6f else .6f + (1 - h[1] / FULL) / .8f * .4f) { choose(shade(it)) }
}

/** A bar to press or drag along; [at] is where its knob is, from 0 to 1. */
@Composable
private fun SlideBar(fill: Brush, at: Float?, set: (Float) -> Unit) {
    val now by rememberUpdatedState(set)
    fun Modifier.follow() = pointerInput(Unit) { detectTapGestures { now((it.x / size.width).coerceIn(0f, 1f)) } }
        .pointerInput(Unit) { detectHorizontalDragGestures { c, _ -> now((c.position.x / size.width).coerceIn(0f, 1f)) } }
    Canvas(Modifier.fillMaxWidth().height(72.dp).follow()) {
        val r = size.height / 2
        drawRoundRect(fill, cornerRadius = androidx.compose.ui.geometry.CornerRadius(r))
        if (at != null) {
            val knob = Offset(r + at.coerceIn(0f, 1f) * (size.width - 2 * r), r)
            drawCircle(Color(0x66000000), r * .84f, knob, style = Stroke(r * .3f))
            drawCircle(Color.White, r * .72f, knob, style = Stroke(r * .2f))
        }
    }
}
