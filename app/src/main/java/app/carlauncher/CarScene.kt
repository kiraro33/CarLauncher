package app.carlauncher

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.ComposeShader
import android.graphics.PorterDuff
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.sin
import kotlin.random.Random
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer

// The car is a set of pictures of one 3D model, all from the same camera, rendered by design/3d. Units below are their pixels.
private const val WIDTH = 900
private const val HEIGHT = 600

/** One picture, or several of the same place under each other, and where in the scene it goes. [black] is the same with black paint. */
internal class Art(val name: String, val id: Int, val x: Int, val y: Int, right: Int, bottom: Int, val black: Int = 0) {
    val size = IntSize(right - x, bottom - y)
}

/** The names are those of the car service. Left and right are the driver's. */
enum class Door(val key: String) { FL("frontLeft"), FR("frontRight"), RL("rearLeft"), RR("rearRight"), TRUNK("trunk"), HOOD("hood") }

/** Doors have pictures of their way, one under the other, and as many cut-outs beside them: what of the closed car has to go. Many are for a slow, electric one. */
private val Shown.millis get() = if (rows > 10) 3000 else 600

/** Wheel pictures cover the angle from one spoke to the next; after them comes the blur of a fast wheel. */
private const val WHEEL_STEPS = 12
private const val SPOKE = 72f
private const val SIGNAL_STEPS = 8

/** The front wheels have a row of pictures for every 4 degrees of steering: these on the way to the next spoke, the blur, and the cut-out. */
private const val FRONT_STEPS = 8
private const val STRAIGHT = 8

/** Which row of pictures shows wheels turned by [degrees], positive to the left. */
internal fun steerRow(degrees: Float) = (STRAIGHT + (degrees / 4).roundToInt()).coerceIn(0, 2 * STRAIGHT)

/** A point on the road: [back] metres behind the right front wheel, [left] metres to the car's left of it. From the camera of design/3d. */
internal fun ground(back: Float, left: Float): Offset {
    val d = distance(back, left)
    return Offset((435.39f - 91.768f * back + 265.406f * left) / d, (581.27f + 8.6403f * back + 5.1374f * left) / d)
}

/** 1 at the right front wheel, more further away, 0 beside the camera. */
private fun distance(back: Float, left: Float) = 1 + .11479f * back + .06825f * left

/** How fast the wheel is drawn turning, in radians a second. Its real speed would look like standing still or going backwards on a screen. */
internal fun wheelTurn(metersPerSecond: Float) = 15 * (1 - exp(-metersPerSecond / .345f / 15))

/**
 * How many LEDs of a front turn signal are lit, 0 to 8, at [phase] of a blink (0 to 1). They come on one after the other,
 * outwards from the grille, stay lit for a moment and go dark together.
 */
internal fun sweep(phase: Float) = if (phase > .66f) 0 else ceil(phase / .44f * SIGNAL_STEPS).toInt().coerceIn(1, SIGNAL_STEPS)

private val WHITE = Color(0xFFF4F8FF)

/** Marks on the road surface: how far along a 12 m stretch, and how far to the left of the right wheels. */
private val MARKS = listOf(.4f to -.5f, 1.9f to 2.0f, 2.7f to -.75f, 3.8f to .5f, 5.1f to -.35f, 6.3f to 1.9f, 7.2f to -.6f, 8.4f to 1.1f, 9.3f to -.25f, 10.6f to -.7f, 11.3f to 2.2f)

/** A piece of asphalt, one lane wide: grain, patches, and the darker tracks the wheels leave. It repeats without a seam, also where [CarScene] counts its 60 metres anew. */
private const val TILE = 512
private const val TILE_LENGTH = 60f / 17
private const val LANE = 3.55f
private const val LANE_RIGHT = -1.05f // its right edge, from the right wheels
private const val VERGE = 64 // rows of nothing on both sides: there is asphalt in the lane of the car only
private const val LANE_ROW = LANE / (TILE - 2 * VERGE) // how wide one row is
private val asphalt by lazy {
    val random = Random(3)
    val turn = 2 * Math.PI / TILE
    val pixels = IntArray(TILE * TILE) { i ->
        if (i / TILE !in VERGE until TILE - VERGE) return@IntArray 0
        val along = i % TILE * turn
        val across = i / TILE * turn
        val patches = sin(along + 2 * sin(across)) + sin(2 * across - along) * .6 + sin(3 * along + across) * .4
        val left = (i / TILE - VERGE) * LANE_ROW + LANE_RIGHT
        val track = listOf(0f, 1.52f).sumOf { exp(-((left - it) * (left - it)) / .05f).toDouble() }
        val stone = random.nextFloat().let { if (it > .985f) 46 else if (it < .03f) -26 else ((it - .5f) * 30).toInt() }
        val v = (74 + 3.5 * patches - 13 * track + stone).toInt().coerceIn(0, 255)
        android.graphics.Color.rgb(v, v + 2, v + 6)
    }
    Bitmap.createBitmap(pixels, TILE, TILE, Bitmap.Config.ARGB_8888).apply { setHasMipMap(true) }
}

