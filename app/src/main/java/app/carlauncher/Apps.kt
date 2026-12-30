package app.carlauncher

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.util.StringBuilderPrinter
import android.widget.Toast
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.Collator

/** [source] is the APK path. It changes when the app is updated, which is when its icon may change. */
data class AppEntry(val label: String, val component: String, val icon: ImageBitmap? = null, val source: String = "") {
    val pkg get() = component.substringBefore('/')
}

/** A dock button: known package names first, then the app names a head unit is likely to use. */
data class Slot(val id: String, val name: String?, val nameRes: Int, val packages: List<String>, val labels: List<String>)

val SPOTIFY = Slot("spotify", "Spotify", 0, listOf("com.spotify.music"), listOf("spotify"))
val YOUTUBE = Slot("youtube", "YouTube", 0, listOf("com.google.android.youtube"), listOf("youtube"))
val PHONE_LINK = Slot("link", "Phone Link", 0, emptyList(), listOf("phone link", "phonelink"))
val CAMERA_360 = Slot("avm", null, R.string.avm, emptyList(), listOf("avm", "360"))
val PHONE = Slot("phone", null, R.string.phone, emptyList(), listOf("bt phone", "bluetooth phone", "bluetooth", "phone", "โทรศัพท์", "บลูทูธ"))
val RADIO = Slot("radio", null, R.string.radio, emptyList(), listOf("radio", "fm radio", "fm", "วิทยุ"))
val YT_MUSIC = Slot("ytmusic", "YT Music", 0, listOf("com.google.android.apps.youtube.music"), listOf("yt music", "youtube music")) // no button of its own, only a sign
val GOOGLE_MAPS = Slot("maps", "Google Maps", 0, listOf(MAPS), listOf("google maps", "maps")) // likewise
val UNIT_SETTINGS = Slot("unit", null, R.string.unit_settings, emptyList(), listOf("car settings", "settings", "การตั้งค่า", "ตั้งค่า"))

/** The buttons beside the map can be pointed at other apps without touching those of the home screen, and follow them until then. */
val HALF_SLOTS = listOf(PHONE, RADIO, CAMERA_360).map { it.copy(id = "half_" + it.id) }
val BAR_SLOTS = listOf(YOUTUBE, SPOTIFY, PHONE_LINK, PHONE, RADIO, CAMERA_360)

/** Stands for a component where a button was left without an app. */
const val NO_APP = "-"

private val SIGNED = listOf(YT_MUSIC, YOUTUBE, SPOTIFY, GOOGLE_MAPS, PHONE_LINK, CAMERA_360, RADIO, PHONE) // the special before the general: "Phone Link" is not the phone

/** What [app] does, going by its name, so that it has the same sign on whichever button it is. "Cam360" is a camera, "FMovies" is no radio. */
fun jobOf(app: AppEntry): Slot? {
    val label = app.label.lowercase()
    return SIGNED.firstOrNull { s -> app.pkg in s.packages || s.labels.any { w -> if (w.all { it in 'a'..'z' || it == ' ' }) Regex("(?<![a-z])$w(?![a-z])").containsMatchIn(label) else w in label } }
}

/** What a button shows. [job] gives the sign, none for an app without one. [usual]: it is the very app for that job, so the job's name says it better. */
data class Button(val app: AppEntry?, val empty: Boolean, val job: Slot?, val usual: Boolean)

/**
 * The buttons of one bar. An app is on one button only: where the user put it, not also where it would be by itself.
 * [own] is what the user chose for a button, [fallback] what it follows without a choice.
 */
fun buttons(bar: List<Slot>, apps: List<AppEntry>, own: (Slot) -> String?, fallback: (Slot) -> String? = { null }): Map<String, Button> {
    fun rank(s: Slot) = if (own(s) != null) 2 else if (fallback(s) != null) 1 else 0
    val found = bar.associateWith { resolve(it, own(it) ?: fallback(it), apps) }
    return bar.associate { s ->
        val app = found[s]
        val left = (own(s) ?: fallback(s)) == NO_APP
        val taken = app != null && bar.any { it != s && (own(it) ?: fallback(it)) != NO_APP && found[it] == app && rank(it) > rank(s) }
        val job = if (app == null || app == resolve(s, null, apps)) s else jobOf(app)
        s.id to Button(app, left || taken, job, app == null || job != null && resolve(job, null, apps) == app)
    }
}

