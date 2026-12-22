package id.digitalsekuriti.doboosgps

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateOffsetAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Kotak tetap tampil selama ini walau kode tidak terbaca di beberapa frame. */
const val BOX_HOLD_MS = 450L
const val BOX_FADE_MS = 200L

/** Satu kode yang terbaca; [corners] dalam koordinat layar. */
data class SeenCode(val value: String, val format: String, val corners: List<Offset>) {
    /** Dua stiker dengan isi yang sama dianggap satu kode. */
    val id: String get() = "$format|$value"
}

data class BoxTrack(
    val key: String,
    val code: SeenCode,
    val firstSeen: Long,
    val lastSeen: Long,
    val visible: Boolean = true,
)

/** Kode unik yang sedang terlihat, urut dari yang pertama terdeteksi supaya nomornya stabil. */
fun List<BoxTrack>.visibleCodes(): List<SeenCode> =
    filter { it.visible }.sortedWith(compareBy({ it.firstSeen }, { it.key })).map { it.code }.distinctBy { it.id }

/** Nomor hanya dipakai kalau ada lebih dari satu kode. */
fun numbersFor(ids: List<String>): Map<String, Int> =
    if (ids.size < 2) emptyMap() else ids.withIndex().associate { (i, id) -> id to i + 1 }

/** Gabungkan hasil frame baru dengan kotak lama, supaya frame yang meleset tidak membuat kedip. */
fun List<BoxTrack>.merge(seen: List<SeenCode>, now: Long): List<BoxTrack> {
    val old = associateBy { it.key }
    val count = mutableMapOf<String, Int>()
    val fresh = seen.filter { it.corners.size == 4 }.map { code ->
        val n = count.merge(code.id, 1, Int::plus)
        val key = "${code.id}|$n"
        val corners = old[key]?.let { alignCorners(it.code.corners, code.corners) } ?: code.corners
        BoxTrack(key, code.copy(corners = corners), old[key]?.firstSeen ?: now, now)
    }
    val keys = fresh.mapTo(mutableSetOf()) { it.key }
    val kept = filter { it.key !in keys && now - it.lastSeen <= BOX_HOLD_MS + BOX_FADE_MS }
        .map { it.copy(visible = now - it.lastSeen <= BOX_HOLD_MS) }
    return fresh + kept
}

/** Urutan sudut bisa berputar antar-frame; samakan agar kotak tidak terpuntir saat dianimasikan. */
private fun alignCorners(old: List<Offset>, new: List<Offset>): List<Offset> =
    new.indices.map { shift -> new.indices.map { new[(it + shift) % new.size] } }
        .minByOrNull { c -> c.indices.sumOf { (c[it] - old[it]).getDistanceSquared().toDouble() } } ?: new

@Composable
fun DetectionOverlay(tracks: List<BoxTrack>, numbers: Map<String, Int>) {
    tracks.forEach { track -> key(track.key) { DetectionBox(track, numbers[track.code.id]) } }
}

@Composable
private fun DetectionBox(track: BoxTrack, number: Int?) {
    val measurer = rememberTextMeasurer()
    val corners = track.code.corners.map {
        animateOffsetAsState(it, spring(stiffness = Spring.StiffnessMediumLow), label = "corner")
    }
    val color = Color(0xFF00E676)
    val alpha = remember { Animatable(0f) }
    LaunchedEffect(track.visible) {
        alpha.animateTo(if (track.visible) 1f else 0f, tween(BOX_FADE_MS.toInt()))
    }
    Canvas(Modifier.fillMaxSize()) {
        val path = Path().apply {
            corners.forEachIndexed { i, c -> if (i == 0) moveTo(c.value.x, c.value.y) else lineTo(c.value.x, c.value.y) }
            close()
        }
        drawPath(path, color, alpha = 0.18f * alpha.value)
        drawPath(path, color, alpha = alpha.value, style = Stroke(width = 4.dp.toPx(), join = StrokeJoin.Round))
        if (number != null) {
            val middle = corners.fold(Offset.Zero) { sum, c -> sum + c.value } / corners.size.toFloat()
            val text = measurer.measure(
                number.toString(),
                TextStyle(color = Color.Black, fontSize = 18.sp, fontWeight = FontWeight.Bold),
            )
            drawCircle(color, radius = 16.dp.toPx(), center = middle, alpha = alpha.value)
            drawText(
                text,
                topLeft = middle - Offset(text.size.width / 2f, text.size.height / 2f),
                alpha = alpha.value,
            )
        }
    }
}
