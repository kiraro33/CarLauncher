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
import kotlinx.coroutines.delay

/** What the keys should change: the call while there is one, else the music. */
fun streamFor(mode: Int) = if (mode >= AudioManager.MODE_IN_CALL) AudioManager.STREAM_VOICE_CALL else AudioManager.STREAM_MUSIC

/** The loudness of the music or the call as Android knows it. A head unit that sets its amplifier behind Android's back does not show up here. */
class Volume(private val context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val hide = Runnable { shown = false }
    private var stream = AudioManager.STREAM_MUSIC

    var max by mutableIntStateOf(1)
        private set
    var level by mutableIntStateOf(0)
        private set
    /** For a moment after each change, and as long as a finger is on the bar. */
    var shown by mutableStateOf(false)
        private set
    private var held = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = read()
    }

    fun start() {
        read()
        shown = false // changed while we were away
        context.registerReceiver(receiver, IntentFilter("android.media.VOLUME_CHANGED_ACTION").apply { addAction("android.media.STREAM_MUTE_CHANGED_ACTION") })
    }

    fun stop() {
        context.unregisterReceiver(receiver)
        handler.removeCallbacks(hide)
        shown = false
    }

    /** Android 11 does not tell when a call begins or ends, so this looks once a second. */
    suspend fun follow() { while (true) { read(); delay(1_000) } }

    private fun read() {
        val now = streamFor(audio.mode)
        val value = audio.getStreamVolume(now)
        val changed = now == stream && value != level // from music to a call is another level, but nobody changed it
        stream = now
        max = audio.getStreamMaxVolume(now).coerceAtLeast(1)
        level = value
        if (changed) show()
    }

    private fun show() {
        shown = true
        handler.removeCallbacks(hide)
        if (!held) handler.postDelayed(hide, 2_000)
    }

    fun hold(on: Boolean) { held = on; read(); show() }

    /** Android's own step, which also takes a muted sound back to where it was. */
    fun step(up: Boolean) {
        read()
        runCatching { audio.adjustStreamVolume(stream, if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, 0) } // refused while "do not disturb" is on
        read()
        show()
    }

    fun set(value: Int) {
        if (value == level) return
        runCatching { audio.setStreamVolume(stream, value, 0) }
        read() // what the unit made of it
    }
}

/** Where a finger that moved by [moved] of the bar's length takes the level. Not to the place it touches: that could be very loud at once. */
fun dragged(from: Float, moved: Float, max: Int) = (from + moved * max).coerceIn(0f, max.toFloat())

/** Over the foot of the car, which is only decoration. [always]: as a sample, without a finger. */
@Composable
fun VolumeBar(volume: Volume, accent: Accent, modifier: Modifier, always: Boolean = false) {
    LaunchedEffect(volume) { volume.follow() }
    AnimatedVisibility(always || volume.shown, modifier, fadeIn(), fadeOut()) {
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
            Line({ part }, accent, Modifier.size(LENGTH, 16.dp))
            BasicText("${volume.level}", Modifier.width(96.dp), TextStyle(color = Ink, fontSize = 56.sp, lineHeight = 60.sp, fontFamily = Digits, textAlign = TextAlign.End), softWrap = false)
        }
    }
}

private val LENGTH = 576.dp

/** Two keys with the level between them, under the compass where the driver reaches them. Without [press] they are only a picture. */
@Composable
fun VolumeKeys(volume: Volume, modifier: Modifier, press: Boolean) = Row(modifier.size(356.dp, 104.dp).card(36), verticalAlignment = Alignment.CenterVertically) {
    LaunchedEffect(volume) { volume.follow() }
    StepKey(Icons.Minus, R.string.volume_down, press) { volume.step(up = false) }
    Row(Modifier.weight(1f), Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        Glyph(if (volume.level == 0) Icons.Mute else Icons.Volume, null, 40, Dim)
        BasicText("${volume.level}", style = TextStyle(color = Ink, fontSize = 52.sp, lineHeight = 56.sp, fontFamily = Digits), softWrap = false)
    }
    StepKey(Icons.Add, R.string.volume_up, press) { volume.step(up = true) }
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
    Box(Modifier.width(108.dp).fillMaxHeight().background(if (down) Color(0x24FFFFFF) else Color.Transparent).then(touch), Alignment.Center) { Glyph(icon, stringResource(label), 48) }
}
