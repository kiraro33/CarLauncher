package app.carlauncher

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.edit
import androidx.core.graphics.scale
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.roundToInt

internal val MediaController.isPlaying
    get() = playbackState?.state.let { it == PlaybackState.STATE_PLAYING || it == PlaybackState.STATE_BUFFERING }

/** As a hardware button would: it goes to whoever made sound last, and works without media access. */
internal fun Context.pressMediaKey(code: Int) {
    val audio = getSystemService(AudioManager::class.java)
    audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
    audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
}

/** Width and height to keep a cover in: small, and in its own shape, as that of a video is wide. */
internal fun coverSize(width: Int, height: Int): Pair<Int, Int> {
    val k = (300f / maxOf(width, height)).coerceAtMost(1f)
    return (width * k).roundToInt().coerceAtLeast(1) to (height * k).roundToInt().coerceAtLeast(1)
}

/** [title] is null when a player is running but names neither the song nor itself. */
data class NowPlaying(val title: String?, val artist: String, val art: ImageBitmap?, val playing: Boolean)

/** Players send blank titles too, for example after a restart. */
fun firstTitle(vararg titles: String?): String? = titles.firstOrNull { !it.isNullOrBlank() }

/**
 * Index of the player to show, or -1. Each entry is (is playing, song title).
 * Whatever is making sound comes first even without a title, or the pause button could not stop it.
 * Then [current], the one shown before, so that play resumes what pause just stopped.
 */
fun choosePlayer(players: List<Pair<Boolean, String?>>, current: Int = -1): Int {
    val playing = players.indexOfFirst { it.first }
    return if (playing >= 0) playing else if (current in players.indices) current else players.indexOfFirst { it.second != null }
}

/** The last song and its player, kept over the car being switched off: players are gone then, and so is what they told. */
private class LastSong(context: Context) {
    private val store = context.getSharedPreferences("music", Context.MODE_PRIVATE)
    private val cover = File(context.filesDir, "cover.png")
    private val writer = Executors.newSingleThreadExecutor()
    var pkg = store.getString("pkg", null)
        private set
    var song = pkg?.let { NowPlaying(store.getString("title", null), store.getString("artist", null).orEmpty(), BitmapFactory.decodeFile(cover.path)?.asImageBitmap(), false) }
        private set

    fun keep(from: String, now: NowPlaying, art: Bitmap?) {
        val same = from == pkg && now.title == song?.title && now.artist == song?.artist
        if (same && (art == null || song?.art != null)) return // called at every change of the player, and the cover may come later than the title
        pkg = from
        song = now.copy(playing = false)
        store.edit { putString("pkg", from); putString("title", now.title); putString("artist", now.artist) }
        writer.execute {
            runCatching {
                if (art == null) cover.delete()
                else coverSize(art.width, art.height).let { (w, h) -> cover.outputStream().use { art.scale(w, h).compress(Bitmap.CompressFormat.PNG, 100, it) } }
            }
        }
    }
}

class Media(private val context: Context) {
    private companion object { var last: LastSong? = null }
    private val last = Companion.last ?: LastSong(context.applicationContext).also { Companion.last = it }
    private val main = Handler(Looper.getMainLooper())
    private val component = ComponentName(context, MediaAccess::class.java)
    private val sessions = context.getSystemService(MediaSessionManager::class.java)
    private var controller: MediaController? = null
    private var watched = emptyList<MediaController>()
    private var started = false

    var hasAccess by mutableStateOf(false)
        private set
    var now by mutableStateOf<NowPlaying?>(null)
        private set