private fun Resources.load(id: Int): Bitmap = BitmapFactory.decodeResource(this, id, BitmapFactory.Options().apply { inScaled = false; inMutable = true })

/** An [Art] as one model has it: its place in the scene, and [rows] pictures under each other. */
private class Shown(val at: IntRect, val picture: ImageBitmap) { val rows get() = picture.height / at.height }

private fun Resources.picture(art: Art, paint: Color, own: OwnParts): Shown? {
    val at = own.place(art) ?: return null
    return Shown(at, own.picture(art.name, at) { load(art.id) }.painted(if (art.black == 0 || paint == WHITE_PAINT) null else own.picture("${art.name}_k", at) { load(art.black) }, paint))
}

/** This picture of a white car in another colour, with the help of the same in [black], which starts at [x], [y] of this one. */
internal fun Bitmap.painted(black: Bitmap?, paint: Color, x: Int = 0, y: Int = 0): ImageBitmap {
    if (black == null) return asImageBitmap()
    val pixels = ByteArray(byteCount).also { copyPixelsToBuffer(ByteBuffer.wrap(it)) }
    mix(pixels, width, ByteArray(black.byteCount).also { black.copyPixelsToBuffer(ByteBuffer.wrap(it)) }, black.width, paint, y * width + x)
    copyPixelsFromBuffer(ByteBuffer.wrap(pixels))
    return asImageBitmap()
}

/**
 * Paints the car: what a white car shows more than a black one is light the paint itself sends back, so that share takes the colour,
 * and the reflections on top stay. [white] is RGBA with alpha multiplied in; [black] is opaque and may lack the cut-outs on the right;
 * it starts at the pixel [first] of the white one.
 */
internal fun mix(white: ByteArray, width: Int, black: ByteArray, blackWidth: Int, paint: Color, first: Int = 0) {
    val share = floatArrayOf(paint.red, paint.green, paint.blue).map { (it / .96f * 256).toInt().coerceAtMost(256) }.toIntArray()
    for (y in 0 until black.size / 4 / blackWidth) for (x in 0 until blackWidth) {
        val w = (first + y * width + x) * 4
        val a = white[w + 3].toInt() and 255
        if (a == 0) continue
        val b = (y * blackWidth + x) * 4
        for (c in 0..2) {
            val dark = (black[b + c].toInt() and 255) * a / 255
            val more = (white[w + c].toInt() and 255) - dark
            if (more > 0) white[w + c] = (dark + (more * share[c] shr 8)).toByte()
        }
    }
}

/**
 * The car, with its lamps and doors as in the real one, and wheels and road moving at the speed [kmh]. A finger turns it round,
 * and [opened] doors turn it back, as they and the steering are only drawn in the usual view. The road can go without its [lines] and its [surface]. [room] is the free space across the scene.
 */
