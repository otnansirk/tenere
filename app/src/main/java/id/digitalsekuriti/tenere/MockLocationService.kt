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

/** Titik terakhir yang dipilih, supaya peta dan service bisa melanjutkan. */
class PointStore(context: Context) {
    private val prefs = context.getSharedPreferences("gps", Context.MODE_PRIVATE)
    var last: GeoPoint?
        get() = prefs.getString("last", null)?.let(::parsePoint)
        set(value) = prefs.edit().putString("last", value?.toString()).apply()

    /** Tetap true sampai pengguna menekan Stop, walau prosesnya dimatikan sistem. */
    var running: Boolean
        get() = prefs.getBoolean("running", false)
        set(value) = prefs.edit().putBoolean("running", value).apply()
}

/**
 * Mengirim lokasi lewat fitur resmi Mock Location Android selama service berjalan.
 * Android menandai lokasi ini sebagai mock, jadi aplikasi lain bisa mengetahuinya.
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
            // Notifikasi digeser: munculkan lagi supaya pengguna tidak lupa Fake GPS masih menyala.
            point?.let { getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(it)) }
                ?: stopSelf()
            return if (point != null) START_STICKY else START_NOT_STICKY
        }
        if (intent?.action == ACTION_REFRESH && point != null) {
            runCatching { showNotification(point) }
            return START_STICKY
        }
        // Kalau service dihidupkan ulang oleh sistem, rutenya sudah hilang: diam di posisi terakhir.
        if (intent?.action != ACTION_ROUTE) mutableTrip.value = null
        val target = mutableTrip.value?.point
            ?: intent?.getStringExtra(EXTRA_POINT)?.let(::parsePoint) ?: PointStore(this).last
        // Wajib dipanggil segera setelah startForegroundService, juga kalau nanti gagal.
        try {
            showNotification(target)
        } catch (e: IllegalStateException) {
            // Android 12+: service yang dihidupkan ulang di latar belakang ditolak, kecuali Tenere
            // bebas dari penghemat baterai. Beri tahu pengguna; status menyala tetap disimpan.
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
        // Kembalikan GPS asli.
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
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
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
            // Tipe location membuat mock Play Services tetap diizinkan saat Tenere tidak di layar.
            val type = base or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            try {
                return ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(target), type)
            } catch (e: SecurityException) {
                // Dihidupkan ulang di latar belakang: tipe location belum boleh dipakai.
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
                false // provider ini tidak ada di HP
            }
        }
    }

    /** Majukan perjalanan sesuai waktu yang benar-benar berlalu. */
    private fun move() {
        val now = SystemClock.elapsedRealtime()
        val seconds = (now - lastTick) / 1000.0
        lastTick = now
        val trip = mutableTrip.updateAndGet { it?.advance(seconds) }
        if (trip?.moving == true) {
            wakeLock.acquire(WAKE_MS) // diperpanjang tiap detik, lepas sendiri kalau service mati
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
                // Sistem melepas provider: pasang lagi, jangan kembali ke GPS asli diam-diam.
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

    /** Baca balik dari Android: semua provider harus memberi titik palsu yang sekarang. */
    @SuppressLint("MissingPermission") // tanpa izin lokasi, cukup percaya pengiriman yang berhasil
    private fun androidConfirmed(): Boolean {
        val p = point ?: return false
        if (!hasLocationPermission(this)) return true
        return providers.all { name ->
            // Null atau error berarti belum bisa dibaca, misalnya saat Lokasi HP dimatikan.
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
        val open = Intent(this@MockLocationService, MainActivity::class.java)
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

        /** Lokasi palsu yang sedang aktif, atau null kalau mati. */
        val active: StateFlow<GeoPoint?> = mutableActive

        private val mutableStatus = MutableStateFlow(MockStatus.OFF)

        /** Hasil pengecekan apakah lokasi palsunya benar-benar terbaca. */
        val status: StateFlow<MockStatus> = mutableStatus

        private val mutableTrip = MutableStateFlow<Trip?>(null)

        /** Simulasi rute yang sedang berjalan, atau null kalau diam di satu titik. */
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
         * Service yang dihidupkan ulang di latar belakang tidak mendapat tipe location.
         * Dipanggil saat Tenere tampil di layar, karena saat itulah Android mengizinkannya.
         */
        fun refresh(context: Context) {
            if (active.value == null) return
            runCatching { context.startService(Intent(context, MockLocationService::class.java).setAction(ACTION_REFRESH)) }
        }

        /** Lanjutkan kalau tadinya menyala tetapi prosesnya mati; kalau tidak, bersihkan sisanya. */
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
         * Kembalikan GPS asli kalau lokasi palsu tertinggal di sistem, misalnya setelah
         * aplikasi dihentikan paksa atau diperbarui tanpa sempat menjalankan onDestroy.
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

        /** Apakah Tenere sudah dipilih di Developer Options. */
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
