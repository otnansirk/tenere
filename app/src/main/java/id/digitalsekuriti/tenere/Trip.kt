package id.digitalsekuriti.tenere

import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Jarak dalam meter. */
fun GeoPoint.distanceTo(o: GeoPoint): Double {
    val dLat = Math.toRadians(o.lat - lat)
    val dLng = Math.toRadians(o.lng - lng)
    val h = sin(dLat / 2).pow(2) + cos(Math.toRadians(lat)) * cos(Math.toRadians(o.lat)) * sin(dLng / 2).pow(2)
    return 2 * 6_371_000 * asin(sqrt(h.coerceIn(0.0, 1.0)))
}

/** Arah 0-360 derajat, 0 = utara. */
fun GeoPoint.bearingTo(o: GeoPoint): Float {
    val a = Math.toRadians(lat)
    val b = Math.toRadians(o.lat)
    val d = Math.toRadians(o.lng - lng)
    val degrees = Math.toDegrees(atan2(sin(d) * cos(b), cos(a) * sin(b) - sin(a) * cos(b) * cos(d)))
    return ((degrees + 360) % 360).toFloat()
}

/** Jalur hasil pencarian rute, minimal dua titik yang berbeda. */
class Route(val points: List<GeoPoint>) {
    private val reached = points.zipWithNext { a, b -> a.distanceTo(b) }.runningFold(0.0, Double::plus)
    val length: Double get() = reached.last()

    /** Posisi dan arah setelah menempuh [meters] dari awal. */
    fun at(meters: Double): Pair<GeoPoint, Float> {
        val d = meters.coerceIn(0.0, length)
        val found = reached.binarySearch(d).let { if (it >= 0) it else -it - 2 }
        var i = found.coerceIn(0, points.size - 2)
        while (i > 0 && reached[i + 1] == reached[i]) i-- // lewati titik ganda di ujung
        val a = points[i]
        val b = points[i + 1]
        val part = reached[i + 1] - reached[i]
        val f = if (part == 0.0) 0.0 else (d - reached[i]) / part
        return GeoPoint(a.lat + (b.lat - a.lat) * f, a.lng + (b.lng - a.lng) * f) to a.bearingTo(b)
    }
}

/** Perjalanan yang sedang disimulasikan. */
data class Trip(
    val route: Route,
    val speedKmh: Int,
    val backAndForth: Boolean,
    val traveled: Double = 0.0,
    val forward: Boolean = true,
    val paused: Boolean = false,
) {
    val arrived: Boolean get() = !backAndForth && traveled >= route.length
    val moving: Boolean get() = !paused && !arrived
    val point: GeoPoint get() = route.at(traveled).first
    val bearing: Float get() = route.at(traveled).second.let { if (forward) it else (it + 180) % 360 }

    fun advance(seconds: Double): Trip {
        if (!moving) return this
        val step = speedKmh / 3.6 * seconds
        if (!backAndForth) return copy(traveled = (traveled + step).coerceAtMost(route.length))
        // Bolak-balik: anggap jalur sepanjang 2x, lalu lipat separuh keduanya.
        val lap = route.length * 2
        val position = ((if (forward) traveled else lap - traveled) + step) % lap
        return if (position <= route.length) copy(traveled = position, forward = true)
        else copy(traveled = lap - position, forward = false)
    }
}

fun formatDistance(meters: Double): String =
    if (meters < 1000) "${meters.toInt()} m" else String.format(java.util.Locale.ROOT, "%.1f km", meters / 1000)

fun formatDuration(meters: Double, speedKmh: Int): String {
    val minutes = (meters / (speedKmh / 3.6) / 60).toInt().coerceAtLeast(1)
    return if (minutes < 60) "$minutes min" else "${minutes / 60} h ${minutes % 60} min"
}