@Composable
fun CarScene(accent: Accent, lamps: Lamps?, opened: Set<Door>, steer: Float, kmh: () -> Int?, model: CarModel, paint: Color, lines: Boolean, surface: Boolean, modifier: Modifier, room: IntRange = -60..960) {
    val res = LocalResources.current
    val table = remember { Turntable(res.assets) }
    val scope = rememberCoroutineScope()
    val own = remember(model) { OwnParts(res.assets, model) }
    val doors = remember(opened, own) { opened.filter { d -> DOOR_ART.getValue(d).any { own.place(it) != null } } } // one without pictures must not stop the finger
    LaunchedEffect(paint, own) { table.follow(paint, own) }
    LaunchedEffect(doors.isEmpty()) { if (doors.isNotEmpty()) table.reset() }
    var art by remember { mutableStateOf(emptyMap<Art, Shown>()) }
    var shown by remember { mutableStateOf<CarModel?>(null) }
    LaunchedEffect(paint, own) {
        suspend fun load(which: List<Art>) = withContext(Dispatchers.IO) { which.mapNotNull { a -> res.picture(a, paint, own)?.let { a to it } }.toMap() }
        if (shown != model) { art = load(ALWAYS); shown = model } else {
            art = art + load(listOf(BODY)) // at once, as the colour may be on its way along the bar; the many pictures of the wheels when it rests
            delay(200)
            art = art + load(ALWAYS.filter { it.black != 0 && it !== BODY })
        }
    }

    var speed by remember { mutableFloatStateOf(0f) } // metres a second, following the real speed smoothly
    var road by remember { mutableFloatStateOf(0f) } // metres driven, modulo the pattern
    var angle by remember { mutableFloatStateOf(0f) }
    var blink by remember { mutableFloatStateOf(0f) } // 0 to 1 through each blink of the turn signals

    val now by rememberUpdatedState(kmh)
    val backwards by rememberUpdatedState(lamps?.reverse == true)
    fun target() = (now() ?: 0) / 3.6f
    val blinking = lamps != null && (lamps.left || lamps.right)
    var rests by remember { mutableIntStateOf(0) } // looks again after each stop: without news, as in a tunnel, nothing else would notice that the speed was gone
    LaunchedEffect(target() > 0, blinking, rests) {
        var last = 0L
        while (target() > 0 || blinking || speed > .05f) withFrameNanos { t ->
            if (t - last < 28_000_000) return@withFrameNanos // 30 pictures a second are enough, and keep the unit cool
            val dt = if (last == 0L) 0f else ((t - last) / 1e9f).coerceAtMost(.1f)
            last = t
            speed += (target() - speed) * (dt * 2.5f).coerceAtMost(1f)
            val way = if (backwards) -1 else 1
            road = (road + way * speed * dt).mod(60f)
            angle = (angle + way * Math.toDegrees(wheelTurn(speed).toDouble()).toFloat() * dt).mod(SPOKE)
            blink = t / 1_000_000 % 720 / 720f
        }
        speed = 0f
        if (last != 0L) rests++
    }

    // the door pictures are big, so only those of open doors are in memory
    val swings = Door.entries.associateWith { door ->
        var pictures by remember { mutableStateOf<List<Shown>?>(null) }
        val moved by animateFloatAsState(if (door in doors && pictures != null && table.side == null) 1f else 0f, tween(pictures?.first()?.millis ?: 600), label = door.key)
        val needed = door in doors || moved > 0
        LaunchedEffect(needed, paint, own) { pictures = if (needed) withContext(Dispatchers.IO) { DOOR_ART.getValue(door).mapNotNull { res.picture(it, paint, own) }.ifEmpty { null } } else null }
        pictures?.let { p -> (ceil(moved * p[0].rows).toInt() to p).takeIf { it.first > 0 } }
    }

    val turned by animateFloatAsState(steer, tween(180, easing = LinearEasing), label = "steer")

    val drag = if (doors.isNotEmpty()) Modifier else Modifier.pointerInput(Unit) {
        detectHorizontalDragGestures({}, { scope.launch { table.rest() } }) { _, by -> scope.launch { table.turn(by / size.width * 300) } }
    }
    Box(modifier.size(WIDTH.dp, HEIGHT.dp)) {
        Canvas(Modifier.fillMaxSize().then(drag)) {
            withTransform({ scale(size.width / WIDTH, size.height / HEIGHT, Offset.Zero) }) {
                table.side?.let { return@withTransform drawSide(it, room, accent, lamps, speed, road, lines, surface, blink) }
                drawRoad(road, (speed / 4).coerceAtMost(1f), 0f, lines, surface)
                fun show(a: Art, step: Int = 0, column: Int = 0, alpha: Float = 1f, blend: BlendMode = BlendMode.SrcOver, tint: ColorFilter? = null) = art[a]?.run {
                    // a signal that does not run has a single picture
                    drawImage(picture, IntOffset(column * at.width, step.coerceAtMost(rows - 1) * at.height), at.size, at.topLeft, at.size, alpha, colorFilter = tint, blendMode = blend)
                }

                show(SHADOW)
                val open = swings.values.any { it != null }
                val row = steerRow(turned)
                val apart = open || row != STRAIGHT // cutting a piece out must not cut the road behind it
                if (apart) drawIntoCanvas { it.saveLayer(Rect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat()), Paint()) }
                show(BODY)
                show(EDGES, blend = BlendMode.Plus, tint = ColorFilter.tint(accent.color, BlendMode.Modulate))
                val blur = (speed / 14).coerceIn(0f, .85f)
                show(REAR_WHEEL, (angle / SPOKE * WHEEL_STEPS).toInt().coerceAtMost(WHEEL_STEPS - 1))
                if (blur > 0) show(REAR_WHEEL, WHEEL_STEPS, alpha = blur)
                fun door(door: Door, picture: Int = 0) = swings[door]?.let { (step, pictures) ->
                    val a = pictures[picture]
                    val from = IntOffset(0, (step - 1) * a.at.height)
                    drawImage(a.picture, from.copy(x = a.at.width), a.at.size, a.at.topLeft, a.at.size, blendMode = BlendMode.DstOut)
                    drawImage(a.picture, from, a.at.size, a.at.topLeft, a.at.size, blendMode = BlendMode.Plus)
                }
                door(Door.TRUNK); door(Door.RL); door(Door.FL)
                // behind a wide open front door another part of the rear one shows
                if (swings[Door.FR]?.let { (step, p) -> step == p[0].rows } == true) { door(Door.FR); door(Door.RR, 1) } else { door(Door.RR); door(Door.FR) }
                // the right front wheel stands before its open door, so it comes after it
                if (row != STRAIGHT) for ((wheel, cut) in listOf(LEFT_WHEEL to 1, FRONT_WHEEL to FRONT_STEPS + 1)) {
                    show(wheel, row, cut, blend = BlendMode.DstOut)
                    show(wheel, row, if (wheel === FRONT_WHEEL) (angle / SPOKE * FRONT_STEPS).toInt().coerceAtMost(FRONT_STEPS - 1) else 0, blend = BlendMode.Plus)
                } else show(FRONT_WHEEL, row, (angle / SPOKE * FRONT_STEPS).toInt().coerceAtMost(FRONT_STEPS - 1))
                if (blur > 0) show(FRONT_WHEEL, row, FRONT_STEPS, blur)
                door(Door.HOOD)
                if (apart) drawIntoCanvas { it.restore() }

                if (lamps == null || lamps.on) {
                    val strength = if (lamps == null) .6f else 1f // a unit that does not tell gets them dimmed, as a picture of the car would
                    fun lamp(a: Art) = show(a, alpha = strength, blend = BlendMode.Plus)
                    if (lamps?.right != true) lamp(STRIP_R) // the strip is the turn signal too, and then not white
                    if (lamps?.left != true) lamp(STRIP_L)
                    lamp(LOW)
                    if (lamps != null) floorGlow(Offset(700f, 606f), 230f, WHITE, .14f)
                }
                val shown = sweep(blink)
                if (lamps != null && shown > 0) {
                    if (lamps.right) { show(TURN_R, shown - 1, blend = BlendMode.Plus); if (swings[Door.FR] == null) show(MIRROR_R, blend = BlendMode.Plus) }
                    if (lamps.left) { show(TURN_L, shown - 1, blend = BlendMode.Plus); if (swings[Door.FL] == null) show(MIRROR_L, blend = BlendMode.Plus) }
                }
            }
        }
        if (table.isTurned) Box(Modifier.align(Alignment.BottomEnd).padding(bottom = 24.dp).size(96.dp).card(48, Color(0xD9212329)).tap(48) { scope.launch { table.reset() } }, Alignment.Center) {
            Glyph(Icons.Reset, stringResource(R.string.car_reset), 48)
        }
    }
}

