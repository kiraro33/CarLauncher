package app.carlauncher

import android.Manifest
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.lang.ref.WeakReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal sealed interface Page {
    data object Home : Page
    data object Drawer : Page
    data class Settings(val section: Section = Section.LOOK) : Page
    data object Dark : Page
    data class Pick(val slot: Slot, val back: Page = Home) : Page
    data object Trips : Page
    data class OneTrip(val trip: Trip) : Page
}

/** What must outlive the screen, which Android rebuilds when the language changes. */
internal class Model(app: Application) : AndroidViewModel(app) {
    val prefs = Prefs(app)
    val drive = Drive(app)
    val media = Media(app)
    val status = Status(app)
    val air = Air()
    val trips = TripLog.get(app)
    val live = CarLive(app)
    val volume = Volume(app)
    var page by mutableStateOf<Page>(Page.Home)

    companion object { // one for all screens: each split screen is a new one, and must not draw all icons again
        var apps by mutableStateOf<List<AppEntry>?>(null) // null until the first load is done
    }
}

/** The same screen beside the map. A class of its own, as the home screen itself cannot be put into a split screen. */
class HalfActivity : MainActivity()

open class MainActivity : ComponentActivity() {
    private val model by viewModels<Model>()
    private val prefs get() = model.prefs
    private val drive get() = model.drive
    private val media get() = model.media
    private var page
        get() = model.page
        set(value) { model.page = value }
    private var isHome by mutableStateOf(false)
    private var opensItself by mutableStateOf(false)
    private val homeAlias by lazy { ComponentName(this, "app.carlauncher.HomeAlias") }

