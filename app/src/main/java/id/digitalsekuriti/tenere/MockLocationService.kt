package id.digitalsekuriti.tenere

import android.annotation.SuppressLint
import android.app.AppOpsManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationManager
import android.location.provider.ProviderProperties
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.location.LocationCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet

/** The last chosen point, so the map and the service can pick up where they left off. */
class PointStore(context: Context) {
    private val prefs = context.getSharedPreferences("gps", Context.MODE_PRIVATE)
    var last: GeoPoint?
        get() = prefs.getString("last", null)?.let(::parsePoint)
        set(value) = prefs.edit().putString("last", value?.toString()).apply()

    /** Stays true until the user taps Stop, even if the system kills the process. */
    var running: Boolean
        get() = prefs.getBoolean("running", false)
        set(value) = prefs.edit().putBoolean("running", value).apply()
}

/**
 * Sends locations through Android's official Mock Location feature while the service runs.
 * Android marks these locations as mock, so other apps can tell.
 */
class MockLocationService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val locationManager by lazy { getSystemService(LocationManager::class.java) }
    private var providers = emptyList<String>()
    private val playServices by lazy { PlayServicesMock(applicationContext) }
    private var point: GeoPoint? = null
    private var lastTick = 0L
    private var startedAt = 0L
    private var ticks = 0
    private val wakeLock by lazy {
        getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Tenere:route")
            .apply { setReferenceCounted(false) }
    }

    private val tick = object : Runnable {
        override fun run() {
            move()
            if (push()) {
                mutableStatus.value =
                    mockStatus(androidConfirmed(), playServices.state, SystemClock.elapsedRealtime() - startedAt)
                handler.postDelayed(this, INTERVAL_MS)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            PointStore(this).running = false
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_SHOW_AGAIN) {
            // The notification was swiped away: show it again so the user remembers Fake GPS is still on.
            point?.let { getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(it)) }
                ?: stopSelf()
            return if (point != null) START_STICKY else START_NOT_STICKY
        }
        if (intent?.action == ACTION_REFRESH && point != null) {
            runCatching { showNotification(point) }
            return START_STICKY
        }
        // If the system restarted the service, the route is gone: stay at the last position.
        if (intent?.action != ACTION_ROUTE) mutableTrip.value = null
        val target = mutableTrip.value?.point
            ?: intent?.getStringExtra(EXTRA_POINT)?.let(::parsePoint) ?: PointStore(this).last
        // Must be called right after startForegroundService, even if it fails later.
        try {
            showNotification(target)
        } catch (e: IllegalStateException) {
            // Android 12+: a service restarted in the background is refused unless Tenere is
            // exempt from battery optimization. Tell the user; the "on" state is kept.
            notifyStopped()
            cleanUp(this)
            stopSelf()
            return START_NOT_STICKY
        }
        getSystemService(NotificationManager::class.java).cancel(STOPPED_ID)
        if (target == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        point = target
        if (providers.isEmpty()) {
            try {
                providers = addProviders()
            } catch (e: SecurityException) {
                return fail("Tenere is not selected as the mock location app")
            }
            if (providers.isEmpty()) return fail("This phone does not accept mock locations")
        }
        handler.removeCallbacks(tick)
        PointStore(this).running = true
        mutableActive.value = target
        lastTick = SystemClock.elapsedRealtime()
        startedAt = lastTick
        mutableStatus.value = MockStatus.STARTING
        playServices.expectNewPoint()
        tick.run()
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        // Restore the real GPS.
        providers.forEach { runCatching { locationManager.removeTestProvider(it) } }
        playServices.stop()
        mutableStatus.value = MockStatus.OFF
        mutableActive.value = null
        mutableTrip.value = null
        if (wakeLock.isHeld) wakeLock.release()
        super.onDestroy()
    }

    private fun fail(message: String): Int {
        error.value = message
        PointStore(this).running = false
        mutableTrip.value = null
        stopSelf()
        return START_NOT_STICKY
    }

    private fun notifyStopped() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(STOPPED_CHANNEL, "Fake GPS stopped", NotificationManager.IMPORTANCE_HIGH),
        )
        val open = PendingIntent.getActivity(this, 0, MainActivity.openGps(this), PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(this, STOPPED_CHANNEL)
            .setSmallIcon(R.drawable.ic_pin)
            .setContentTitle("Your phone stopped Fake GPS")
            .setContentText("Apps now see your real location. Tap to turn it back on.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        manager.notify(STOPPED_ID, notification)
    }

    private fun showNotification(target: GeoPoint?) {
        val base = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && hasLocationPermission(this)) {
            // The location type keeps the Play services mock allowed while Tenere is off screen.
            val type = base or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            try {
                return ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(target), type)
            } catch (e: SecurityException) {
                // Restarted in the background: the location type is not allowed yet.
            }
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(target), base)
    }

    private fun addProviders(): List<String> {
        return providerNames().filter { name ->
            try {
                runCatching { locationManager.removeTestProvider(name) }
                locationManager.addTestProvider(
                    name, false, false, false, false, true, true, true,
                    ProviderProperties.POWER_USAGE_LOW, ProviderProperties.ACCURACY_FINE,
                )
                locationManager.setTestProviderEnabled(name, true)
                true
            } catch (e: IllegalArgumentException) {
                false // this provider does not exist on the phone
            }
        }
    }

    /** Advances the trip by the time that actually passed. */
    private fun move() {
        val now = SystemClock.elapsedRealtime()
        val seconds = (now - lastTick) / 1000.0
        lastTick = now
        val trip = mutableTrip.updateAndGet { it?.advance(seconds) }
        if (trip?.moving == true) {
            wakeLock.acquire(WAKE_MS) // renewed every second, released on its own if the service dies
        } else if (wakeLock.isHeld) {
            wakeLock.release()
        }
        if (trip == null) return
        point = trip.point
        mutableActive.value = trip.point
        if (ticks++ % 10 == 0) PointStore(this).last = trip.point
    }

    private fun push(): Boolean {
        val p = point ?: return false
        return try {
            try {
                send(p)
            } catch (e: IllegalArgumentException) {
                // The system dropped the provider: add it again instead of silently returning to the real GPS.
                providers = addProviders()
                send(p)
            }
            playServices.push(location("fused", p), mutableTrip.value?.speedKmh ?: 0)
            true
        } catch (e: SecurityException) {
            fail("Mock location permission was removed")
            false
        } catch (e: IllegalArgumentException) {
            fail("Mock location was stopped by the system")
            false
        }
    }

    /** Reads back from Android: every provider must return the current mock point. */
    @SuppressLint("MissingPermission") // without the location permission, just trust that sending succeeded
    private fun androidConfirmed(): Boolean {
        val p = point ?: return false
        if (!hasLocationPermission(this)) return true
        return providers.all { name ->
            // Null or an error means it cannot be read yet, for example while Location is off.
            val read = runCatching { locationManager.getLastKnownLocation(name) }.getOrNull() ?: return@all false
            matches(GeoPoint(read.latitude, read.longitude), LocationCompat.isMock(read), p, mutableTrip.value?.speedKmh ?: 0)
        }
    }

    private fun send(p: GeoPoint) = providers.forEach { locationManager.setTestProviderLocation(it, location(it, p)) }

    private fun location(provider: String, p: GeoPoint) = Location(provider).apply {
        latitude = p.lat
        longitude = p.lng
        accuracy = 5f
        altitude = 0.0
        mutableTrip.value?.let { trip ->
            speed = if (trip.moving) trip.speedKmh / 3.6f else 0f
            bearing = trip.bearing
        }
        time = System.currentTimeMillis()
        elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
    }

    private fun notification(p: GeoPoint?) = NotificationCompat.Builder(this, CHANNEL).run {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Fake GPS", NotificationManager.IMPORTANCE_LOW),
        )
        val open = MainActivity.openGps(this@MockLocationService)
        val stop = Intent(this@MockLocationService, MockLocationService::class.java).setAction(ACTION_STOP)
        val again = Intent(this@MockLocationService, MockLocationService::class.java).setAction(ACTION_SHOW_AGAIN)
        setDeleteIntent(PendingIntent.getService(this@MockLocationService, 2, again, PendingIntent.FLAG_IMMUTABLE))
        setOnlyAlertOnce(true)
        setSmallIcon(R.drawable.ic_pin)
        setContentTitle("Fake GPS is on")
        setContentText(if (mutableTrip.value != null) "Following a route" else p?.toString())
        setOngoing(true)
        setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        setContentIntent(PendingIntent.getActivity(this@MockLocationService, 0, open, PendingIntent.FLAG_IMMUTABLE))
        addAction(0, "Stop", PendingIntent.getService(this@MockLocationService, 1, stop, PendingIntent.FLAG_IMMUTABLE))
        build()
    }

    companion object {
        private const val CHANNEL = "fake_gps"
        private const val NOTIFICATION_ID = 1
        private const val STOPPED_CHANNEL = "fake_gps_stopped"
        private const val STOPPED_ID = 2
        private const val INTERVAL_MS = 1000L
        private const val WAKE_MS = 30_000L
        private const val ACTION_STOP = "stop"
        private const val ACTION_ROUTE = "route"
        private const val ACTION_REFRESH = "refresh"
        private const val ACTION_SHOW_AGAIN = "show_again"
        private const val EXTRA_POINT = "point"

        private val mutableActive = MutableStateFlow<GeoPoint?>(null)

        /** The active mock location, or null when off. */
        val active: StateFlow<GeoPoint?> = mutableActive

        private val mutableStatus = MutableStateFlow(MockStatus.OFF)

        /** Whether the mock location is really being read back. */
        val status: StateFlow<MockStatus> = mutableStatus

        private val mutableTrip = MutableStateFlow<Trip?>(null)

        /** The route being simulated, or null when staying at one point. */
        val trip: StateFlow<Trip?> = mutableTrip
        val error = MutableStateFlow<String?>(null)

        fun start(context: Context, point: GeoPoint) {
            PointStore(context).last = point
            val intent = Intent(context, MockLocationService::class.java).putExtra(EXTRA_POINT, point.toString())
            ContextCompat.startForegroundService(context, intent)
        }

        fun startTrip(context: Context, trip: Trip) {
            mutableTrip.value = trip
            val intent = Intent(context, MockLocationService::class.java).setAction(ACTION_ROUTE)
            ContextCompat.startForegroundService(context, intent)
        }

        fun setSpeed(speedKmh: Int) = mutableTrip.update { it?.copy(speedKmh = speedKmh) }

        fun setPaused(paused: Boolean) = mutableTrip.update { it?.copy(paused = paused) }

        fun stop(context: Context) {
            PointStore(context).running = false
            context.stopService(Intent(context, MockLocationService::class.java))
        }

        /**
         * A service restarted in the background does not get the location type.
         * Called when Tenere is on screen, because that is when Android allows it.
         */
        fun refresh(context: Context) {
            if (active.value == null) return
            runCatching { context.startService(Intent(context, MockLocationService::class.java).setAction(ACTION_REFRESH)) }
        }

        /** Resumes if it was on but the process died; otherwise cleans up what is left. */
        fun restore(context: Context) {
            if (active.value != null) return
            val store = PointStore(context)
            val last = store.last
            if (store.running && last != null && isAllowed(context)) {
                runCatching { start(context, last) }
            } else {
                store.running = false
                cleanUp(context)
            }
        }

        /**
         * Restores the real GPS if a mock location was left in the system, for example after
         * the app was force-stopped or updated before onDestroy could run.
         */
        fun cleanUp(context: Context) {
            if (active.value != null || !isAllowed(context)) return
            val manager = context.getSystemService(LocationManager::class.java)
            providerNames().forEach { runCatching { manager.removeTestProvider(it) } }
            PlayServicesMock(context.applicationContext).stop()
        }

        private fun providerNames(): List<String> = buildList {
            add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(LocationManager.FUSED_PROVIDER)
        }

        /** Whether Tenere is selected in Developer options. */
        fun isAllowed(context: Context): Boolean {
            val ops = context.getSystemService(AppOpsManager::class.java)
            val op = AppOpsManager.OPSTR_MOCK_LOCATION
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ops.unsafeCheckOpNoThrow(op, Process.myUid(), context.packageName)
            } else {
                @Suppress("DEPRECATION")
                ops.checkOpNoThrow(op, Process.myUid(), context.packageName)
            }
            return mode == AppOpsManager.MODE_ALLOWED
        }
    }
}

class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) MockLocationService.restore(context)
    }
}
