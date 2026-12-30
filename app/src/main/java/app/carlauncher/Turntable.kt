package app.carlauncher

import android.content.res.AssetManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.IntRect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.conflate
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** The car on a turntable: rendered every 5 degrees. Side 0 is the usual view, which has pictures of its own with doors, steering and all. */
private const val SIDES = 72

/** Which of them shows the car turned by [yaw] degrees. */
internal fun sideOf(yaw: Float) = (yaw * SIDES / 360).roundToInt().mod(SIDES)

/** Where a point of the road, given as for [ground], comes to when car and road have turned by [yaw] degrees around the middle of the car. */
internal fun onTurntable(back: Float, left: Float, yaw: Float): Offset {
    val a = Math.toRadians(yaw.toDouble())
    val x = left - .76f
    val y = back - 1.3056f
    return Offset((x * sin(a) + y * cos(a)).toFloat() + 1.3056f, (x * cos(a) - y * sin(a)).toFloat() + .76f)
}

/** From the side the car is longer than there is [room] for: how much smaller it has to be, around the middle of the scene, and how far to move after that. */
internal fun fit(left: Int, right: Int, room: IntRange): Pair<Float, Float> {
    val scale = ((room.last - room.first) / (right - left).toFloat()).coerceAtMost(1f)
    val from = 490 + (left - 490) * scale
    val to = 490 + (right - 490) * scale
    return scale to if (from < room.first) room.first - from else if (to > room.last) room.last - to else 0f
}

/** One side: its number, and its pictures with their places in the scene. */
internal class Side(val number: Int, private val pictures: Map<String, Pair<IntRect, ImageBitmap>>) {
    val yaw = number * 360f / SIDES
    val body get() = pictures.getValue("body").first
    operator fun get(name: String) = pictures[name]
}

private val LAYERS = listOf("shadow", "body", "wheels", "edges", "lamps", "turn_l", "turn_r")

/** Which way the car is turned, and the pictures for it. */
internal class Turntable(private val assets: AssetManager) {
    private val angle = Animatable(0f)
    private val places by lazy { assets.places("spin") }
    private val kept = object : LinkedHashMap<Int, Side>(16, .75f, true) { override fun removeEldestEntry(eldest: Map.Entry<Int, Side>) = size > 12 }

    /** What to show: null is the usual view. It follows the finger as fast as the pictures can be read. */
    var side by mutableStateOf<Side?>(null)
        private set
    val isTurned get() = sideOf(angle.value) != 0

    suspend fun turn(degrees: Float) = angle.snapTo(angle.value + degrees)
    suspend fun rest() { if (!isTurned) angle.snapTo(0f) }

    /** Back to the usual view, the shorter way round. */
    suspend fun reset() {
        angle.snapTo(angle.value.mod(360f).let { if (it > 180) it - 360 else it })
        angle.animateTo(0f, tween(700))
    }

    suspend fun follow(paint: Color, own: OwnParts) {
        kept.clear()
        snapshotFlow { sideOf(angle.value) }.conflate().collect { n -> side = if (n == 0) null else kept[n] ?: load(n, paint, own).also { kept[n] = it } }
    }

    private fun place(name: String, own: OwnParts) = own.place(name) ?: if (own.model.whole) null else places[name]

    private suspend fun load(number: Int, paint: Color, own: OwnParts) = coroutineScope {
        val prefix = "%02d_".format(number)
        Side(number, LAYERS.mapNotNull { layer ->
            val name = prefix + layer
            val at = place(name, own) ?: return@mapNotNull null
            async(Dispatchers.IO) { layer to (at to picture(name, at, paint, own)) }
        }.awaitAll().toMap())
    }

    private fun picture(name: String, at: IntRect, paint: Color, own: OwnParts): ImageBitmap {
        fun read(name: String, at: IntRect) = own.picture(name, at) { assets.picture("spin/$name") }
        val black = place("${name}_k", own)?.takeIf { paint != WHITE_PAINT } ?: return read(name, at).painted(null, paint)
        return read(name, at).painted(read("${name}_k", black), paint, black.left - at.left, black.top - at.top)
    }
}
