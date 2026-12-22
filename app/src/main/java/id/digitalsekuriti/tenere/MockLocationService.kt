package id.digitalsekuriti.tenere

import android.app.AppOpsManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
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
import android.os.Process
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Titik terakhir yang dipilih, supaya peta dan service bisa melanjutkan. */
class PointStore(context: Context) {
    private val prefs = context.getSharedPreferences("gps", Context.MODE_PRIVATE)
    var last: GeoPoint?
        get() = prefs.getString("last", null)?.let(::parsePoint)
        set(value) = prefs.edit().putString("last", value?.toString()).apply()
}

/**
 * Mengirim lokasi lewat fitur resmi Mock Location Android selama service berjalan.
 * Android menandai lokasi ini sebagai mock, jadi aplikasi lain bisa mengetahuinya.
 */
class MockLocationService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val locationManager by lazy { getSystemService(LocationManager::class.java) }
    private var providers = emptyList<String>()
    private var point: GeoPoint? = null

    private val tick = object : Runnable {
        override fun run() {
            if (push()) handler.postDelayed(this, INTERVAL_MS)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        val target = intent?.getStringExtra(EXTRA_POINT)?.let(::parsePoint) ?: PointStore(this).last
        // Wajib dipanggil segera setelah startForegroundService, juga kalau nanti gagal.
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(target), type)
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
        mutableActive.value = target
        tick.run()
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        // Kembalikan GPS asli.
        providers.forEach { runCatching { locationManager.removeTestProvider(it) } }
        mutableActive.value = null
        super.onDestroy()
    }

    private fun fail(message: String): Int {
        error.value = message
        stopSelf()
        return START_NOT_STICKY
    }

    private fun addProviders(): List<String> {
        val names = mutableListOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) names += LocationManager.FUSED_PROVIDER
        return names.filter { name ->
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

    private fun push(): Boolean {
        val p = point ?: return false
        return try {
            providers.forEach { name ->
                locationManager.setTestProviderLocation(name, Location(name).apply {
                    latitude = p.lat
                    longitude = p.lng
                    accuracy = 5f
                    altitude = 0.0
                    time = System.currentTimeMillis()
                    elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
                })
            }
            true
        } catch (e: SecurityException) {
            fail("Mock location permission was removed")
            false
        } catch (e: IllegalArgumentException) {
            fail("Mock location was stopped by the system")
            false
        }
    }

    private fun notification(p: GeoPoint?) = NotificationCompat.Builder(this, CHANNEL).run {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Fake GPS", NotificationManager.IMPORTANCE_LOW),
        )
        val open = Intent(this@MockLocationService, MainActivity::class.java)
        val stop = Intent(this@MockLocationService, MockLocationService::class.java).setAction(ACTION_STOP)
        setSmallIcon(R.drawable.ic_pin)
        setContentTitle("Fake GPS is on")
        setContentText(p?.toString())
        setOngoing(true)
        setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        setContentIntent(PendingIntent.getActivity(this@MockLocationService, 0, open, PendingIntent.FLAG_IMMUTABLE))
        addAction(0, "Stop", PendingIntent.getService(this@MockLocationService, 1, stop, PendingIntent.FLAG_IMMUTABLE))
        build()
    }

    companion object {
        private const val CHANNEL = "fake_gps"
        private const val NOTIFICATION_ID = 1
        private const val INTERVAL_MS = 1000L
        private const val ACTION_STOP = "stop"
        private const val EXTRA_POINT = "point"

        private val mutableActive = MutableStateFlow<GeoPoint?>(null)

        /** Lokasi palsu yang sedang aktif, atau null kalau mati. */
        val active: StateFlow<GeoPoint?> = mutableActive
        val error = MutableStateFlow<String?>(null)

        fun start(context: Context, point: GeoPoint) {
            PointStore(context).last = point
            val intent = Intent(context, MockLocationService::class.java).putExtra(EXTRA_POINT, point.toString())
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, MockLocationService::class.java))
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
