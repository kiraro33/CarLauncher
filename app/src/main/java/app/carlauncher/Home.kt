package app.carlauncher

import android.os.SystemClock
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class HomeActions(
    val allowLocation: () -> Unit,
    val allowMusic: () -> Unit,
    val openMaps: () -> Unit,
    val openPlayer: () -> Unit,
    val openSlot: (Slot) -> Unit,
    val changeSlot: (Slot) -> Unit,
    val screenOff: () -> Unit,
    val allApps: () -> Unit,
    val settings: () -> Unit,
    val trips: () -> Unit,
    val newTrip: () -> Unit,
)

/**
 * Right-hand drive: the driver sits at the right edge of the screen, so what is read or pressed on the move is there
 * (speed, clock, 360 camera, radio, phone). The car is decoration and takes the middle.
 */
@Composable
fun Home(accent: Accent, drive: Drive, media: Media, status: Status, air: Air, trip: Trip?, lamps: Lamps?, doors: Set<Door>, steer: Float, fuel: Fuel?, volume: Volume, prefs: Prefs, barShown: Boolean, covered: Boolean, slots: Map<String, Button>, act: HomeActions) {
    val top = if (barShown) 8.dp else 44.dp // without the bar the cards need their own margin from the screen edge
    Box(Modifier.fillMaxSize()) {
        Beside(accent, { kmhNow(drive.location) }, drive.heading, drive.weather, status, air, trip, lamps, doors, steer, fuel, volume, prefs, barShown, top, act) { Speed(drive, prefs.speed.on, act.allowLocation, Modifier) }
        Column(Modifier.padding(start = 48.dp, top = top, bottom = 260.dp).width(620.dp).fillMaxHeight(), Arrangement.spacedBy(24.dp)) {
            MapPanel(drive, covered, accent, act.openMaps, Modifier.weight(1f))
            Music(media, accent, act)
        }
        Bar(slots, act, Modifier.align(Alignment.BottomCenter).padding(start = 48.dp, end = 48.dp, bottom = 44.dp))
    }
}

/** All that stands beside the map and above the buttons, which is also all that can be switched off. Without [act] there is nothing to press. */
@Composable
private fun BoxScope.Beside(
    accent: Accent, kmh: () -> Int?, heading: Float?, weather: Weather?, status: Status, air: Air, trip: Trip?, lamps: Lamps?, doors: Set<Door>, steer: Float, fuel: Fuel?,
    volume: Volume, prefs: Prefs, barShown: Boolean, top: Dp, act: HomeActions?, speed: @Composable () -> Unit,
) {
    CarScene(accent, lamps, doors, steer, { if (prefs.motion.on) kmh() else 0 }, prefs.model, prefs.paint, prefs.lines.on, prefs.asphalt.on, Modifier.align(Alignment.BottomStart).padding(start = 670.dp, bottom = 300.dp), room = 4..915) // up to a speed of three digits
    Row(Modifier.padding(start = 692.dp, top = top), Arrangement.spacedBy(16.dp)) {
        if (prefs.air.on) AirCard(air.nearest)
        if (prefs.trip.on) TripCard(trip, act)
    }
    Clock(weather, status, barShown, Modifier.align(Alignment.TopEnd).padding(top = top, end = 64.dp))
    if (prefs.compass.on && heading != null) Compass(heading, accent, Modifier.align(Alignment.TopEnd).padding(top = top + 236.dp, end = 64.dp))
    if (prefs.volumeKeys.on) VolumeKeys(volume, Modifier.align(Alignment.TopEnd).padding(top = top + 312.dp, end = 64.dp), press = act != null)
    val shown = fuel.takeIf { prefs.fuel.on }
    Column(Modifier.align(Alignment.BottomEnd).padding(end = 64.dp, bottom = if (shown == null) 292.dp else 284.dp), horizontalAlignment = Alignment.End) {
        speed()
        if (shown != null) FuelUse(shown, accent)
    }
    if (prefs.volume.on) VolumeBar(volume, accent, Modifier.align(Alignment.BottomStart).padding(start = 692.dp, bottom = 260.dp), always = act == null)
}

