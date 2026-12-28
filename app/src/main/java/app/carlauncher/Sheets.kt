package app.carlauncher

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

/** Full-screen page over Home. Opaque: at a glance, two overlapping layers are unreadable. */
@Composable
fun Sheet(title: String, onClose: () -> Unit, extra: @Composable RowScope.() -> Unit = {}, body: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxSize().background(Night).pointerInput(Unit) { detectTapGestures { } }.padding(horizontal = 64.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 28.dp, bottom = 32.dp), Arrangement.spacedBy(20.dp), Alignment.CenterVertically) {
            Txt(title, 54, bold = true, modifier = Modifier.weight(1f))
            extra()
            Box(Modifier.size(104.dp).clip(RoundedCornerShape(28.dp)).background(Tile).tap(28, onClick = onClose), Alignment.Center) {
                Glyph(Icons.Close, stringResource(R.string.close), 48)
            }
        }
        body()
    }

@Composable
fun Drawer(apps: List<AppEntry>, onOpen: (AppEntry) -> Unit, onSettings: () -> Unit, onClose: () -> Unit) =
    Sheet(stringResource(R.string.all_apps), onClose, { Pill(stringResource(R.string.settings), onClick = onSettings) }) {
        Txt(stringResource(R.string.pick_hint), 32, Dim, Modifier.padding(bottom = 24.dp))
        AppGrid(apps, onOpen)
    }

@Composable
fun Picker(slotName: String, apps: List<AppEntry>, onPick: (AppEntry?) -> Unit, onClose: () -> Unit) =
    Sheet(stringResource(R.string.pick_app, slotName), onClose, { Pill(stringResource(R.string.reset)) { onPick(null) } }) {
        AppGrid(apps, onPick)
    }

@Composable
private fun AppGrid(apps: List<AppEntry>, onClick: (AppEntry) -> Unit) =
    LazyVerticalGrid(GridCells.Adaptive(240.dp), contentPadding = PaddingValues(bottom = 48.dp), verticalArrangement = Arrangement.spacedBy(28.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(apps, key = { it.component }) { app -> AppTile(app) { onClick(app) } }
    }

class SettingsActions(
    val setAccent: (Accent) -> Unit,
    val setLanguage: (String) -> Unit,
    val setHideBar: (Boolean) -> Unit,
    val setKeepRoute: (Boolean) -> Unit,
    val allowLocation: () -> Unit,
    val allowMusic: () -> Unit,
    val setHome: (Boolean) -> Unit,
    val openItself: () -> Unit,
    val unitSettings: () -> Unit,
    val close: () -> Unit,
)

@Composable
fun SettingsSheet(accent: Accent, language: String, hideBar: Boolean, keepRoute: Boolean, location: Boolean, music: Boolean, isHome: Boolean, opensItself: Boolean, act: SettingsActions) =
    Sheet(stringResource(R.string.settings), act.close) {
        Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(20.dp)) {
            Line(R.string.accent) {
                PRESETS.forEach { (name, a) ->
                    val on = a.color == accent.color
                    Row(
                        Modifier.height(96.dp).clip(RoundedCornerShape(24.dp)).background(Tile)
                            .border(if (on) 3.dp else 0.dp, if (on) Ink else Color.Transparent, RoundedCornerShape(24.dp))
                            .tap { act.setAccent(a) }.padding(horizontal = 28.dp),
                        Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(36.dp).background(a.color, CircleShape)); Txt(name, 28)
                    }
                }
            }
            Line(R.string.custom_color) { HueBar { act.setAccent(Accent(Color.hsv(it, .82f, 1f))) } }
            Line(R.string.language) {
                listOf("th" to "ไทย", "en" to "English").forEach { (code, name) -> Choice(name, code == language, accent) { act.setLanguage(code) } }
            }
            Line(R.string.top_bar) {
                listOf(true to R.string.hide, false to R.string.show).forEach { (hide, name) -> Choice(stringResource(name), hide == hideBar, accent) { act.setHideBar(hide) } }
            }
            Line(R.string.keep_route) {
                listOf(true to R.string.keep, false to R.string.dont_keep).forEach { (keep, name) -> Choice(stringResource(name), keep == keepRoute, accent) { act.setKeepRoute(keep) } }
            }
            Line(R.string.perm_gps) { Permission(location, accent, act.allowLocation) }
            Line(R.string.perm_music) { Permission(music, accent, act.allowMusic) }
            Line(R.string.home_screen) { Pill(stringResource(if (isHome) R.string.stop_home else R.string.use_as_home)) { act.setHome(!isHome) } }
            if (isHome) Line(R.string.auto_home) { Permission(opensItself, accent, act.openItself) }
            Line(R.string.unit_settings) { Pill(stringResource(R.string.unit_settings), onClick = act.unitSettings) }
            Column(Modifier.padding(vertical = 20.dp), Arrangement.spacedBy(8.dp)) {
                Txt(stringResource(R.string.credits_car), 24, Dim)
                Txt(stringResource(R.string.credits) + " · v" + BuildConfig.VERSION_NAME, 24, Dim)
            }
        }
    }

@Composable
private fun Line(label: Int, content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth().heightIn(min = 96.dp), verticalAlignment = Alignment.CenterVertically) {
        Txt(stringResource(label), 32, Dim, Modifier.width(620.dp))
        Row(Modifier.weight(1f), Arrangement.spacedBy(16.dp), Alignment.CenterVertically, content)
    }

@Composable
private fun Choice(name: String, on: Boolean, accent: Accent, choose: () -> Unit) =
    Pill(name, if (on) accent.color else Tile, if (on) accent.on else Ink) { if (!on) choose() }

@Composable
private fun Permission(granted: Boolean, accent: Accent, allow: () -> Unit) =
    if (granted) Txt(stringResource(R.string.on), 32) else Pill(stringResource(R.string.turn_on), accent.color, accent.on, onClick = allow)

@Composable
private fun HueBar(onHue: (Float) -> Unit) = Box(
    Modifier.fillMaxWidth().height(96.dp).clip(RoundedCornerShape(24.dp))
        .background(Brush.horizontalGradient((0..12).map { Color.hsv(it * 30f % 360f, .82f, 1f) }))
        .pointerInput(Unit) { detectTapGestures { onHue((it.x / size.width * 359f).coerceIn(0f, 359f)) } }
        .pointerInput(Unit) { detectHorizontalDragGestures { c, _ -> onHue((c.position.x / size.width * 359f).coerceIn(0f, 359f)) } },
)
