package id.digitalsekuriti.tenere

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import androidx.core.location.LocationCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

val LOCATION_PERMISSIONS = arrayOf(
    Manifest.permission.ACCESS_FINE_LOCATION,
    Manifest.permission.ACCESS_COARSE_LOCATION,
)

fun hasLocationPermission(context: Context): Boolean = LOCATION_PERMISSIONS.any {
    ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
}

/** Lokasi asli HP, dibaca sekali saja saat diminta. Null kalau tidak ditemukan. */
suspend fun currentLocation(context: Context): GeoPoint? {
    if (!hasLocationPermission(context)) return null
    val manager = context.getSystemService(LocationManager::class.java)
    val providers = buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(LocationManager.FUSED_PROVIDER)
        add(LocationManager.NETWORK_PROVIDER)
        add(LocationManager.GPS_PROVIDER)
    }
    for (provider in providers) {
        val location = withTimeoutOrNull(10_000) { request(context, manager, provider) } ?: continue
        // Sisa lokasi palsu yang baru dihentikan bukan lokasi asli.
        if (!LocationCompat.isMock(location)) return GeoPoint(location.latitude, location.longitude)
    }
    return null
}

@SuppressLint("MissingPermission") // sudah dicek di currentLocation
private suspend fun request(context: Context, manager: LocationManager, provider: String): Location? =
    suspendCancellableCoroutine { task ->
        val signal = CancellationSignal()
        task.invokeOnCancellation { signal.cancel() }
        try {
            LocationManagerCompat.getCurrentLocation(
                manager, provider, signal, ContextCompat.getMainExecutor(context),
            ) { if (task.isActive) task.resume(it) }
        } catch (e: IllegalArgumentException) {
            task.resume(null) // provider tidak ada di HP
        } catch (e: SecurityException) {
            task.resume(null) // provider butuh izin lokasi presisi
        }
    }