    private val onSessions = MediaSessionManager.OnActiveSessionsChangedListener { watch(it.orEmpty()) }
    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = refresh()
        override fun onPlaybackStateChanged(state: PlaybackState?) = refresh()
        override fun onSessionDestroyed() = refresh()
    }

    fun start() {
        hasAccess = context.getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(component)
        if (!hasAccess) {
            stop()
            controller = null
            now = null
        }
        if (!hasAccess || started) return
        try {
            sessions.addOnActiveSessionsChangedListener(onSessions, component)
            started = true
            watch(sessions.getActiveSessions(component))
        } catch (_: SecurityException) { // access was withdrawn in between
            hasAccess = false
        }
    }

    fun stop() {
        main.removeCallbacksAndMessages(null) // see resume(): the user has gone on to something else
        if (!started) return
        sessions.removeOnActiveSessionsChangedListener(onSessions)
        watched.forEach { it.unregisterCallback(callback) }
        watched = emptyList()
        started = false
    }

    private fun watch(list: List<MediaController>) {
        watched.forEach { it.unregisterCallback(callback) }
        watched = list
        list.forEach { it.registerCallback(callback) }
        refresh()
    }

    private fun refresh() {
        val current = watched.indexOfFirst { it.sessionToken == controller?.sessionToken }
        val metadata = watched.map { it.metadata } // each read copies the cover art from the player, so read once
        val chosen = choosePlayer(watched.mapIndexed { i, p -> p.isPlaying to metadata[i]?.songTitle }, current)
        val c = watched.getOrNull(chosen)
        controller = c
        val m = metadata.getOrNull(chosen)
        val art = m?.run { getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: getBitmap(MediaMetadata.METADATA_KEY_ART) ?: getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON) }
        now = when {
            c == null -> last.song
            m?.songTitle == null && c.packageName == last.pkg -> last.song?.copy(playing = c.isPlaying) // just started, and does not say yet
            else -> NowPlaying(
                title = m?.songTitle ?: appName(c.packageName),
                artist = (m?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: m?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)).orEmpty(),
                art = art?.asImageBitmap(),
                playing = c.isPlaying,
            ).also { if (m?.songTitle != null) last.keep(c.packageName, it, art) }
        }
    }

    /** Wakes the player of the last song with the play key, as a headset would, and opens it if that does not help. */
    private fun resume() {
        val pkg = last.pkg ?: return context.pressMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY)
        val pm = context.packageManager
        val receiver = pm.queryBroadcastReceivers(Intent(Intent.ACTION_MEDIA_BUTTON).setPackage(pkg), 0).firstOrNull()?.activityInfo
        if (receiver != null) for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            val t = SystemClock.uptimeMillis()
            context.sendBroadcast(
                Intent(Intent.ACTION_MEDIA_BUTTON).setComponent(ComponentName(pkg, receiver.name)).putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(t, t, action, KeyEvent.KEYCODE_MEDIA_PLAY, 0))
                    .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES or Intent.FLAG_RECEIVER_FOREGROUND), // the unit stops all apps when the car is switched off
            )
        }
        main.postDelayed({
            val c = controller
            if (c == null) pm.getLaunchIntentForPackage(pkg)?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            else if (!c.isPlaying) c.transportControls.play()
        }, if (receiver == null) 0 else 4_000)
    }

    private val MediaMetadata.songTitle: String?
        get() = firstTitle(getString(MediaMetadata.METADATA_KEY_TITLE), getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE))

    private fun appName(pkg: String): String? =
        runCatching { context.packageManager.run { getApplicationLabel(getApplicationInfo(pkg, 0)).toString() } }.getOrNull()

    fun toggle() {
        main.removeCallbacksAndMessages(null) // see resume(): paused by hand meanwhile, it must not start again
        controller?.transportControls?.let { if (now?.playing == true) { SideCamera.paused(); it.pause() } else it.play() }
            ?: if (hasAccess) resume() else context.pressMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
    }

    fun next() = controller?.transportControls?.skipToNext() ?: context.pressMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
    fun previous() = controller?.transportControls?.skipToPrevious() ?: context.pressMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)

    val playerPackage get() = controller?.packageName ?: last.pkg

    /** Opens the screen the player itself names. False if it names none. */
    fun openPlayer(): Boolean = try {
        controller?.sessionActivity?.send() != null
    } catch (_: PendingIntent.CanceledException) {
        false
    }
}
