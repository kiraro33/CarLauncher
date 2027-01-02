package app.carlauncher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

private const val STREAM = AudioManager.STREAM_MUSIC

/** The loudness of the music as Android knows it. A head unit that sets its amplifier behind Android's back does not show up here. */
class Volume(private val context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val hide = Runnable { shown = false }

    val max = audio.getStreamMaxVolume(STREAM).coerceAtLeast(1)
    var level by mutableIntStateOf(audio.getStreamVolume(STREAM))
        private set
    /** For a moment after each change, and as long as a finger is on the bar. */
    var shown by mutableStateOf(false)
        private set
    private var held = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val now = audio.getStreamVolume(STREAM) // other streams, as the one for calls, are told here too and change nothing
            if (now != level) { level = now; show() }
        }
    }

    fun start() {
        level = audio.getStreamVolume(STREAM)
        context.registerReceiver(receiver, IntentFilter("android.media.VOLUME_CHANGED_ACTION").apply { addAction("android.media.STREAM_MUTE_CHANGED_ACTION") })
    }

    fun stop() {
        context.unregisterReceiver(receiver)
        handler.removeCallbacks(hide)
        shown = false
    }

    private fun show() {
        shown = true
        handler.removeCallbacks(hide)
        if (!held) handler.postDelayed(hide, 2_000)
    }

    fun hold(on: Boolean) { held = on; show() }

    fun step(by: Int) { set((level + by).coerceIn(0, max)); show() }

    fun set(value: Int) {
        if (value == level) return
        runCatching { audio.setStreamVolume(STREAM, value, 0) } // refused while "do not disturb" is on
        level = audio.getStreamVolume(STREAM) // what the unit made of it
    }
}

/** Where a finger that moved by [moved] of the bar's length takes the level. Not to the place it touches: that could be very loud at once. */
fun dragged(from: Float, moved: Float, max: Int) = (from + moved * max).coerceIn(0f, max.toFloat())

/** Over the foot of the car, which is only decoration. [always]: as a sample, without a finger. */
@Composable
fun VolumeBar(volume: Volume, accent: Accent, modifier: Modifier, always: Boolean = false) = AnimatedVisibility(always || volume.shown, modifier, fadeIn(), fadeOut()) {
    val drag = if (always) Modifier else Modifier.pointerInput(volume) {
        awaitEachGesture {
            val down = awaitFirstDown().also { it.consume() }
            volume.hold(true)
            try {
                var at = volume.level.toFloat()
                horizontalDrag(down.id) {
                    at = dragged(at, it.positionChange().x / LENGTH.toPx(), volume.max)
                    it.consume()
                    volume.set(at.roundToInt())
                }
            } finally { volume.hold(false) }
        }
    }
    Row(
        Modifier.size(856.dp, 112.dp).card(36).border(2.dp, Color(0x24FFFFFF), RoundedCornerShape(36.dp)).then(drag).padding(horizontal = 36.dp),
        Arrangement.SpaceBetween, Alignment.CenterVertically,
    ) {
        Glyph(if (volume.level == 0) Icons.Mute else Icons.Volume, stringResource(R.string.volume), 52)
        val part by animateFloatAsState(volume.level / volume.max.toFloat(), label = "volume")
        Canvas(Modifier.size(LENGTH, 16.dp)) {
            fun line(length: Float, color: Color) = drawRoundRect(color, size = size.copy(width = length), cornerRadius = CornerRadius(size.height / 2))
            line(size.width, Color(0xFF3A3D46))
            if (part > 0) line((size.width * part).coerceAtLeast(size.height), accent.color)
        }
        BasicText("${volume.level}", Modifier.width(72.dp), TextStyle(color = Ink, fontSize = 56.sp, lineHeight = 60.sp, fontFamily = Digits, textAlign = TextAlign.End))
    }
}

private val LENGTH = 592.dp

/** Two keys with the level between them, under the compass where the driver reaches them. Without [press] they are only a picture. */
@Composable
fun VolumeKeys(volume: Volume, modifier: Modifier, press: Boolean) = Row(modifier.size(356.dp, 104.dp).card(36), verticalAlignment = Alignment.CenterVertically) {
    StepKey(Icons.Minus, R.string.volume_down, press) { volume.step(-1) }
    Row(Modifier.weight(1f), Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        Glyph(if (volume.level == 0) Icons.Mute else Icons.Volume, null, 40, Dim)
        BasicText("${volume.level}", style = TextStyle(color = Ink, fontSize = 52.sp, lineHeight = 56.sp, fontFamily = Digits))
    }
    StepKey(Icons.Add, R.string.volume_up, press) { volume.step(1) }
}

/** One step at once, and more while it is held. */
@Composable
private fun StepKey(icon: ImageVector, label: Int, press: Boolean, step: () -> Unit) {
    var down by remember { mutableStateOf(false) }
    val touch = if (!press) Modifier else Modifier.pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown()
            down = true
            try {
                step()
                var wait = 500L
                while (withTimeoutOrNull(wait) { waitForUpOrCancellation(); true } == null) { step(); wait = 150 }
            } finally { down = false }
        }
    }
    Box(Modifier.width(116.dp).fillMaxHeight().background(if (down) Color(0x24FFFFFF) else Color.Transparent).then(touch), Alignment.Center) { Glyph(icon, stringResource(label), 48) }
}
