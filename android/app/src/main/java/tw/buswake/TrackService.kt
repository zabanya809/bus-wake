package tw.buswake

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager

class TrackService : Service(), LocationListener {

    companion object {
        const val ACTION_START = "tw.buswake.START"
        const val ACTION_STOP = "tw.buswake.STOP"
        const val ACTION_WAKE = "tw.buswake.WAKE"
        const val CH_TRACK = "track"
        const val CH_ALARM = "alarm"
        const val N_TRACK = 1
        const val N_ALARM = 2
        const val PI_FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

        var running = false
        var target: String? = null
        var hasFix = false
        var lat = 0.0
        var lng = 0.0
        var acc = 0f
        var speed = Float.NaN
        var dist = Double.NaN
        var ringing = false
        var error: String? = null

        val listeners = LinkedHashSet<() -> Unit>()
        fun changed() = listeners.toList().forEach { it() }

        fun ensureChannels(ctx: Context) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CH_TRACK, "追蹤中", NotificationManager.IMPORTANCE_LOW))
            val a = NotificationChannel(CH_ALARM, "到站叫醒", NotificationManager.IMPORTANCE_HIGH)
            a.setSound(null, null)
            a.enableVibration(false)
            a.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            nm.createNotificationChannel(a)
        }
    }

    private lateinit var store: Store
    private lateinit var nm: NotificationManager
    private var lm: LocationManager? = null
    private var wl: PowerManager.WakeLock? = null
    private val h = Handler(Looper.getMainLooper())
    private var snoozedUntil = 0L
    private var lastGpsAt = 0L
    private var lastNotifAt = 0L
    private val autoStop = Runnable { stopTracking() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        store = Store(this)
        nm = getSystemService(NotificationManager::class.java)
        ensureChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val d = intent.getStringExtra("dir")
                val t = intent.getStringExtra("target")
                if (d != null && t != null) beginTrip(d, t) else if (!running) stopSelf()
            }
            ACTION_WAKE -> {
                silence()
                snoozedUntil = System.currentTimeMillis() + 60_000L
                updateNotif(true)
                changed()
            }
            ACTION_STOP -> stopTracking()
            else -> {
                val a = store.active()
                if (!running && a != null) beginTrip(a.first, a.second) else if (!running) stopSelf()
            }
        }
        return START_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun beginTrip(d: String, t: String) {
        removeLocation()
        silence()
        target = t
        hasFix = false
        dist = Double.NaN
        speed = Float.NaN
        snoozedUntil = 0L
        try {
            val n = trackNotif()
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(N_TRACK, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
            } else {
                startForeground(N_TRACK, n)
            }
        } catch (e: Exception) {
            error = "沒辦法開始背景定位，請打開 App 再按一次去程或回程。"
            running = false
            store.clearActive()
            changed()
            stopSelf()
            return
        }
        store.setActive(d, t)
        running = true
        error = null
        val m = getSystemService(LocationManager::class.java)
        lm = m
        try {
            m.requestLocationUpdates(LocationManager.GPS_PROVIDER, 2000L, 0f, this, Looper.getMainLooper())
        } catch (e: Exception) {
        }
        try {
            if (m.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                m.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 5000L, 0f, this, Looper.getMainLooper())
            }
        } catch (e: Exception) {
        }
        if (wl == null) {
            wl = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "buswake:track")
        }
        wl?.let { if (!it.isHeld) it.acquire(4 * 3600_000L) }
        h.removeCallbacks(autoStop)
        h.postDelayed(autoStop, 3 * 3600_000L)
        changed()
    }

    override fun onLocationChanged(location: Location) {
        val now = System.currentTimeMillis()
        if (location.provider == LocationManager.GPS_PROVIDER) {
            lastGpsAt = now
        } else if (now - lastGpsAt < 15_000L) {
            return
        }
        val t = target ?: return
        hasFix = true
        lat = location.latitude
        lng = location.longitude
        acc = location.accuracy
        speed = if (location.hasSpeed()) location.speed else Float.NaN
        val p = store.pos(t)
        dist = if (p != null) Geo.dist(lat, lng, p[0], p[1]) else Double.NaN
        if (p != null && !ringing && now > snoozedUntil && dist <= store.mode && location.accuracy <= 300f) {
            ring()
        }
        updateNotif(false)
        changed()
    }

    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {}
    @Deprecated("Deprecated in Java")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}

    private fun action(title: String, act: String, req: Int): Notification.Action {
        val pi = PendingIntent.getService(this, req, Intent(this, TrackService::class.java).setAction(act), PI_FLAGS)
        return Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_bus), title, pi).build()
    }

    private fun ring() {
        ringing = true
        Alarm.start(this, true)
        val full = PendingIntent.getActivity(
            this, 10,
            Intent(this, AlarmActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PI_FLAGS
        )
        val n = Notification.Builder(this, CH_ALARM)
            .setSmallIcon(R.drawable.ic_bus)
            .setContentTitle("快到站了！")
            .setContentText("${target}，還有 ${Geo.fmt(dist)}")
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setFullScreenIntent(full, true)
            .setContentIntent(full)
            .addAction(action("我醒了", ACTION_WAKE, 11))
            .addAction(action("停止追蹤", ACTION_STOP, 12))
            .build()
        nm.notify(N_ALARM, n)
    }

    private fun silence() {
        Alarm.stop(this)
        nm.cancel(N_ALARM)
        ringing = false
    }

    private fun trackNotif(): Notification {
        val open = PendingIntent.getActivity(
            this, 20,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PI_FLAGS
        )
        val text = when {
            !hasFix -> "定位中…"
            dist.isNaN() -> "下車站缺座標"
            else -> "還有 ${Geo.fmt(dist)}"
        }
        return Notification.Builder(this, CH_TRACK)
            .setSmallIcon(R.drawable.ic_bus)
            .setContentTitle("往 ${Stops.label(target ?: "")}")
            .setContentText("$text・${Geo.fmt(store.mode)} 內叫你")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(action("停止追蹤", ACTION_STOP, 21))
            .build()
    }

    private fun updateNotif(force: Boolean) {
        if (!running) return
        val now = System.currentTimeMillis()
        if (!force && now - lastNotifAt < 5000L) return
        lastNotifAt = now
        nm.notify(N_TRACK, trackNotif())
    }

    private fun removeLocation() {
        try { lm?.removeUpdates(this) } catch (e: Exception) { }
        lm = null
        lastGpsAt = 0L
    }

    private fun stopTracking() {
        removeLocation()
        silence()
        h.removeCallbacks(autoStop)
        wl?.let { if (it.isHeld) it.release() }
        running = false
        hasFix = false
        target = null
        store.clearActive()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        changed()
    }

    override fun onDestroy() {
        removeLocation()
        silence()
        h.removeCallbacks(autoStop)
        wl?.let { if (it.isHeld) it.release() }
        if (running) {
            running = false
            changed()
        }
        super.onDestroy()
    }
}