/** The user's pick wins, then package, then an exact name. No looser guess: "Phone Link" is not the phone. */
fun resolve(slot: Slot, chosen: String?, apps: List<AppEntry>): AppEntry? {
    chosen?.let { c -> apps.firstOrNull { it.component == c }?.let { return it } }
    slot.packages.forEach { p -> apps.firstOrNull { it.pkg == p }?.let { return it } }
    fun norm(a: AppEntry) = a.label.trim().lowercase()
    slot.labels.forEach { l -> apps.firstOrNull { norm(it) == l }?.let { return it } }
    return null
}

/** Entries in [known] that have not changed are reused, so coming back to Home draws no icons again. A missing icon is retried. */
suspend fun loadApps(context: Context, known: List<AppEntry>): List<AppEntry> = withContext(Dispatchers.IO) {
    val pm = context.packageManager
    val collator = Collator.getInstance()
    val old = known.associateBy { it.component }
    pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        .filter { it.activityInfo.packageName != context.packageName }
        .map {
            val label = it.loadLabel(pm).toString()
            val component = ComponentName(it.activityInfo.packageName, it.activityInfo.name).flattenToString()
            val source = it.activityInfo.applicationInfo.sourceDir.orEmpty()
            old[component]?.takeIf { o -> o.icon != null && o.label == label && o.source == source } ?: AppEntry(
                label, component,
                // one broken icon must not empty the whole drawer
                icon = runCatching { it.loadIcon(pm).toBitmap(144, 144).asImageBitmap() }.getOrNull(),
                source = source,
            )
        }
        .distinctBy { it.component }
        .sortedWith { a, b -> collator.compare(a.label, b.label) }
}

fun Context.open(app: AppEntry) = tryStart(
    Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        .setComponent(ComponentName.unflattenFromString(app.component))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED).also { MainActivity.opened = it },
)

fun Context.openDialer() = tryStart(Intent(Intent.ACTION_DIAL))
fun Context.openAndroidSettings() = tryStart(Intent(Settings.ACTION_SETTINGS))

internal const val MAPS = "com.google.android.apps.maps"

/** Split screen as Android had it up to 11. Asked by a class that came with 12, as head units report a newer version than they run. */
private val canSplit by lazy { runCatching { Class.forName("android.window.SplashScreen") }.isFailure }

/** [app] in the right half with our screen beside it, or full screen where that cannot be: false then. The 360 camera always gets the full screen. */
fun Activity.openBeside(app: AppEntry, split: Boolean): Boolean {
    open(app)
    if (jobOf(app) == CAMERA_360) return false.also { MainActivity.leaveSplit() }
    return split && canShare(app) && takeLeftHalf()
}

/** Whether [app] can be opened beside our screen at all. */
fun Context.splits(app: AppEntry) = canSplit && jobOf(app) != CAMERA_360 && canShare(app)

/** Not every app can be half a screen wide; Android would hide one that cannot. It tells only in the text meant for developers. */
private fun Context.canShare(app: AppEntry): Boolean = runCatching {
    val told = StringBuilder()
    packageManager.getActivityInfo(ComponentName.unflattenFromString(app.component)!!, 0).dump(StringBuilderPrinter(told), "")
    "resizeMode=" in told && "UNRESIZEABLE" !in told
}.getOrDefault(false)

fun Activity.openMaps(split: Boolean) {
    val maps = packageManager.getLaunchIntentForPackage(MAPS)
    if (maps != null) MainActivity.opened = maps
    tryStart(maps ?: Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=")))
    if (maps != null && split) takeLeftHalf()
}

/**
 * An app that already runs cannot be put into the first half of the screen, but once [HalfActivity] fills that, Android moves
 * everything else to the second. When we are there already, whatever we open goes to the other half by itself.
 */
private fun Activity.takeLeftHalf(): Boolean {
    if (!canSplit || this is HalfActivity && isInMultiWindowMode) return false
    startLeftHalf()
    return true
}

internal fun Context.startLeftHalf() {
    val firstHalf = Bundle().apply { putInt("android.activity.windowingMode", 3) } // its setter is hidden from apps
    startActivity(Intent(this, HalfActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK), firstHalf)
}

fun Context.tryStart(vararg options: Intent) {
    for (intent in options) {
        try {
            startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        } catch (_: ActivityNotFoundException) {
        } catch (_: SecurityException) { // some vendor apps are not exported
        }
    }
    Toast.makeText(this, R.string.not_found, Toast.LENGTH_SHORT).show()
}
