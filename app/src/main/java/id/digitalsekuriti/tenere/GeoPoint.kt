package id.digitalsekuriti.tenere

import java.util.Locale

data class GeoPoint(val lat: Double, val lng: Double) {
    override fun toString(): String = String.format(Locale.ROOT, "%.6f, %.6f", lat, lng)
}

private const val NUMBER = """([+-]?\d{1,3}(?:\.\d+)?)"""
private val PLAIN = Regex("""^\(?\s*$NUMBER\s*[,;\s]\s*$NUMBER\s*\)?$""")
private val MAP_LINK = Regex("""(?:@|[?&](?:q|query|ll)=|^geo:)$NUMBER(?:,|%2C)$NUMBER""", RegexOption.IGNORE_CASE)

/** Accepts "-6.2, 106.8", "geo:-6.2,106.8", or a map link that contains coordinates. */
fun parsePoint(text: String): GeoPoint? {
    val t = text.trim()
    val (lat, lng) = (PLAIN.find(t) ?: MAP_LINK.find(t))?.destructured ?: return null
    return GeoPoint(lat.toDouble(), lng.toDouble()).takeIf { it.lat in -90.0..90.0 && it.lng in -180.0..180.0 }
}