/** This part of the home screen, smaller, for the switches in the settings: always as on the road, so that each of them has something to show. */
@Composable
fun HomePreview(accent: Accent, sky: Sky?, drive: Drive, status: Status, air: Air, trip: Trip?, live: CarLive, volume: Volume, prefs: Prefs, barShown: Boolean) {
    BoxWithConstraints(Modifier.fillMaxSize().clip(RoundedCornerShape(40.dp)).border(2.dp, Color(0x24FFFFFF), RoundedCornerShape(40.dp))) {
        val scale = minOf(constraints.maxWidth / 1352f, constraints.maxHeight / 944f) // on a wide screen the height is what is short
        CompositionLocalProvider(LocalDensity provides Density(scale, 1f)) {
            // the map on the left, 648 wide, and the buttons at the bottom, 236 high, stay outside
            Box(Modifier.wrapContentSize(Alignment.TopEnd, unbounded = true).size((constraints.maxWidth / scale + 648).dp, (constraints.maxHeight / scale + 236).dp)) {
                Studio(accent.color, sky, glow = prefs.glow)
                Beside(accent, { 60 }, drive.heading ?: 30f, drive.weather, status, air, trip, live.lamps, live.doors, live.steer, live.fuel, volume, prefs, barShown, 44.dp, null) { SpeedText(60, prefs.speed.on) }
            }
        }
    }
}

/** The left half of the screen, beside the map: only what is needed on the way. The bar of the unit is up then, with its own clock. */
@Composable
fun HalfHome(accent: Accent, drive: Drive, media: Media, trip: Trip?, lamps: Lamps?, doors: Set<Door>, steer: Float, volume: Volume, prefs: Prefs, slots: Map<String, Button>, act: HomeActions) {
    Box(Modifier.fillMaxSize()) {
        CarScene(accent, lamps, doors, steer, { if (prefs.motion.on) kmhNow(drive.location) else 0 }, prefs.model, prefs.paint, prefs.lines.on, prefs.asphalt.on, Modifier.align(Alignment.BottomCenter).padding(bottom = 413.dp), room = -40..940)
        if (prefs.trip.on) Box(Modifier.padding(start = 48.dp, top = 8.dp)) { TripCard(trip, null) } // the history would be too small to read here
        Speed(drive, prefs.speed.on, act.allowLocation, Modifier.align(Alignment.TopEnd).padding(top = 24.dp, end = 48.dp))
        Column(Modifier.align(Alignment.BottomCenter).padding(start = 48.dp, end = 48.dp, bottom = 44.dp), Arrangement.spacedBy(24.dp)) {
            media.now?.let { MusicStrip(it, media, accent, act.openPlayer) }
            Row(Modifier.height(192.dp), Arrangement.spacedBy(16.dp)) {
                val (phone, radio, camera) = HALF_SLOTS
                SlotTile(phone, slots, CardFill, act.changeSlot, act.openSlot)
                SlotTile(radio, slots, CardFill, act.changeSlot, act.openSlot)
                SlotTile(camera, slots, Tile, act.changeSlot, act.openSlot)
            }
        }
        if (prefs.volume.on) VolumeBar(volume, accent, Modifier.align(Alignment.BottomCenter).padding(bottom = 436.dp))
    }
}

/**
 * Dark studio: coloured haze behind the car and on the floor, and a shadow under it. With a [sky] that takes the place of the haze behind.
 * [middle] and [up] say where the car stands, [glow] how strong the colour is. In a layer of its own, drawn once and not with every turn of the wheels.
 */
