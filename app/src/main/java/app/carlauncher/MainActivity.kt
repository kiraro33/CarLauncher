package app.carlauncher

import android.Manifest
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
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
    data object Settings : Page
    data object Dark : Page
    data class Pick(val slot: Slot) : Page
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
    var page by mutableStateOf<Page>(Page.Home)
    var apps by mutableStateOf<List<AppEntry>?>(null) // null until the first load is done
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

    private companion object { var latest: WeakReference<MainActivity>? = null; var half: WeakReference<MainActivity>? = null; var slotVersion by mutableIntStateOf(0) }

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
        if (this !is HalfActivity) { half?.get()?.finishAndRemoveTask(); half = null } // back home from the split screen
        drive.start()
        media.start()
        model.status.start()
        model.live.start()
    }

    override fun onResume() {
        super.onResume()
        recordTrips()
        CarStart.front(this, true)
        isHome = isOurHome()
        opensItself = Settings.canDrawOverlays(this)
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
        drive.stop()
        media.stop()
        model.status.stop()
        model.live.stop()
    }

    private fun recordTrips() {
        if (drive.hasPermission) ContextCompat.startForegroundService(this, Intent(this, TripService::class.java))
    }

    /** Pressing Home while already here closes whatever is open. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        page = Page.Home
    }

    @Composable
    private fun Root() {
        val loaded = model.apps
        val apps = loaded.orEmpty()
        var pending by remember { mutableStateOf<Slot?>(null) } // tapped before the apps were known
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(Unit) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                pending = null
                // right after boot Android can fail to hand out an icon, so look again before giving up
                for (attempt in 1..3) {
                    val fresh = loadApps(this@MainActivity, model.apps.orEmpty())
                    model.apps = fresh
                    if (fresh.all { it.icon != null }) break
                    delay(5_000)
                }
            }
        }
        LaunchedEffect(drive.location != null) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { while (true) { drive.refreshWeather(); model.air.refresh(drive.location); delay(60_000) } }
        }
        LaunchedEffect(Unit) { withContext(Dispatchers.IO) { model.trips.load() } }
        LaunchedEffect(page == Page.Dark, prefs.hideBar) { showSystem(dark = page == Page.Dark, hideBar = prefs.hideBar) }
        // measured, not assumed: a head unit may refuse to hide its bar, and then the bar keeps its space and its clock
        val barShown = WindowInsets.safeDrawing.getTop(LocalDensity.current) > 0

        val slots = remember(apps, slotVersion) {
            SLOTS.associate { it.id to resolve(it, prefs.slot(it.id), apps) }
        }
        // picking the very app the button would have found anyway does not count as a change
        val repicked = remember(slots) {
            SLOTS.filter { s -> slots[s.id].let { it != null && it.component == prefs.slot(s.id) && it != resolve(s, null, apps) } }.map { it.id }.toSet()
        }
        val openSlot = { s: Slot ->
            val app = slots[s.id]
            when {
                loaded == null -> pending = s
                app != null -> open(app)
                s.nameRes == PHONE.nameRes -> openDialer()
                else -> page = Page.Pick(s)
            }
        }
        LaunchedEffect(loaded) { if (loaded != null) pending?.let { pending = null; openSlot(it) } }
        BackHandler { if (page is Page.OneTrip) page = Page.Trips else if (page != Page.Home) page = Page.Home else if (!isHome) moveTaskToBack(true) }

        val accent = prefs.accent
        BoxWithConstraints(Modifier.fillMaxSize().background(Night)) {
            // Lay out in design pixels (2000 wide), whatever density the head unit reports.
            val scale = minOf(constraints.maxWidth / 2000f, constraints.maxHeight / 1180f)
            // beside the map there is a simpler screen of its own, 992 wide
            val half = constraints.maxWidth < constraints.maxHeight
            CompositionLocalProvider(LocalDensity provides Density(if (half) minOf(constraints.maxWidth / 992f, constraints.maxHeight / 1180f) else scale, 1f)) {
                val act = HomeActions(
                    allowLocation = ::requestLocation, allowMusic = ::requestMusic, openMaps = { openMaps() },
                    openPlayer = { openPlayer(apps) { openSlot(SPOTIFY) } },
                    openSlot = openSlot, changeSlot = { page = Page.Pick(it) },
                    screenOff = { page = Page.Dark }, allApps = { page = Page.Drawer }, settings = { page = Page.Settings },
                    trips = { page = Page.Trips }, newTrip = { model.trips.finish(); message(R.string.trip_new) },
                )
                val live = model.live
                if (half) Box(Modifier.fillMaxSize().safeDrawingPadding().studio(accent.color, middle = 496, up = 113)) {
                    HalfHome(accent, drive, media, model.trips.current, live.lamps, live.doors, live.steer, slots, repicked, act)
                } else Box(Modifier.fillMaxSize().safeDrawingPadding().studio(accent.color)) {
                    Home(accent, drive, media, model.status, model.air, model.trips.current, live.lamps, live.doors, live.steer, barShown, slots, repicked, act)
                }
            }
            CompositionLocalProvider(LocalDensity provides Density(if (half) constraints.maxWidth / 1200f else scale, 1f)) {
                if (page != Page.Home) Box(Modifier.fillMaxSize().background(Night).safeDrawingPadding()) {
                    when (val p = page) {
                        Page.Drawer -> Drawer(apps, { if (it.pkg == MAPS) openMaps() else open(it) }, { page = Page.Settings }, ::goHome)
                        is Page.Pick -> Picker(p.slot.name ?: getString(p.slot.nameRes), apps, { prefs.setSlot(p.slot.id, it?.component); slotVersion++; goHome() }, ::goHome)
                        Page.Settings -> SettingsSheet(
                            accent, prefs.language, prefs.hideBar, prefs.keepRoute, drive.ready, media.hasAccess, isHome, opensItself,
                            SettingsActions(
                                setAccent = prefs::chooseAccent, setLanguage = { prefs.language = it; recreate() }, setHideBar = prefs::chooseHideBar, setKeepRoute = prefs::chooseKeepRoute,
                                allowLocation = ::requestLocation, allowMusic = ::requestMusic, setHome = ::useAsHome,
                                openItself = { tryStart(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")), Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION), Intent(Settings.ACTION_SETTINGS)) },
                                unitSettings = { slots[UNIT_SETTINGS.id]?.let { open(it) } ?: openAndroidSettings() }, close = ::goHome,
                            ),
                        )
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
