package app.carlauncher

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.HandlerThread
import android.os.IBinder

/** Keeps recording while Maps or YouTube is on screen; Android requires the notification for that. */
class TripService : Service() {
    private val thread = HandlerThread("trips")
    private val manager by lazy { getSystemService(LocationManager::class.java) }
    private val listener = object : LocationListener {
        override fun onLocationChanged(l: Location) {
            if (l.hasSpeed()) TripLog.get(this@TripService).add(l, Prefs(this@TripService).keepRoute.on)
        }
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
        @Suppress("OVERRIDE_DEPRECATION") // Android 9 crashes without it
        override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}
    }

    override fun attachBaseContext(base: Context) = super.attachBaseContext(base.inAppLanguage())

    @SuppressLint("MissingPermission") // a withdrawn permission ends up in the catch
    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("trip", getString(R.string.trip_recording), NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        startForeground(1, Notification.Builder(this, "trip").setSmallIcon(R.drawable.ic_fg).setContentTitle(getString(R.string.trip_recording)).setContentIntent(open).build())
        thread.start()
        try {
            manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, listener, thread.looper)
        } catch (_: SecurityException) {
            stopSelf()
        } catch (_: IllegalArgumentException) { // no GPS receiver
            stopSelf()
        }
    }

    // Not restarted by the system: a location service may only start while the launcher is on screen, and that starts it.
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_NOT_STICKY

    override fun onDestroy() {
        manager.removeUpdates(listener)
        thread.quitSafely()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