@Composable
fun Studio(accent: Color, sky: Sky?, middle: Int = 1120, up: Int = 0, glow: Float = .5f, path: IntRange = middle - 420..middle + 440, cloudy: Boolean = true) = Spacer(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawBehind {
    fun haze(fromBottom: Int, w: Int, h: Int, c: Color, solid: Float = 0f) {
        val center = Offset(middle.dp.toPx(), size.height - (fromBottom + up).dp.toPx())
        val r = w.dp.toPx() / 2
        withTransform({ scale(1f, h / w.toFloat(), center) }) {
            drawCircle(Brush.radialGradient(0f to c, solid to c, 1f to Color.Transparent, center = center, radius = r), r, center)
        }
    }
    if (sky != null) drawSky(sky, path, cloudy, up, glow) else haze(560, 1700, 860, accent.copy(alpha = .56f * glow))
    haze(345, 1500, 320, accent.copy(alpha = .56f * glow))
    haze(350, 960, 130, Color.Black, solid = .35f)
})

@Composable
private fun Clock(weather: Weather?, status: Status, barShown: Boolean, modifier: Modifier) {
    var minute by remember { mutableLongStateOf(System.currentTimeMillis() / 60_000) }
    LaunchedEffect(Unit) { while (true) { minute = System.currentTimeMillis() / 60_000; delay(1_000) } } // the unit may set its clock at any time
    val now = Date(minute * 60_000)
    val locale = LocalConfiguration.current.locales[0]
    Column(modifier, horizontalAlignment = Alignment.End) {
        // the bar has a clock and these icons of its own
        if (!barShown) Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
            if (status.bluetooth) Glyph(Icons.Bluetooth, stringResource(R.string.bluetooth_on), 44, Dim)
            when (status.net) {
                Net.WIFI -> Glyph(Icons.Wifi, stringResource(R.string.net_wifi), 48, Dim)
                Net.MOBILE -> Glyph(Icons.Mobile, stringResource(R.string.net_mobile), 44, Dim)
                Net.NONE -> Glyph(Icons.Offline, stringResource(R.string.net_none), 48, Dim)
            }
            Txt(SimpleDateFormat("HH:mm", locale).format(now), 88, bold = true, modifier = Modifier.padding(start = 8.dp))
        }
        Txt(SimpleDateFormat("EEE d MMM", locale).format(now), 36, Dim)
        if (weather != null) Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Glyph(weather.icon, stringResource(weather.textRes), 52)
            Txt("${weather.celsius}°", 42)
        }
    }
}

@Composable
private fun InfoCard(icon: ImageVector, title: String, footer: String?, modifier: Modifier = Modifier, value: @Composable RowScope.() -> Unit) =
    Column(Modifier.size(420.dp, 264.dp).card().then(modifier).padding(horizontal = 32.dp, vertical = 24.dp), Arrangement.SpaceBetween) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) { Glyph(icon, null, 44, Dim); Txt(title, 32, Dim) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, content = value)
        Txt(footer.orEmpty(), 30, Dim) // kept when empty, so nothing moves once the first reading arrives
    }

@Composable
private fun Big(text: String) = BasicText(text, style = TextStyle(color = Ink, fontSize = 104.sp, lineHeight = 104.sp, fontFamily = Digits))

@Composable
private fun AirCard(nearest: Pair<Station, Double>?) {
    if (nearest == null) return InfoCard(Icons.Air, stringResource(R.string.air), null) { Big("–") }
    val (station, km) = nearest
    val (level, color) = airLevel(station.pm25)
    // a far-away station says little about the air here, so then the distance is part of the reading
    val footer = if (km > 15) "${station.time} · ${km.toInt()} ${stringResource(R.string.km)}" else station.time
    InfoCard(Icons.Air, stringResource(R.string.air), footer) {
        Big("${station.pm25.roundToInt()}")
        Spacer(Modifier.weight(1f))
        Box(Modifier.size(24.dp).background(color, CircleShape))
        Txt(stringResource(level), 34, bold = true, modifier = Modifier.padding(start = 12.dp))
    }
}

