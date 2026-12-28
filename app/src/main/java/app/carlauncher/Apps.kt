package app.carlauncher

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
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
val UNIT_SETTINGS = Slot("unit", null, R.string.unit_settings, emptyList(), listOf("car settings", "settings", "การตั้งค่า", "ตั้งค่า"))

/** The buttons beside the map can be pointed at other apps without touching those of the home screen, and follow them until then. */
val HALF_SLOTS = listOf(PHONE, RADIO, CAMERA_360).map { it.copy(id = "half_" + it.id) }
val SLOTS = listOf(SPOTIFY, YOUTUBE, PHONE_LINK, CAMERA_360, PHONE, RADIO, UNIT_SETTINGS) + HALF_SLOTS

/** Whether [app] does the job this button was made for, so that the button can keep its sign: any "Bluetooth" is a phone, Spotify is not a radio. */
fun Slot.fits(app: AppEntry) = name == null && labels.any { app.label.lowercase().contains(it) }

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
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED),
)

fun Context.openDialer() = tryStart(Intent(Intent.ACTION_DIAL))
fun Context.openAndroidSettings() = tryStart(Intent(Settings.ACTION_SETTINGS))

internal const val MAPS = "com.google.android.apps.maps"

/** Split screen as Android had it up to 11. Asked by a class that came with 12, as head units report a newer version than they run. */
private val canSplit by lazy { runCatching { Class.forName("android.window.SplashScreen") }.isFailure }

/**
 * Google Maps in the right half with [HalfActivity] beside it, or full screen where an app cannot ask for that. An app that already
 * runs cannot be put into the first half, but once that is filled, Android moves everything else to the second.
 */
fun Context.openMaps() {
    val maps = packageManager.getLaunchIntentForPackage(MAPS)
    tryStart(maps ?: Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=")))
    if (maps == null || !canSplit) return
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