/** The car from another [side], a simpler picture: doors closed, wheels straight. */
private fun DrawScope.drawSide(side: Side, room: IntRange, accent: Accent, lamps: Lamps?, speed: Float, road: Float, lines: Boolean, surface: Boolean, blink: Float) {
    val (smaller, right) = fit(side.body.left, side.body.right, room)
    withTransform({ translate(right); scale(smaller, smaller, Offset(490f, 560f)) }) {
        drawRoad(road, (speed / 4).coerceAtMost(1f), side.yaw, lines, surface)
        fun show(name: String, alpha: Float = 1f, blend: BlendMode = BlendMode.SrcOver, tint: ColorFilter? = null) =
            side[name]?.let { (at, picture) -> drawImage(picture, dstOffset = at.topLeft, dstSize = at.size, alpha = alpha, colorFilter = tint, blendMode = blend) }
        show("shadow")
        show("body")
        show("edges", blend = BlendMode.Plus, tint = ColorFilter.tint(accent.color, BlendMode.Modulate))
        if (speed > 0) show("wheels", (speed / 4).coerceAtMost(1f))
        if (lamps == null || lamps.on) show("lamps", if (lamps == null) .6f else 1f, BlendMode.Plus)
        if (sweep(blink) > 0) {
            if (lamps?.left == true) show("turn_l", blend = BlendMode.Plus)
            if (lamps?.right == true) show("turn_r", blend = BlendMode.Plus)
        }
    }
}

