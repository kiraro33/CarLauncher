package app.carlauncher

import android.location.Location
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** [height] of the sun over the horizon in degrees. [along]: how much of the day has passed, 0 at sunrise and 1 at sunset, or of the night when it [isDay] not. */
data class Sun(val height: Float, val along: Float, val isDay: Boolean)

/** Worked out from place and time alone, right to about a minute: nothing to load, and it works without a connection. */
fun sunAt(time: Long, lat: Double, lon: Double): Sun {
    val d = (time - 946_728_000_000) / 86_400_000.0 // days since noon of 1 January 2000, where the almanac's formulas start
    val g = Math.toRadians(357.529 + .98560028 * d)
    val l = Math.toRadians(280.459 + .98564736 * d + 1.915 * sin(g) + .020 * sin(2 * g))
    val tilt = Math.toRadians(23.439)
    val declination = asin(sin(tilt) * sin(l))
    val hour = ((18.697374558 + 24.06570982441908 * d) * 15 + lon - Math.toDegrees(atan2(cos(tilt) * sin(l), cos(l)))).mod(360.0).let { if (it > 180) it - 360 else it } // 0 at noon
    val up = sin(Math.toRadians(lat)) * sin(declination)
    val swing = cos(Math.toRadians(lat)) * cos(declination)
    // the air lifts the sun a little, and its upper edge counts: that is the .833
    val half = Math.toDegrees(acos(((sin(Math.toRadians(-.833)) - up) / swing).coerceIn(-1.0, 1.0)))
    val isDay = hour > -half && hour < half
    val along = if (isDay) (hour + half) / (2 * half) else (hour - half).mod(360.0) / (360 - 2 * half)
    return Sun(Math.toDegrees(asin(up + swing * cos(Math.toRadians(hour)))).toFloat(), along.toFloat(), isDay)
}

/** Colours for one height of the sun: the sky above and near the ground, and the [light] that becomes the theme colour. */
private class Tone(val height: Float, val above: Color, val low: Color, val light: Color)

private val TONES = listOf(
    Tone(-14f, Color(0xFF060818), Color(0xFF10183C), Color(0xFF7C86FF)),
    Tone(-7f, Color(0xFF0B1030), Color(0xFF31245A), Color(0xFFA07BFF)),
    Tone(-2f, Color(0xFF181C46), Color(0xFF7A3358), Color(0xFFFF6F91)),
    Tone(2f, Color(0xFF1E2C54), Color(0xFF94482A), Color(0xFFFF8A3D)),
    Tone(9f, Color(0xFF1A3860), Color(0xFF7C5E3C), Color(0xFFFFB03A)),
    Tone(20f, Color(0xFF143C68), Color(0xFF2F6C96), Color(0xFF5BB8FF)),
    Tone(50f, Color(0xFF11406F), Color(0xFF327AA8), Color(0xFF3FA9FF)),
)

/** How strongly the sun is drawn, from 0 to 1 at a UV index of 11, which is called extreme. In between while it is not known. */
internal fun sunPower(uv: Float?) = if (uv == null) .5f else (uv / 11).coerceIn(0f, 1f)

/** [clouds] from 0 to 1. [minute] only makes the clouds drift. [power] is that of [sunPower]. */
class Sky(val sun: Sun, val clouds: Float, val minute: Long, val power: Float) {
    private val next = TONES.indexOfFirst { it.height >= sun.height }.let { if (it < 0) TONES.lastIndex else it.coerceAtLeast(1) }
    private val from = TONES[next - 1]
    private val to = TONES[next]
    private val part = ((sun.height - from.height) / (to.height - from.height)).coerceIn(0f, 1f)
    val above = dull(lerp(from.above, to.above, part))
    val low = dull(lerp(from.low, to.low, part))
    val accent = Accent(lerp(from.light, to.light, part))

    private fun dull(c: Color) = lerp(c, Color(0xFF2A3038), (clouds - .4f).coerceAtLeast(0f) * .8f)
}

private fun clouds(weather: Weather?) = when (weather?.textRes) {
    null, R.string.wx_clear, R.string.wx_clear_night -> .25f
    R.string.wx_cloudy -> .6f
    else -> 1f
}

/** The sky over the car, looked up anew every minute. Before the first position it is that of the middle of Thailand. */
@Composable
fun rememberSky(location: Location?, weather: Weather?): Sky {
    val minute by produceState(System.currentTimeMillis() / 60_000) { while (true) { delay(1_000); value = System.currentTimeMillis() / 60_000 } }
    return remember(minute, location == null, weather) { Sky(sunAt(minute * 60_000, location?.latitude ?: 13.5, location?.longitude ?: 101.0), clouds(weather), minute, sunPower(weather?.uv)) }
}

private val STARS = Random(7).run { List(90) { Triple(nextFloat(), nextFloat(), nextFloat()) } }

/** Where the clouds are, before they drift: across, height over the car, and size. The first ones are there in fair weather too. */
private val CLOUDS = listOf(Triple(.70f, 350, 1f), Triple(.36f, 385, .7f), Triple(.88f, 425, .75f), Triple(.52f, 400, .9f), Triple(.10f, 330, 1.1f), Triple(.62f, 440, 1.2f))

