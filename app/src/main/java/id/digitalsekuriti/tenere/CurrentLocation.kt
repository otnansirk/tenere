package id.digitalsekuriti.tenere

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.location.LocationCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

private const val TIMEOUT_MS = 12_000L
private const val RECENT_NANOS = 60_000_000_000L // 1 minute

val LOCATION_PERMISSIONS = arrayOf(
    Manifest.permission.ACCESS_FINE_LOCATION,
    Manifest.permission.ACCESS_COARSE_LOCATION,
)

fun hasLocationPermission(context: Context): Boolean = LOCATION_PERMISSIONS.any {
    ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
}

/** The phone's real location, read once on request. Null if not found. */
suspend fun currentLocation(context: Context): GeoPoint? {
    if (!hasLocationPermission(context)) return null
    val manager = context.getSystemService(LocationManager::class.java)
    val providers = buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(LocationManager.FUSED_PROVIDER)
        add(LocationManager.NETWORK_PROVIDER)
        add(LocationManager.GPS_PROVIDER)
    }
    lastKnown(manager, providers)?.let { return it }
    // All sources are asked at once; the first one to answer with a real location wins.
    return withTimeoutOrNull(TIMEOUT_MS) {
        channelFlow {
            providers.forEach { provider -> launch { send(request(context, manager, provider)) } }
        }.mapNotNull { it?.realPoint() }.firstOrNull()
    }
}

/** A leftover mock location that was just stopped is not a real location. */
private fun Location.realPoint(): GeoPoint? =
    if (LocationCompat.isMock(this)) null else GeoPoint(latitude, longitude)

@SuppressLint("MissingPermission") // already checked in currentLocation
private fun lastKnown(manager: LocationManager, providers: List<String>): GeoPoint? = providers
    .mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
    .filter { SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos < RECENT_NANOS && !LocationCompat.isMock(it) }
    .minByOrNull { it.accuracy }?.realPoint()

@SuppressLint("MissingPermission") // already checked in currentLocation
private suspend fun request(context: Context, manager: LocationManager, provider: String): Location? =
    suspendCancellableCoroutine { task ->
        val signal = CancellationSignal()
        task.invokeOnCancellation { signal.cancel() }
        try {
            LocationManagerCompat.getCurrentLocation(
                manager, provider, signal, ContextCompat.getMainExecutor(context),
            ) { if (task.isActive) task.resume(it) }
        } catch (e: IllegalArgumentException) {
            task.resume(null) // this provider does not exist on the phone
        } catch (e: SecurityException) {
            task.resume(null) // this provider needs the precise location permission
        }
    }