private val stone by lazy { BitmapShader(asphalt, Shader.TileMode.REPEAT, Shader.TileMode.CLAMP) }
private val roadPaint by lazy {
    val near = RadialGradient(0f, 0f, 1f, intArrayOf(-1, -1, 0), floatArrayOf(0f, .45f, 1f), Shader.TileMode.CLAMP) // lit around the car, lost in the dark further away
        .apply { setLocalMatrix(android.graphics.Matrix().apply { setScale(820f, 260f); postTranslate(470f, 490f) }) }
    android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG).apply { shader = ComposeShader(stone, near, PorterDuff.Mode.DST_IN); alpha = 200 }
}
private val markPaint = Brush.horizontalGradient(listOf(Color.White, Color.Transparent), 880f, 1060f) // gone before the numbers under the speed

private fun DrawScope.drawRoad(driven: Float, strength: Float, yaw: Float, lines: Boolean, surface: Boolean) {
    if (surface) {
        // the same view as [ground], as a matrix: from metres on the road to the picture
        stone.setLocalMatrix(android.graphics.Matrix().apply {
            setValues(floatArrayOf(-91.768f, 265.406f, 435.39f, 8.6403f, 5.1374f, 581.27f, .11479f, .06825f, 1f))
            preRotate(-yaw, 1.3056f, .76f)
            preTranslate(driven, LANE_RIGHT - VERGE * LANE_ROW)
            preScale(TILE_LENGTH / TILE, LANE_ROW)
        })
        drawIntoCanvas { it.nativeCanvas.drawRect(-700f, 200f, 1300f, 740f, roadPaint) } // it fades out behind the button bar
    }
    fun mark(back: Float, length: Float, left: Float, width: Float, alpha: Float) {
        val places = listOf(back to left, back + length to left, back + length to left + width, back to left + width).map { (b, l) -> onTurntable(b, l, yaw) }
        val far = places.maxOf { it.x }
        if (far > 26 || places.any { distance(it.x, it.y) < .5f }) return // out of sight, or beside the camera
        val corners = places.map { ground(it.x, it.y) }
        drawPath(Path().apply { moveTo(corners[0].x, corners[0].y); corners.drop(1).forEach { lineTo(it.x, it.y) }; close() }, markPaint, alpha * ((26 - far) / 10).coerceIn(0f, 1f))
    }
    // driving forward, the road runs towards the back of the car
    clipRect(-700f, 200f, 1300f, 664f) { // not between the buttons
        if (lines) for (i in -6..5) for (left in listOf(LANE_RIGHT, LANE_RIGHT + LANE - .13f)) mark(i * 5f + driven.mod(5f), 2.4f, left, .13f, .62f) // the same on both sides
        if (surface) for (stretch in -3..2) for ((along, left) in MARKS) mark(stretch * 12f + (along + driven).mod(12f), .9f, left, .035f, .16f * strength)
    }
}

private fun DrawScope.floorGlow(at: Offset, r: Float, color: Color, strength: Float) = withTransform({ scale(1f, .18f, at) }) {
    drawCircle(Brush.radialGradient(listOf(color.copy(alpha = strength), color.copy(alpha = strength * .35f), Color.Transparent), at, r), r, at, blendMode = BlendMode.Plus)
}
