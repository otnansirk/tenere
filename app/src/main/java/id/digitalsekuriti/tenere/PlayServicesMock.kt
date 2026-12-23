package id.digitalsekuriti.tenere

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.util.Log
import androidx.core.location.LocationCompat
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailabilityLight
import com.google.android.gms.location.LocationServices

/**
 * Many apps, including browsers, read location through Google Play services instead of directly
 * from Android. This uses its official mock mode, and the result is still marked as mock.
 * Needs the location permission; without it or without Play services, this part is skipped.
 */
@SuppressLint("MissingPermission") // already checked by hasLocationPermission
class PlayServicesMock(private val context: Context) {
    private val client by lazy { LocationServices.getFusedLocationProviderClient(context) }
    private val installed by lazy {
        GoogleApiAvailabilityLight.getInstance().isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS
    }
    private var requested = false
    private var ready = false
    private var confirmed = false
    private var pushes = 0
    private var target: GeoPoint? = null
    private var speedKmh = 0

    val state: PlayState
        get() = when {
            !installed -> PlayState.NOT_INSTALLED
            !hasLocationPermission(context) -> PlayState.NO_PERMISSION
            ready && confirmed -> PlayState.CONFIRMED
            else -> PlayState.WAITING
        }

    /** A new point was chosen: the previous check no longer applies. */
    fun expectNewPoint() {
        confirmed = false
        pushes = 0
    }

    fun push(location: Location, speedKmh: Int) {
        if (!installed || !hasLocationPermission(context)) return
        target = GeoPoint(location.latitude, location.longitude)
        this.speedKmh = speedKmh
        if (!requested) {
            requested = true
            run("start") {
                client.setMockMode(true)
                    .addOnSuccessListener { ready = true }
                    .addOnFailureListener { requested = false } // retried on the next send
            }
        }
        if (ready) run("push") {
            client.setMockLocation(location)
                .addOnSuccessListener { if (!confirmed || pushes++ % 5 == 0) readBack() }
                .addOnFailureListener { ready = false; requested = false; confirmed = false }
        }
    }

    fun stop() {
        requested = false
        ready = false
        confirmed = false
        if (installed && hasLocationPermission(context)) run("stop") { client.setMockMode(false) }
    }

    private fun readBack() = run("check") {
        client.lastLocation.addOnSuccessListener { read ->
            val expected = target
            // Null means it cannot be read yet, not that it is wrong.
            if (read != null && expected != null) {
                confirmed = matches(GeoPoint(read.latitude, read.longitude), LocationCompat.isMock(read), expected, speedKmh)
            }
        }
    }

    private fun run(step: String, action: () -> Unit) {
        runCatching(action).onFailure { Log.w("Tenere", "Play Services mock $step failed: ${it.javaClass.simpleName}") }
    }
}
