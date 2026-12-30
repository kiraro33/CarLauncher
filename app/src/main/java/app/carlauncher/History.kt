package app.carlauncher

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import org.maplibre.geojson.Point as MapPoint

/** Speeds share one colour between the route, the chart and the big number. */
private val BANDS = listOf(60 to 0xFF5AA2FF, 90 to 0xFF66D17A, 120 to 0xFFFFB03A, Int.MAX_VALUE to 0xFFFF4D4D)
private fun speedColor(kmh: Float) = Color(BANDS.first { kmh.roundToInt() <= it.first }.second)

@Composable
fun durationText(ms: Long): String {
    val minutes = (ms / 60_000).toInt()
    return if (minutes < 60) stringResource(R.string.trip_minutes, minutes) else stringResource(R.string.trip_hours, minutes / 60, minutes % 60)
}

fun kmText(meters: Double): String = String.format(Locale.US, "%.1f", meters / 1000)

@Composable
private fun time(pattern: String, t: Long) = SimpleDateFormat(pattern, LocalConfiguration.current.locales[0]).format(Date(t))

/** Asks for a second tap instead of a dialog; forgets after a few seconds. */
@Composable
private fun DeleteButton(label: Int, onDelete: () -> Unit) {
    var sure by remember { mutableStateOf(false) }
    LaunchedEffect(sure) { if (sure) { delay(4_000); sure = false } }
    Pill(stringResource(if (sure) R.string.delete_sure else label), if (sure) Color(0xFFB3261E) else Tile) { if (sure) onDelete() else sure = true }
}

@Composable
fun TripList(log: TripLog, onOpen: (Trip) -> Unit, onClose: () -> Unit) {
    var trips by remember { mutableStateOf<List<Trip>?>(null) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    suspend fun load() { trips = withContext(Dispatchers.IO) { log.trips() }; failed = trips == null }
    LaunchedEffect(Unit) { load() }
    Sheet(stringResource(R.string.history), onClose, {
        if (!trips.isNullOrEmpty()) DeleteButton(R.string.delete_all) { scope.launch { if (withContext(Dispatchers.IO) { log.delete(null) }) load() else failed = true } }
    }) {
        if (failed) Txt(stringResource(R.string.history_failed), 36, Dim, Modifier.padding(bottom = 24.dp))
        val list = trips ?: return@Sheet
        if (list.isEmpty()) Txt(stringResource(R.string.history_empty), 36, Dim)
        LazyColumn(contentPadding = PaddingValues(bottom = 48.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            items(list, key = { it.id }) { t ->
                Row(Modifier.fillMaxWidth().height(120.dp).card(32).tap(32) { onOpen(t) }.padding(horizontal = 36.dp), verticalAlignment = Alignment.CenterVertically) {
                    Txt(time("EEE d MMM", t.start), 36, bold = true, modifier = Modifier.weight(1f))
                    Txt("${time("HH:mm", t.start)} – ${time("HH:mm", t.end)}", 34, Dim, Modifier.weight(1.2f))
                    Txt("${kmText(t.meters)} ${stringResource(R.string.km)}", 36, modifier = Modifier.weight(1f))
                    Txt(durationText(t.end - t.start), 36, modifier = Modifier.weight(1f))
                    Box(Modifier.size(18.dp).background(speedColor(t.maxKmh), CircleShape))
                    Txt("${t.maxKmh.roundToInt()} ${stringResource(R.string.kmh)}", 36, modifier = Modifier.width(260.dp).padding(start = 14.dp))
                }
            }
        }
    }
}

@Composable
private fun Fact(label: Int, value: String, modifier: Modifier = Modifier, dot: Color? = null) = Column(modifier) {
    Txt(stringResource(label), 28, Dim)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Txt(value, 38, bold = true)
        if (dot != null) Box(Modifier.size(18.dp).background(dot, CircleShape))
    }
}

/** One trip: where the car was and how fast, second by second. */
@Composable
fun TripDetail(log: TripLog, trip: Trip, onMessage: (Int, String?) -> Unit, onClose: () -> Unit) {
    var points by remember { mutableStateOf<List<Point>?>(null) }
    var selected by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        val all = withContext(Dispatchers.IO) { log.points(trip.id)?.takeWhile { it.t <= trip.end + 5_000 } } // not the parking afterwards
        if (all == null) { failed = true; return@LaunchedEffect }
        selected = all.indices.maxByOrNull { if (all[it].accuracy <= 25) all[it].kmh else 0f } ?: 0 // the moment a ticket would be about
        points = all
    }
    Sheet("${time("EEE d MMM", trip.start)}  ${time("HH:mm", trip.start)} – ${time("HH:mm", trip.end)}", onClose, {
        if (!points.isNullOrEmpty()) Pill(stringResource(R.string.export)) {
            scope.launch {
                val place = withContext(Dispatchers.IO) { runCatching { log.export(trip) }.getOrNull() }
                if (place != null) onMessage(R.string.exported, place) else onMessage(R.string.export_failed, null)
            }
        }
        DeleteButton(R.string.delete) { scope.launch { if (withContext(Dispatchers.IO) { log.delete(trip.id) }) onClose() else failed = true } }
    }) {
        if (failed) Txt(stringResource(R.string.history_failed), 36, Dim, Modifier.padding(bottom = 24.dp))
        val p = points ?: return@Sheet
        if (p.isEmpty()) {
            Txt(stringResource(R.string.no_route), 36, Dim)
            return@Sheet
        }
        Row(Modifier.weight(1f).fillMaxWidth(), Arrangement.spacedBy(24.dp)) {
            Box(Modifier.weight(1f).fillMaxHeight().card()) {
                RouteMap(p, p[selected], Modifier.fillMaxSize())
                Txt("© OpenStreetMap", 20, Dim, Modifier.align(Alignment.TopEnd).padding(14.dp))
            }
            Column(Modifier.width(560.dp).fillMaxHeight(), Arrangement.spacedBy(24.dp)) {
                Moment(p, selected, Modifier.weight(1f)) { selected = it.coerceIn(p.indices) }
                Column(Modifier.fillMaxWidth().card().padding(horizontal = 32.dp, vertical = 22.dp), Arrangement.spacedBy(12.dp)) {
                    Row { Fact(R.string.distance, "${kmText(trip.meters)} ${stringResource(R.string.km)}", Modifier.weight(1f)); Fact(R.string.duration, durationText(trip.end - trip.start), Modifier.weight(1f)) }
                    Row { Fact(R.string.average, "${trip.averageKmh.roundToInt()}", Modifier.weight(1f)); Fact(R.string.maximum, "${trip.maxKmh.roundToInt()}", Modifier.weight(1f), speedColor(trip.maxKmh)) }
                }
            }
        }
        SpeedChart(p, selected, Modifier.padding(top = 24.dp, bottom = 40.dp).fillMaxWidth().height(290.dp).card()) { selected = it }
    }
}

