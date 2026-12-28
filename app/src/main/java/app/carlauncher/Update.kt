package app.carlauncher

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.IntentCompat
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

private const val REPO = "kiraro33/CarLauncher"

/** The APK of a release on GitHub. [sha256] is what GitHub says about the file. */
data class Release(val version: String, val url: String, val size: Long, val sha256: String)

/** Null when the release has no APK we could trust. */
internal fun parseRelease(json: String): Release? {
    val o = JSONObject(json)
    val files = o.getJSONArray("assets")
    return (0 until files.length()).map { files.getJSONObject(it) }.firstOrNull { it.getString("name").endsWith(".apk") }?.let {
        val url = it.getString("browser_download_url")
        val sum = it.optString("digest").removePrefix("sha256:")
        Release(o.getString("tag_name").removePrefix("v"), url, it.getLong("size"), sum).takeIf { sum.length == 64 && url.startsWith("https://github.com/$REPO/releases/download/") }
    }
}

/** Compares number by number: 1.10 is newer than 1.9, and 1.0 is not newer than 1. */
internal fun isNewer(version: String, than: String): Boolean {
    val a = version.split('.').map { it.toIntOrNull() ?: return false }
    val b = than.split('.').map { it.toIntOrNull() ?: 0 }
    for (i in 0 until maxOf(a.size, b.size)) (a.getOrElse(i) { 0 } - b.getOrElse(i) { 0 }).let { if (it != 0) return it > 0 }
    return false
}

/** Looks for a newer release on GitHub. It is loaded and installed only when the user asks for it, and Android asks once more. */
object Updates {
    sealed interface State {
        data object Idle : State
        data object Checking : State
        data object Latest : State
        data object Failed : State
        data class Found(val release: Release) : State
        data class Loading(val percent: Int) : State
        data class Ready(val release: Release) : State // loaded, waiting to be installed
    }

    var state by mutableStateOf<State>(State.Idle)
        private set
    val waiting get() = state is State.Found || state is State.Ready

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var askedAt = 0L
    private var answered = false
    private var installAt = 0L

    /** Called every minute. Asks GitHub once after the car starts and then once a day; without a connection again after ten minutes. */
    fun nowAndThen(context: Context) {
        val since = SystemClock.elapsedRealtime() - askedAt
        if (askedAt == 0L || since > if (answered) 24 * 3600_000L else 10 * 60_000L) if (state == State.Idle || state == State.Latest || state == State.Failed) check(context, quiet = true)
    }

    fun check(context: Context, quiet: Boolean = false) {
        if (state == State.Checking || state is State.Loading) return
        val app = context.applicationContext
        val before = state
        askedAt = SystemClock.elapsedRealtime()
        if (!quiet) state = State.Checking
        scope.launch {
            val found = withContext(Dispatchers.IO) { runCatching { parseRelease(httpGet("https://api.github.com/repos/$REPO/releases/latest")) } }
            answered = found.isSuccess
            if (quiet && state != before) return@launch // the user was faster
            val release = found.getOrNull()
            state = when {
                found.isFailure -> if (quiet) before else State.Failed
                release != null && isNewer(release.version, BuildConfig.VERSION_NAME) -> State.Found(release)
                else -> State.Latest.also { file(app).delete() }
            }
        }
    }

    fun get(context: Context, release: Release) {
        val app = context.applicationContext
        state = State.Loading(0)
        scope.launch {
            val done = withContext(Dispatchers.IO) { runCatching { load(app, release) }.onFailure { Log.w("Update", "not loaded", it) }.isSuccess }
            state = if (done) State.Ready(release) else State.Failed
            if (done && MainActivity.inFront()) install(app) // not over a map that is in use by now
        }
    }

    private fun file(app: Context) = File(app.cacheDir, "update.apk")

    private fun load(app: Context, release: Release) {
        val sum = MessageDigest.getInstance("SHA-256")
        val c = URL(release.url).openConnection() as HttpURLConnection
        c.connectTimeout = 8_000
        c.readTimeout = 30_000
        try {
            var size = 0L
            c.inputStream.use { from ->
                file(app).outputStream().use { to ->
                    val part = ByteArray(64 * 1024)
                    while (true) {
                        val n = from.read(part)
                        if (n < 0) break
                        size += n
                        if (size > release.size) throw IOException("too long")
                        sum.update(part, 0, n)
                        to.write(part, 0, n)
                        val percent = (size * 100 / release.size).toInt()
                        if ((state as? State.Loading)?.percent != percent) scope.launch { if (state is State.Loading) state = State.Loading(percent) }
                    }
                }
            }
        } finally {
            c.disconnect()
        }
        if (sum.digest().joinToString("") { "%02x".format(it) } != release.sha256) throw IOException("not the file GitHub describes")
        val inside = app.packageManager.getPackageArchiveInfo(file(app).path, 0) ?: throw IOException("not an APK")
        val own = app.packageManager.getPackageInfo(app.packageName, 0)
        if (inside.packageName != app.packageName || PackageInfoCompat.getLongVersionCode(inside) <= PackageInfoCompat.getLongVersionCode(own)) throw IOException("not an update")
    }

    /** Android shows its own question, and takes only a file signed with the same key as this app. */
    fun install(context: Context) {
        if (installAt > 0 && SystemClock.elapsedRealtime() - installAt < 8_000) return // pressed again while Android still prepares its question
        installAt = SystemClock.elapsedRealtime()
        val app = context.applicationContext
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val installer = app.packageManager.packageInstaller
                    installer.mySessions.forEach { installer.abandonSession(it.sessionId) } // left over from a question nobody answered
                    val id = installer.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply { setAppPackageName(app.packageName) })
                    installer.openSession(id).use { session ->
                        session.openWrite("app", 0, file(app).length()).use { to -> file(app).inputStream().use { it.copyTo(to) }; session.fsync(to) }
                        // Android writes the result into it, so it must stay changeable
                        val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                        session.commit(PendingIntent.getBroadcast(app, 0, Intent(app, UpdateReceiver::class.java), flags).intentSender)
                    }
                }.onFailure { Log.w("Update", "not installed", it) }.isSuccess
            }
            if (!ok) state = State.Failed
        }
    }

    /** The user said no: the button works again at once. */
    fun refused() { installAt = 0 }

    fun failed(why: String?) { Log.w("Update", "failed: $why"); installAt = 0; state = State.Failed }
}

/** What became of the installation. When it worked, this app was replaced and nothing arrives here. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)?.let { context.tryStart(it) }
            PackageInstaller.STATUS_SUCCESS -> {}
            PackageInstaller.STATUS_FAILURE_ABORTED -> Updates.refused()
            else -> Updates.failed(intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
        }
    }
}