/** Tap for the history, hold to start counting anew. */
@Composable
private fun TripCard(trip: Trip?, act: HomeActions?) {
    val press = if (act != null) Modifier.tap(40, stringResource(R.string.history), act.newTrip, act.trips) else Modifier
    if (trip == null) return InfoCard(Icons.Route, stringResource(R.string.trip), null, press) { Big("0.0"); Txt(stringResource(R.string.km), 34, Dim, Modifier.padding(start = 14.dp)) }
    val over = System.currentTimeMillis() - trip.end > TRIP_BREAK_MS
    val footer = "${durationText(trip.end - trip.start)} · ${stringResource(R.string.trip_average, trip.averageKmh.roundToInt())}"
    InfoCard(Icons.Route, stringResource(if (over) R.string.trip_last else R.string.trip), footer, press) { Big(kmText(trip.meters)); Txt(stringResource(R.string.km), 34, Dim, Modifier.padding(start = 14.dp)) }
}

/** Also with the number hidden it says when GPS is off, as map, weather and trips need it too. */
@Composable
private fun Speed(drive: Drive, shown: Boolean, allow: () -> Unit, modifier: Modifier) {
    val l = drive.location
    // re-check while parked in a tunnel or garage, when no new fixes arrive
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1_000); tick++ } }
    val kmh = remember(l, tick) { kmhNow(l) }
    Column(modifier, horizontalAlignment = Alignment.End) {
        // after a minute without signal nothing at all: the dashboard has a speed too
        if (!drive.ready) Pill(stringResource(R.string.gps_off), onClick = allow)
        else if (kmh != null) SpeedText(kmh, shown)
        else if (shown && remember(l, tick) { SystemClock.elapsedRealtime() - drive.speedAt < 60_000 }) Txt(stringResource(R.string.gps_wait), 32, Dim)
    }
}

@Composable
private fun SpeedText(kmh: Int, shown: Boolean) {
    if (!shown) return
    BasicText(kmh.toString(), style = TextStyle(color = Ink, fontSize = 240.sp, lineHeight = 220.sp, fontFamily = Digits))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Txt(stringResource(R.string.kmh), 40, Dim, Modifier.alignByBaseline())
        Txt("(GPS)", 26, Dim, Modifier.alignByBaseline()) // a little less than the dashboard shows
    }
}

/** The half of the horizon in front of the car, fading to both sides. It only moves when the car turns. */
@Composable
private fun Compass(heading: Float, accent: Accent, modifier: Modifier) {
    var aim by remember { mutableFloatStateOf(heading) }
    LaunchedEffect(heading) { aim = turnTo(aim, heading) }
    val at by animateFloatAsState(aim, tween(900), label = "compass")
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val letters = remember(density) { listOf("N", "E", "S", "W").map { measurer.measure(it, TextStyle(color = Ink, fontSize = 32.sp, fontWeight = FontWeight.SemiBold), density = density) } }
    Canvas(modifier.size(356.dp, 60.dp)) {
        val middle = 20.dp.toPx()
        for (step in ceil((at - 90) / 22.5f).toInt()..floor((at + 90) / 22.5f).toInt()) {
            val away = (step * 22.5f - at) / 90 // -1 to 1 across the bar
            val x = size.width / 2 * (1 + away)
            val strength = 1 - away * away
            if (step % 4 == 0) letters[(step / 4).mod(4)].let { drawText(it, topLeft = Offset(x - it.size.width / 2f, middle - it.size.height / 2f), alpha = strength) }
            else drawCircle(Dim, 2.5.dp.toPx(), Offset(x, middle), alpha = strength * .7f)
        }
        drawRoundRect(accent.color, Offset(size.width / 2 - 14.dp.toPx(), 52.dp.toPx()), Size(28.dp.toPx(), 5.dp.toPx()), CornerRadius(3.dp.toPx()))
    }
}