@Composable
private fun Moment(points: List<Point>, selected: Int, modifier: Modifier, onSelect: (Int) -> Unit) {
    val p = points[selected]
    Column(modifier.fillMaxWidth().card().padding(horizontal = 32.dp, vertical = 24.dp), Arrangement.SpaceBetween) {
        Column {
            Txt("GPS ${time("HH:mm:ss", p.t)}", 44, bold = true)
            Txt(String.format(Locale.US, "%.5f, %.5f", p.lat, p.lon), 28, Dim)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            Box(Modifier.size(28.dp).background(speedColor(p.kmh), CircleShape))
            Txt("${p.kmh.roundToInt()}", 110, bold = true)
            Column { Txt(stringResource(R.string.kmh), 32, Dim); Txt("±${p.accuracy.roundToInt()} m", 28, Dim) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Step(Icons.Previous, R.string.step_back) { onSelect(selected - 1) }
            Step(Icons.Next, R.string.step_forward) { onSelect(selected + 1) }
        }
    }
}

@Composable
private fun RowScope.Step(icon: androidx.compose.ui.graphics.vector.ImageVector, label: Int, onClick: () -> Unit) =
    Box(Modifier.weight(1f).height(92.dp).card(28, Tile).tap(28, onClick = onClick), Alignment.Center) { Glyph(icon, stringResource(label), 44) }

/** Speed over time. Tap or drag to pick a moment. */
@Composable
private fun SpeedChart(points: List<Point>, selected: Int, modifier: Modifier, onSelect: (Int) -> Unit) {
    val start = points.first().t
    val span = (points.last().t - start).coerceAtLeast(1)
    val top = maxOf(145f, points.maxOf { it.kmh } + 15) // room for the 120 label
    fun pick(x: Float, width: Int) = onSelect(indexAt(points, x / width))
    Box(modifier) {
        listOf(60, 90, 120).forEach { v ->
            BoxWithConstraints(Modifier.fillMaxSize()) { Txt("$v", 24, Dim, Modifier.padding(start = 16.dp).offset(y = maxHeight * (1 - v / top) - 34.dp)) }
        }
        Canvas(
            Modifier.fillMaxSize()
                .pointerInput(points) { detectTapGestures { pick(it.x, size.width) } }
                .pointerInput(points) { detectHorizontalDragGestures { c, _ -> pick(c.position.x, size.width) } },
        ) {
            fun at(p: Point) = Offset((p.t - start).toFloat() / span * size.width, size.height * (1 - p.kmh / top))
            for (v in listOf(60, 90, 120)) { val y = size.height * (1 - v / top); drawLine(Color(0x22FFFFFF), Offset(0f, y), Offset(size.width, y), 2f) }
            // one path per run of the same colour; a gap in the signal stays a gap in the line
            var path = Path(); var color = speedColor(points[0].kmh)
            points.forEachIndexed { i, p ->
                val o = at(p)
                if (i == 0) path.moveTo(o.x, o.y)
                else if (p.t - points[i - 1].t > 60_000) path.moveTo(o.x, o.y)
                else path.lineTo(o.x, o.y)
                val next = speedColor(p.kmh)
                if (next != color || i == points.lastIndex) {
                    drawPath(path, color, style = Stroke(5f))
                    path = Path().apply { moveTo(o.x, o.y) }; color = next
                }
            }
            val s = at(points[selected])
            drawLine(Color.White, Offset(s.x, 0f), Offset(s.x, size.height), 3f)
            drawCircle(Color.White, 12f, s); drawCircle(speedColor(points[selected].kmh), 8f, s)
        }
    }
}

@Composable
private fun RouteMap(points: List<Point>, at: Point, modifier: Modifier) {
    val context = LocalContext.current
    var style by remember { mutableStateOf<Style?>(null) }
    val view = rememberMapView(gestures = true) { map, s ->
        s.addSource(GeoJsonSource("route", FeatureCollection.fromFeatures(routeFeatures(points))))
        s.addLayer(LineLayer("route", "route").withProperties(
            PropertyFactory.lineColor(Expression.toColor(Expression.get("color"))), PropertyFactory.lineWidth(6f), PropertyFactory.lineCap("round"), PropertyFactory.lineJoin("round"),
        ))
        s.addSource(GeoJsonSource("at", MapPoint.fromLngLat(at.lon, at.lat)))
        s.addLayer(CircleLayer("at", "at").withProperties(
            PropertyFactory.circleRadius(9f), PropertyFactory.circleColor("#FFFFFF"), PropertyFactory.circleStrokeWidth(4f), PropertyFactory.circleStrokeColor("#0C0D11"),
        ))
        val box = LatLngBounds.Builder().includes(points.map { LatLng(it.lat, it.lon) } + LatLng(points[0].lat + .002, points[0].lon + .002)).build()
        map.moveCamera(CameraUpdateFactory.newLatLngBounds(box, (48 * context.resources.displayMetrics.density).toInt()))
        style = s
    }
    LaunchedEffect(style, at) { style?.getSourceAs<GeoJsonSource>("at")?.setGeoJson(MapPoint.fromLngLat(at.lon, at.lat)) }
    AndroidView({ view }, modifier)
}

/** Lines of one speed colour each, joined end to end; a lost signal leaves a hole rather than an invented road. */
private fun routeFeatures(points: List<Point>): List<Feature> {
    val out = mutableListOf<Feature>()
    var line = mutableListOf<MapPoint>()
    fun close(kmh: Float) {
        if (line.size > 1) out += Feature.fromGeometry(LineString.fromLngLats(line)).apply {
            val c = speedColor(kmh)
            addStringProperty("color", String.format(Locale.US, "#%02X%02X%02X", (c.red * 255).roundToInt(), (c.green * 255).roundToInt(), (c.blue * 255).roundToInt()))
        }
    }
    points.forEachIndexed { i, p ->
        val here = MapPoint.fromLngLat(p.lon, p.lat)
        val before = points.getOrNull(i - 1)
        if (before != null && p.t - before.t > 60_000) { close(before.kmh); line = mutableListOf() }
        line += here
        if (before != null && speedColor(p.kmh) != speedColor(before.kmh)) { close(before.kmh); line = mutableListOf(here) }
    }
    close(points.last().kmh)
    return out
}