/** The sun goes from one end of [path] to the other. No clouds unless [cloudy]: they need room. [up] as in [Studio], [glow] is how bright it all is. */
internal fun DrawScope.drawSky(sky: Sky, path: IntRange, cloudy: Boolean, up: Int, glow: Float) {
    val strength = .35f + .65f * glow
    val ground = size.height - (400 + up).dp.toPx()
    val end = ground + 230.dp.toPx()
    drawRect(Brush.verticalGradient(0f to sky.above, ground / end to sky.low, 1f to Color.Transparent, endY = end), size = Size(size.width, end), alpha = strength)

    // sun and moon rise on the left of the car, pass over its roof and set on the right of it
    val a = sky.sun.along
    val at = Offset((path.first + (path.last - path.first) * a).dp.toPx(), ground - (240 + 200 * sqrt(sin(a * PI.toFloat()).coerceAtLeast(0f))).dp.toPx())
    val dim = 1 - sky.clouds * .45f
    val cover = 150.dp.toPx()
    val clouds = if (!cloudy) emptyList() else CLOUDS.take((CLOUDS.size * sky.clouds).toInt().coerceAtLeast(2)).map { (x, y, big) ->
        cloud(Offset((x * size.width + sky.minute % 1440 * 2.dp.toPx()).mod(size.width + 2 * cover) - cover, ground - y.dp.toPx()), big.dp.toPx())
    }
    /** What the clouds leave of a disc: their glow comes through, the disc itself does not. */
    fun disc(o: Offset, r: Float) = clouds.fold(Path().apply { addOval(Rect(o, r)) }) { left, c -> Path.combine(PathOperation.Difference, left, c) }
    if (sky.sun.isDay) {
        // too bright to have an edge, or it would pass for a full moon: white in the middle, golden light around it, and faint rays
        val gold = lerp(Color(0xFFFFC44A), Color(0xFFFF7A2E), (1 - sky.sun.height / 20).coerceIn(0f, 1f))
        fun light(r: Float, strength: Float, vararg stops: Pair<Float, Color>) = drawCircle(Brush.radialGradient(*stops, 1f to gold.copy(alpha = 0f), center = at, radius = r), r, at, alpha = dim * strength)
        val p = sky.power // the higher the UV index, the longer the rays and the wider the light
        light((200 + 280 * p).dp.toPx(), strength, 0f to gold.copy(alpha = .5f + .4f * p), .12f to gold.copy(alpha = .3f + .25f * p), .4f to gold.copy(alpha = .08f + .08f * p))
        clipPath(clouds.fold(Path()) { all, c -> Path.combine(PathOperation.Union, all, c) }, ClipOp.Difference) {
            for (i in 0 until 16) rotate(i * 22.5f + 6, at) {
                val end = at.y - (50 + (if (i % 2 == 0) 210 else 120) * p).dp.toPx()
                val half = (4 + 5 * p).dp.toPx()
                drawPath(Path().apply { moveTo(at.x - half, at.y); lineTo(at.x, end); lineTo(at.x + half, at.y); close() }, Brush.verticalGradient(listOf(gold.copy(alpha = 0f), gold.copy(alpha = .25f + .5f * p)), end, at.y), alpha = dim * strength)
            }
            light((50 + 28 * p).dp.toPx(), 1f, 0f to Color.White, .42f to Color(0xFFFFFBEA), .58f to lerp(Color(0xFFFFEBA6), gold, .3f).copy(alpha = .8f), .75f to gold.copy(alpha = .3f))
        }
    } else {
        val dark = ((-sky.sun.height - 3) / 9).coerceIn(0f, 1f) * (1 - sky.clouds * .8f)
        val r = 30.dp.toPx()
        // no star in front of a cloud, nor on the dark side of the moon
        val hidden = clouds.fold(Path().apply { addOval(Rect(at, r)) }) { all, c -> Path.combine(PathOperation.Union, all, c) }
        clipPath(hidden, ClipOp.Difference) {
            STARS.forEach { (x, y, big) -> drawCircle(Color.White, (1.2f + 2.2f * big * big).dp.toPx(), Offset(x * size.width, y * (ground - 40.dp.toPx())), alpha = dark * (.3f + .7f * big)) }
        }
        drawCircle(Brush.radialGradient(listOf(Color(0x40DDE4FF), Color.Transparent), at, 150.dp.toPx()), 150.dp.toPx(), at, alpha = dim)
        drawPath(Path.combine(PathOperation.Difference, disc(at, r), Path().apply { addOval(Rect(at + Offset(-r * .55f, -r * .3f), r)) }), Color(0xFFE9EDFF), alpha = dim)
    }

    val white = lerp(if (sky.sun.isDay) Color(0xFFDCE6F0) else Color(0xFF6B7596), sky.accent.color, if (sky.sun.height < 12) .4f else .05f)
    // bright above, fading out downwards
    clouds.forEach { val b = it.getBounds(); drawPath(it, Brush.verticalGradient(listOf(white, white.copy(alpha = .25f)), b.top, b.bottom), (if (sky.sun.isDay) .5f else .3f) * strength) }
}

/** Three round heads on a flat foot, [at] the middle of it. */
private fun cloud(at: Offset, unit: Float) = Path().apply {
    fun head(x: Int, y: Int, r: Int) = addOval(Rect(at + Offset(x * unit, y * unit), r * unit))
    head(-62, -34, 34); head(-8, -58, 48); head(54, -38, 36)
    addRoundRect(RoundRect(Rect(at + Offset(-118 * unit, -46 * unit), Size(236 * unit, 46 * unit)), CornerRadius(23 * unit)))
}