/** The line says how it is right now, longer is better, and the number what it was on average. */
@Composable
private fun FuelUse(fuel: Fuel, accent: Accent) {
    Spacer(Modifier.height(26.dp))
    val now by animateFloatAsState(fuel.now ?: 0f, tween(900), label = "fuel")
    Canvas(Modifier.size(300.dp, 8.dp)) {
        fun line(length: Float, color: Color) = drawRoundRect(color, size = size.copy(width = length), cornerRadius = CornerRadius(size.height / 2))
        line(size.width, Color(0xFF2C2F37)) // always there, also without a value
        if (now > 0) line((size.width * now).coerceAtLeast(size.height), accent.color)
    }
    // as on the dashboard: a full bar is 50 km/l
    Canvas(Modifier.padding(top = 8.dp).size(300.dp, 4.dp)) {
        val r = size.height / 2
        for (i in 0..4) drawCircle(Dim, r, Offset(r + (size.width - 2 * r) * i / 4, r))
    }
    Box(Modifier.width(300.dp)) {
        Txt("0", 22, Dim, Modifier.align(Alignment.CenterStart))
        Txt("25", 22, Dim, Modifier.align(Alignment.Center))
        Txt("50", 22, Dim, Modifier.align(Alignment.CenterEnd))
    }
    Spacer(Modifier.height(4.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Glyph(Icons.Fuel, stringResource(R.string.set_fuel), 38, Dim)
        Txt(fuel.average?.let { String.format(Locale.ROOT, "%.1f", it) } ?: "–", 40, bold = true)
        Txt(stringResource(R.string.km_per_litre), 32, Dim)
    }
}

@Composable
private fun MapPanel(drive: Drive, still: Boolean, accent: Accent, open: () -> Unit, modifier: Modifier) {
    Box(modifier.fillMaxWidth().card()) {
        LiveMap(drive.location, drive.heading, still, accent, Modifier.fillMaxSize())
        Row(
            Modifier.align(Alignment.BottomStart).padding(24.dp).height(104.dp).card(32, Color(0xEB0C0D10)).border(2.dp, Color(0x24FFFFFF), RoundedCornerShape(32.dp)).padding(start = 32.dp, end = 40.dp),
            Arrangement.spacedBy(20.dp), Alignment.CenterVertically,
        ) {
            Glyph(Icons.Arrow, null, 48, accent.color)
            Txt(stringResource(R.string.open_maps), 38, bold = true)
        }
        Box(Modifier.fillMaxSize().tap(40, stringResource(R.string.open_maps), onClick = open))
    }
}

@Composable
private fun Music(media: Media, accent: Accent, act: HomeActions) {
    val now = media.now
    val playing = now?.playing == true
    val title = when { !media.hasAccess -> stringResource(R.string.music_access); now == null -> stringResource(R.string.music_none); else -> now.title ?: stringResource(R.string.music_playing) }
    val sub = when { !media.hasAccess -> stringResource(R.string.music_access_sub); now == null -> stringResource(R.string.music_none_sub); else -> now.artist }
    Column(Modifier.fillMaxWidth().card().padding(32.dp), Arrangement.spacedBy(24.dp)) {
        Row(
            Modifier.fillMaxWidth().tap { if (media.hasAccess) act.openPlayer() else act.allowMusic() },
            Arrangement.spacedBy(28.dp), Alignment.CenterVertically,
        ) {
            Cover(now, accent, 132)
            Column(Modifier.weight(1f)) {
                Txt(title, 44, bold = true)
                Txt(sub, 34, Dim)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Key(Icons.Previous, R.string.previous, Tile, Ink) { media.previous() }
            Key(if (playing) Icons.Pause else Icons.Play, if (playing) R.string.pause else R.string.play, accent.color, accent.on, 1.35f) { media.toggle() }
            Key(Icons.Next, R.string.next, Tile, Ink) { media.next() }
        }
    }
}

/** One line of it, only there while something plays or is paused. */
@Composable
private fun MusicStrip(now: NowPlaying, media: Media, accent: Accent, open: () -> Unit) =
    Row(Modifier.fillMaxWidth().card().padding(20.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Row(Modifier.weight(3.4f).tap(onClick = open), Arrangement.spacedBy(24.dp), Alignment.CenterVertically) {
            Cover(now, accent, 112)
            Column(Modifier.weight(1f)) {
                Txt(now.title ?: stringResource(R.string.music_playing), 36, bold = true)
                Txt(now.artist, 28, Dim)
            }
        }
        Key(if (now.playing) Icons.Pause else Icons.Play, if (now.playing) R.string.pause else R.string.play, accent.color, accent.on) { media.toggle() }
        Key(Icons.Next, R.string.next, Tile, Ink) { media.next() }
    }

@Composable
private fun Cover(now: NowPlaying?, accent: Accent, size: Int) {
    val art = Modifier.size(size.dp).clip(RoundedCornerShape(24.dp))
    if (now?.art != null) Image(now.art, null, art, contentScale = ContentScale.Crop)
    else Box(art.background(Brush.linearGradient(listOf(accent.color, Color(0xFF24262D)))), Alignment.Center) { Glyph(Icons.Note, null, size * 5 / 11, Color.White) }
}

@Composable
private fun RowScope.Key(icon: ImageVector, label: Int, fill: Color, ink: Color, weight: Float = 1f, onClick: () -> Unit) =
    Box(Modifier.weight(weight).height(112.dp).card(30, fill).tap(30, onClick = onClick), Alignment.Center) {
        Glyph(icon, stringResource(label), 56, ink)
    }

private val SIGNS = mapOf(
    YOUTUBE.id to Icons.YouTube, SPOTIFY.id to Icons.Spotify, YT_MUSIC.id to Icons.YouTubeMusic, GOOGLE_MAPS.id to Icons.Maps, PHONE_LINK.id to Icons.PhoneLink,
    PHONE.id to Icons.Phone, RADIO.id to Icons.Radio, CAMERA_360.id to Icons.Camera360,
)

@Composable
fun RowScope.SlotTile(s: Slot, slots: Map<String, Button>, fill: Color, onLong: (Slot) -> Unit, onTap: (Slot) -> Unit) {
    val b = slots.getValue(s.id)
    val sign = if (b.empty) Icons.Add else b.job?.let { SIGNS[it.id.removePrefix("half_")] }
    val label = when { b.empty -> stringResource(R.string.add_app); b.usual && b.job != null -> b.job.name ?: stringResource(b.job.nameRes); else -> b.app?.label.orEmpty() }
    BarTile(label, sign ?: Icons.AllApps, b.app.takeIf { sign == null }, Modifier.weight(1f).fillMaxHeight(), fill, { onLong(s) }) { onTap(s) }
}

@Composable
private fun Bar(slots: Map<String, Button>, act: HomeActions, modifier: Modifier) {
    Row(modifier.fillMaxWidth().height(192.dp), Arrangement.spacedBy(16.dp)) {
        val cell = Modifier.weight(1f).fillMaxHeight()
        @Composable fun slot(s: Slot, fill: Color = CardFill) = SlotTile(s, slots, fill, act.changeSlot, act.openSlot)
        // holding it goes straight to Settings, also reachable if a system bar should cover the top of the screen
        Box(cell) {
            BarTile(stringResource(R.string.all_apps), Icons.AllApps, null, Modifier.fillMaxSize(), onLong = act.settings, onClick = act.allApps)
            if (Updates.waiting) Dot(Modifier.align(Alignment.TopEnd).padding(24.dp))
        }
        BarTile(stringResource(R.string.screen_off), Icons.ScreenOff, null, cell, onClick = act.screenOff)
        slot(YOUTUBE)
        slot(SPOTIFY)
        slot(PHONE_LINK)
        slot(PHONE)
        slot(RADIO)
        slot(CAMERA_360, Tile)
    }
}
