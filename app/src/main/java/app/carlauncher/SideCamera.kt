package app.carlauncher

import android.content.ComponentName
import android.content.Context
import android.media.AudioManager
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.view.KeyEvent

/** Android ties "who may read media sessions" to this service, and keeps it running. It reads no notifications. */
class MediaAccess : NotificationListenerService() {
    override fun onListenerConnected() = SideCamera.listen(this)
}

private const val DARK = 700L // the dark half of a blink, and some time to ask the car

/** Did the player stop at [paused] because of a signal seen at [lit]? The camera takes the sound while the signal is on, not some time before or after. */
internal fun stoppedBySignal(paused: Long, lit: Long) = lit > 0 && lit in paused - DARK..paused + DARK

/**
 * SPD head units show the camera in the side mirror while the turn signal is on. It takes the sound, and the music stays off after it,
 * and beside our screen it gets only half the display. So the split screen makes way for it, and music and split screen come back after it.
 */
object SideCamera {
    private const val PATIENCE = 15_000L // a video app needs its time to get back on the screen
    private const val OVER = 1_500L // the signal has been off for so long: it is not just between two blinks, and the unit has closed the camera
    private val handler by lazy { Handler(HandlerThread("sidecamera").apply { start() }.looper) } // everything private here is only touched on its thread
    private val main = Handler(Looper.getMainLooper())
    private var car: CarData? = null // connected while there is something to look out for
    private var half = false // our screen is beside another app
    private var apart = false // it was, until the camera came
    private var lit = 0L // when the signal was last on
    private var stopped: MediaController? = null
    private var stoppedAt = 0L
    private var bySignal = false
    private var askedAt = 0L // when the player was last told to play
    private var playsSince = 0L
    private var players = emptyMap<MediaSession.Token, Player>()

    @Volatile private var pausedByHand = 0L

    /** The pause button on our own screen. */
    fun paused() { pausedByHand = SystemClock.elapsedRealtime() }

    fun beside(context: Context, on: Boolean) {
        val app = context.applicationContext
        handler.post { half = on; if (on) watch(app) }
    }

    fun listen(service: Context) {
        val app = service.applicationContext
        val sessions = app.getSystemService(MediaSessionManager::class.java)
        val access = ComponentName(app, MediaAccess::class.java)
        handler.post {
            runCatching { // access may be withdrawn at any time
                sessions.removeOnActiveSessionsChangedListener(onSessions)
                onSessions = MediaSessionManager.OnActiveSessionsChangedListener { follow(app, it.orEmpty()) }
                sessions.addOnActiveSessionsChangedListener(onSessions, access, handler)
                follow(app, sessions.getActiveSessions(access))
            }
        }
    }

    private var onSessions = MediaSessionManager.OnActiveSessionsChangedListener { }

    private class Player(val controller: MediaController, val onStop: (MediaController) -> Unit) : MediaController.Callback() {
        var plays = controller.plays
        override fun onPlaybackStateChanged(state: PlaybackState?) {
            val before = plays
            plays = controller.plays
            if (before && !plays) onStop(controller)
        }
    }

    private fun follow(app: Context, list: List<MediaController>) {
        val old = players
        players = list.associate { c -> c.sessionToken to (old[c.sessionToken] ?: Player(c) { onStop(app, it) }.also { c.registerCallback(it, handler) }) }
        (old - players.keys).values.forEach {
            it.controller.unregisterCallback(it)
            if (it.plays) onStop(app, it.controller) // a video app may just vanish when something covers it
        }
    }

    private fun onStop(app: Context, player: MediaController) {
        val now = SystemClock.elapsedRealtime()
        if (now - pausedByHand < 2_000 || signal(app) == null) return
        if (bySignal && stopped?.packageName == player.packageName) return // we are at it
        stopped = player
        stoppedAt = now
        bySignal = false
        playsSince = 0
        watch(app)
    }

    /** The signal that opens the camera: the left one where the driver sits on the right. Null when the unit does not open it by itself. */
    private fun signal(app: Context): Int? {
        fun on(name: String) = Settings.System.getInt(app.contentResolver, name, 0) == 1
        return if (!on("SETTING_RIGHT_VIEW")) null else if (on("SETTING_RIGHT_DRIVE")) TURN_LEFT else TURN_RIGHT
    }

    private fun watch(app: Context) {
        if (car != null) return
        val car = CarData(app).apply { connect() }
        this.car = car
        handler.post(object : Runnable {
            override fun run() {
                look(app, car)
                if (half || apart || stopped != null) return Unit.also { handler.postDelayed(this, 200) }
                car.disconnect()
                this@SideCamera.car = null
            }
        })
    }

    private fun look(app: Context, car: CarData) {
        val now = SystemClock.elapsedRealtime()
        val signal = signal(app)
        if (signal != null && car.turn() == signal) lit = now
        if (half && !apart && lit == now) {
            apart = true
            main.post { MainActivity.makeRoom() }
        }
        if (now - lit > OVER) {
            if (apart) main.post { MainActivity.splitAgain(app) }
            apart = false
        }
        val player = stopped ?: return
        bySignal = bySignal || stoppedBySignal(stoppedAt, lit)
        if (!bySignal) {
            if (now - stoppedAt > DARK) stopped = null // somebody just paused it
        } else if (now - lit > OVER && playsAgain(app, player, now)) {
            stopped = null
            bySignal = false
        }
    }

    /**
     * Tells [player] to play until it does. Once is not enough for a video: its app plays only on the screen, and it may stop again
     * while the screen is being split. True when there is nothing left to do.
     */
    private fun playsAgain(app: Context, player: MediaController, now: Long): Boolean {
        val audio = app.getSystemService(AudioManager::class.java)
        val active = players.values.firstOrNull { it.controller.packageName == player.packageName }?.controller // it may have a new session by now
        val waited = now - lit - OVER
        // not into a phone call, not over what somebody started or stopped in the meantime
        if (waited > PATIENCE || pausedByHand > stoppedAt || audio.mode != AudioManager.MODE_NORMAL || players.values.any { it.plays && it.controller.packageName != player.packageName }) return true
        if ((active ?: player).plays) {
            if (playsSince == 0L) playsSince = now
            return now - playsSince > 3_000
        }
        playsSince = 0
        if (now - askedAt < 1_000) return false
        askedAt = now
        if (active == null && waited > 5_000) { // no session to talk to: the play key goes to whoever made sound last
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY))
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY))
        } else (active ?: player).transportControls.play()
        return false
    }

    private val MediaController.plays get() = playbackState?.state.let { it == PlaybackState.STATE_PLAYING || it == PlaybackState.STATE_BUFFERING }
}
