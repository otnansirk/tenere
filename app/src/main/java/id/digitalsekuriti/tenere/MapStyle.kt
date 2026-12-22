package id.digitalsekuriti.tenere

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import org.maplibre.android.maps.Style

/** Warna harus sama dengan GROUPS di tools/make_map_style.py. */
private val POI_COLORS = mapOf(
    "poi_food" to "#d9650b", "poi_shop" to "#2f6fdb", "poi_health" to "#d93a3a", "poi_park" to "#1d8a45",
    "poi_sight" to "#0f8a96", "poi_lodging" to "#c2378a", "poi_transit" to "#3f63b5", "poi_other" to "#667085",
)

fun mapStyle(context: Context): Style.Builder {
    val builder = Style.Builder().fromUri("asset://map_style.json")
    POI_COLORS.forEach { (name, color) -> builder.withImage(name, dot(context, Color.parseColor(color))) }
    return builder
}

private fun dot(context: Context, color: Int): Bitmap {
    val metrics = context.resources.displayMetrics
    val size = (18 * metrics.density).toInt()
    val bitmap = Bitmap.createBitmap(metrics, size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val middle = size / 2f
    listOf(1f to Color.WHITE, 0.83f to color, 0.28f to Color.WHITE).forEach { (radius, fill) ->
        paint.color = fill
        canvas.drawCircle(middle, middle, middle * radius, paint)
    }
    return bitmap
}