    internal companion object {
        private var latest: WeakReference<MainActivity>? = null
        private var half: WeakReference<MainActivity>? = null
        private var slotVersion by mutableIntStateOf(0)

        private var wentHome = false // with the home key, since we made room
        var opened: Intent? = null // the app last opened from here

        fun inFront() = latest?.get()?.lifecycle?.currentState == Lifecycle.State.RESUMED

        /** What is in the right half gets the full screen. */
        fun leaveSplit() { half?.get()?.finishAndRemoveTask(); half = null }

        /** For a moment, see [splitAgain]. */
        fun makeRoom() { wentHome = false; leaveSplit() }

        /** Back beside the app that was there, unless the user has gone home in the meantime. Android may have hidden the app behind our home. */
        fun splitAgain(app: Context) {
            if (wentHome) return
            if (latest?.get()?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) == true) app.tryStart(opened ?: return)
            app.startLeftHalf()
        }
    }
    private var beside: Pair<AppEntry, Long>? = null // what was just opened beside us

    private val askLocation = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { drive.start(); recordTrips() }

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base.inAppLanguage())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Home and CarStart start us in tasks of a different kind; two of us would do everything twice
        // the home screen stays when we open beside the map: taking it away while Android splits the screen breaks the home key
        val same = if (this is HalfActivity) half else latest
        same?.get()?.let { if (it.taskId != taskId) it.finishAndRemoveTask() }
        if (this is HalfActivity) half = WeakReference(this) else latest = WeakReference(this)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        setContent { Root() }
        if (!prefs.askedLocation) {
            prefs.askedLocation = true
            showLocationDialog()
        }
    }

    override fun onStart() {
        super.onStart()
        if (this is HalfActivity) SideCamera.beside(this, true) else leaveSplit() // back home from the split screen
        drive.start()
        media.start()
        model.status.start()
        model.live.start()
        model.volume.start()
    }

    override fun onResume() {
        super.onResume()
        window.decorView.removeCallbacks(settle)
        window.decorView.postDelayed(settle, 500) // an app may show us for a moment while it opens
        recordTrips()
        CarStart.front(this, true)
        isHome = isOurHome()
        opensItself = Settings.canDrawOverlays(this)
    }

    /** Our home screen came to the front while the other half was still being opened, by the home key or because the app is gone: one of us is enough. */
    private val settle = Runnable {
        val home = latest?.get()
        if (home?.lifecycle?.currentState != Lifecycle.State.RESUMED) return@Runnable
        leaveSplit()
        // back at once without the home key: the app opened a screen that cannot be half as wide, and Android hid it
        home.beside?.let { (app, at) -> home.beside = null; if (SystemClock.elapsedRealtime() - at < 3_500) home.open(app) }
    }

    override fun onPause() {
        super.onPause()
        CarStart.front(this, false)
    }

    // not onUserInteraction: Android also calls that when another screen covers ours
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        CarStart.touched()
        return super.dispatchTouchEvent(event)
    }

    override fun onStop() {
        super.onStop()
        if (this is HalfActivity) SideCamera.beside(this, false)
        drive.stop()
        media.stop()
        model.status.stop()
        model.live.stop()
        model.volume.stop()
    }

    private fun recordTrips() {
        if (drive.hasPermission) ContextCompat.startForegroundService(this, Intent(this, TripService::class.java))
    }

    /** Pressing Home while already here closes whatever is open. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        beside = null
        wentHome = true
        page = Page.Home
    }

    @Composable
    private fun Root() {
        val loaded = Model.apps
        val apps = loaded.orEmpty()
        var pending by remember { mutableStateOf<Slot?>(null) } // tapped before the apps were known
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(Unit) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                pending = null
                // right after boot Android can fail to hand out an icon, so look again before giving up
                for (attempt in 1..3) {
                    val fresh = loadApps(this@MainActivity, Model.apps.orEmpty())
                    Model.apps = fresh
                    if (fresh.all { it.icon != null }) break
                    delay(5_000)
                }
            }
        }
        LaunchedEffect(drive.location != null) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { while (true) { drive.refreshWeather(); if (this@MainActivity !is HalfActivity) model.air.refresh(drive.location); Updates.nowAndThen(this@MainActivity); delay(60_000) } }
        }
        LaunchedEffect(Unit) { withContext(Dispatchers.IO) { model.trips.load() } }
        LaunchedEffect(page == Page.Dark, prefs.hideBar.on) { showSystem(dark = page == Page.Dark, hideBar = prefs.hideBar.on) }
        // measured, not assumed: a head unit may refuse to hide its bar, and then the bar keeps its space and its clock
        val barShown = WindowInsets.safeDrawing.getTop(LocalDensity.current) > 0

        val slots = remember(apps, slotVersion) {
            val own = { s: Slot -> prefs.slot(s.id) }
            buttons(BAR_SLOTS, apps, own) + buttons(HALF_SLOTS, apps, own) { prefs.slot(it.id.removePrefix("half_")) } + buttons(listOf(UNIT_SETTINGS), apps, own)
        }
        val openSlot = { s: Slot ->
            val app = slots.getValue(s.id).app
            when {
                loaded == null -> pending = s
                slots.getValue(s.id).empty -> page = Page.Pick(s)
                app != null -> if (openBeside(app, prefs.splits[s.id]?.on != false)) beside = app to SystemClock.elapsedRealtime()
                s.nameRes == PHONE.nameRes -> openDialer()
                else -> page = Page.Pick(s)
            }
        }
        LaunchedEffect(loaded) { if (loaded != null) pending?.let { pending = null; openSlot(it) } }
        BackHandler { if (page is Page.OneTrip) page = Page.Trips else if (page is Page.Pick) page = (page as Page.Pick).back else if (page != Page.Home) page = Page.Home else if (!isHome) moveTaskToBack(true) }

        val sky = if (prefs.sky.on) rememberSky(drive.location, drive.weather) else null
        val accent = sky?.accent ?: prefs.accent
        BoxWithConstraints(Modifier.fillMaxSize().background(Night)) {
            // Lay out in design pixels (2000 wide), whatever density the head unit reports.
            val scale = minOf(constraints.maxWidth / 2000f, constraints.maxHeight / 1180f)
            // beside the map there is a simpler screen of its own, 992 wide
            val half = constraints.maxWidth < constraints.maxHeight
            CompositionLocalProvider(LocalDensity provides Density(if (half) minOf(constraints.maxWidth / 992f, constraints.maxHeight / 1180f) else scale, 1f)) {
                val act = HomeActions(
                    allowLocation = ::requestLocation, allowMusic = ::requestMusic, openMaps = { openMaps(prefs.splitMaps.on) },
                    openPlayer = { openPlayer(apps) { resolve(SPOTIFY, null, apps)?.let { open(it) } ?: openSlot(SPOTIFY) } },
                    openSlot = openSlot, changeSlot = { page = Page.Pick(it) },
                    screenOff = { page = Page.Dark }, allApps = { page = Page.Drawer }, settings = { page = Page.Settings() },
                    trips = { page = Page.Trips }, newTrip = { model.trips.finish(); message(R.string.trip_new) },
                )
                val live = model.live
                val under = Modifier.fillMaxSize().drawWithContent { if (page == Page.Home) drawContent() } // Android would draw it also behind another page, and behind the black
                if (half) Box(under.safeDrawingPadding()) {
                    Studio(accent.color, sky, middle = 496, up = 113, glow = prefs.glow, path = 510..630, cloudy = false) // nothing behind the speed
                    HalfHome(accent, drive, media, model.trips.current, live.lamps, live.doors, live.steer, model.volume, prefs, slots, act)
                } else Box(under.safeDrawingPadding()) {
                    Studio(accent.color, sky, glow = prefs.glow)
                    Home(accent, drive, media, model.status, model.air, model.trips.current, live.lamps, live.doors, live.steer, live.fuel, model.volume, prefs, barShown, covered = page != Page.Home, slots, act)
                }
            }
            CompositionLocalProvider(LocalDensity provides Density(if (half) constraints.maxWidth / 1200f else scale, 1f)) {
                if (page != Page.Home) Box(Modifier.fillMaxSize().background(Night).safeDrawingPadding()) {
                    when (val p = page) {
                        Page.Drawer -> Drawer(apps, { if (it.pkg == MAPS) openMaps(prefs.splitMaps.on) else open(it) }, { page = Page.Settings() }, ::goHome)
                        is Page.Pick -> Picker(apps, { prefs.setSlot(p.slot, it?.component, if (p.slot in HALF_SLOTS) HALF_SLOTS else BAR_SLOTS); slotVersion++; page = p.back }, { page = p.back })
                        is Page.Settings -> SettingsSheet(
                            p.section, prefs, accent, sky, slots, model.live, Allowed(drive.ready, media.hasAccess, isHome, opensItself),
                            SettingsActions(
                                show = { page = Page.Settings(it) }, setLanguage = { prefs.language = it; recreate() },
                                changeSlot = { page = Page.Pick(it, p) }, resetSlots = { prefs.resetSlots(); slotVersion++ },
                                allowLocation = ::requestLocation, allowMusic = ::requestMusic, setHome = ::useAsHome,
                                openItself = { tryStart(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")), Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION), Intent(Settings.ACTION_SETTINGS)) },
                                unitSettings = { slots[UNIT_SETTINGS.id]?.app?.let { open(it) } ?: openAndroidSettings() }, message = ::message, close = ::goHome,
                            ),
                        ) { HomePreview(accent, sky, drive, model.status, model.air, model.trips.current, model.live, model.volume, prefs, barShown) }
                        Page.Trips -> TripList(model.trips, { page = Page.OneTrip(it) }, ::goHome)
                        is Page.OneTrip -> TripDetail(model.trips, p.trip, ::message) { page = Page.Trips }
                        else -> {}
                    }
                }
                if (page == Page.Dark) Box(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) { detectTapGestures { goHome() } })
            }
        }
    }

    private fun goHome() { page = Page.Home }

    private fun message(text: Int, value: String? = null) = Toast.makeText(this, getString(text, value), Toast.LENGTH_LONG).show()

    /** Dark: an app cannot switch the panel off, so black at the lowest brightness. A hidden bar comes back with a swipe from the edge. */
    private fun showSystem(dark: Boolean, hideBar: Boolean) {
        window.attributes = window.attributes.apply { screenBrightness = if (dark) 0f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        val all = WindowInsetsCompat.Type.systemBars()
        if (dark || hideBar) bars.hide(all) else bars.show(all)
    }

    /** The player's own screen, then its icon. With a player we cannot open, say so rather than open another app. */
    private fun openPlayer(apps: List<AppEntry>, nothingPlaying: () -> Unit) {
        val pkg = media.playerPackage
        if (pkg == null) nothingPlaying()
        else if (!media.openPlayer()) apps.firstOrNull { it.pkg == pkg }?.let { open(it) } ?: tryStart()
    }

    private fun requestLocation() {
        if (drive.hasPermission) return tryStart(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS), Intent(Settings.ACTION_SETTINGS))
        // After two refusals Android stops showing the dialog, so go to the app's own page instead.
        if (shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION)) showLocationDialog()
        else tryStart(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
    }

    private fun showLocationDialog() =
        askLocation.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))

    private fun requestMusic() = tryStart(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS), Intent(Settings.ACTION_SETTINGS))

    private fun useAsHome(on: Boolean) {
        val state = if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        packageManager.setComponentEnabledSetting(homeAlias, state, PackageManager.DONT_KILL_APP)
        if (!on) isHome = false // turning on is only true once the user has picked us, see onResume
        if (on) tryStart(Intent(Settings.ACTION_HOME_SETTINGS), Intent(Settings.ACTION_SETTINGS))
    }
}
