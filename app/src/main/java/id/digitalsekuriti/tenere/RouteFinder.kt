package id.digitalsekuriti.tenere

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

enum class TravelMode(val label: String, val server: String, val speedKmh: Int) {
    WALK("Walk", "foot", 5),
    BIKE("Bike", "bike", 15),
    CAR("Car", "car", 40),
}

class NoRouteException : Exception()

/**
 * Rute dari server OSRM milik FOSSGIS (data OpenStreetMap). Aturannya: maksimal satu
 * permintaan per detik, user agent yang jelas, dan sumbernya ditampilkan di aplikasi.
 */
suspend fun findRoute(points: List<GeoPoint>, mode: TravelMode): Route = withContext(Dispatchers.IO) {
    val path = points.joinToString(";") { String.format(Locale.ROOT, "%.6f,%.6f", it.lng, it.lat) }
    val url = URL(
        "https://routing.openstreetmap.de/routed-${mode.server}/route/v1/driving/$path?overview=full&geometries=geojson",
    )
    val connection = url.openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 15_000
        connection.readTimeout = 20_000
        connection.setRequestProperty("User-Agent", "Tenere-Android/0.1")
        // OSRM menjawab 400 dengan kode "NoRoute" atau "NoSegment" kalau tidak ada jalan.
        if (connection.responseCode == 400) throw NoRouteException()
        if (connection.responseCode != 200) throw IOException("HTTP ${connection.responseCode}")
        val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        val line = json.getJSONArray("routes").getJSONObject(0).getJSONObject("geometry").getJSONArray("coordinates")
        val route = List(line.length()) { i -> line.getJSONArray(i).let { GeoPoint(it.getDouble(1), it.getDouble(0)) } }
        if (route.size < 2 || route.all { it == route[0] }) throw NoRouteException()
        Route(route)
    } finally {
        connection.disconnect()
    }
}
