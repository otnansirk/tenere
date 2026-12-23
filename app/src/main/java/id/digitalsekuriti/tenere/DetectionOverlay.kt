package id.digitalsekuriti.tenere

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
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

/** Kode yang diikuti bingkai utama: yang paling lama terlihat, atau null supaya kembali ke tengah. */
fun List<BoxTrack>.lead(): BoxTrack? = filter { it.visible }.minWithOrNull(compareBy({ it.firstSeen }, { it.key }))

/** Bingkai diam di tengah layar; urutan sudut searah jarum jam dari kiri atas. */
fun homeCorners(width: Float, height: Float): List<Offset> {
    val half = minOf(width * 0.62f, height * 0.42f) / 2
    val x = width / 2
    val y = height * 0.46f // sedikit ke atas, menjauhi tombol di bawah
    return listOf(Offset(x - half, y - half), Offset(x + half, y - half), Offset(x + half, y + half), Offset(x - half, y + half))
}

/** Lebarkan kotak sejauh [by] di tiap sisi, supaya bingkai tidak menutupi kodenya. */
fun List<Offset>.outset(by: Float): List<Offset> = indices.map { i ->
    val p = this[i]
    p + (direction(this[(i + size - 1) % size], p) + direction(this[(i + 1) % size], p)) * by
}

private fun direction(from: Offset, to: Offset): Offset {
    val d = to - from
    val length = d.getDistance()
    return if (length < 0.01f) Offset.Zero else d / length
}

private val FrameColors = listOf(Color(0xFF4285F4), Color(0xFFEA4335), Color(0xFFFBBC04), Color(0xFF34A853))

/**
 * Bingkai warna-warni yang menunggu di tengah lalu meluncur ke kode yang terbaca.
 * Kode kedua dan seterusnya mendapat bingkai sendiri yang keluar dari bingkai utama.
 */
@Composable
fun DetectionOverlay(tracks: List<BoxTrack>, numbers: Map<String, Int>) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val home = remember(constraints) { homeCorners(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat()) }
        val pad = with(LocalDensity.current) { 12.dp.toPx() }
        val lead = tracks.lead()
        val leadCorners = animatedCorners(lead?.code?.corners?.outset(pad) ?: home) { home }
        val locked by animateFloatAsState(if (lead != null) 1f else 0f, tween(250), label = "locked")
        val appear = remember { Animatable(0f) }
        LaunchedEffect(Unit) { appear.animateTo(1f, tween(350)) }

        if (lead == null) {
            val breath by rememberInfiniteTransition(label = "breath").animateFloat(
                0.97f, 1.03f, infiniteRepeatable(tween(1100), RepeatMode.Reverse), label = "breath",
            )
            Frame(leadCorners, { locked }, { appear.value }, { breath + (1f - appear.value) * 0.25f }, null)
        } else {
            Frame(leadCorners, { locked }, { appear.value }, { 1f }, numbers[lead.code.id])
        }
        // Saat tidak ada kode lagi, hanya bingkai utama yang tersisa dan kembali ke tengah.
        if (lead != null) tracks.filter { it.key != lead.key }.forEach { track ->
            key(track.key) {
                val corners = animatedCorners(track.code.corners.outset(pad)) { leadCorners.map { it.value } }
                val alpha by animateFloatAsState(if (track.visible) 1f else 0f, tween(BOX_FADE_MS.toInt()), label = "alpha")
                Frame(corners, { 1f }, { alpha }, { 1f }, numbers[track.code.id])
            }
        }
    }
}

/** Sudut yang bergerak halus ke [target], dimulai dari [start] saat pertama tampil. */
@Composable
private fun animatedCorners(target: List<Offset>, start: () -> List<Offset>): List<State<Offset>> {
    val first = remember { Snapshot.withoutReadObservation(start) }
    var goal by remember { mutableStateOf(first) }
    LaunchedEffect(target) { goal = alignCorners(goal, target) }
    return List(4) {
        animateOffsetAsState(goal[it], spring(dampingRatio = 0.75f, stiffness = 300f), label = "corner")
    }
}

/** [locked] 0 = empat siku terpisah, 1 = siku menyambung mengelilingi kode. */
@Composable
private fun Frame(
    corners: List<State<Offset>>,
    locked: () -> Float,
    alpha: () -> Float,
    scale: () -> Float,
    number: Int?,
) {
    val measurer = rememberTextMeasurer()
    val path = remember { Path() }
    Canvas(Modifier.fillMaxSize()) {
        val raw = corners.map { it.value }
        val middle = raw.fold(Offset.Zero) { sum, c -> sum + c } / raw.size.toFloat()
        val points = raw.map { middle + (it - middle) * scale() }
        val width = 5.dp.toPx()
        // Bayangan tipis dulu, supaya warnanya tetap terbaca di atas kertas putih.
        for (pass in 0..1) points.forEachIndexed { i, p ->
            val before = points[(i + 3) % 4] - p
            val after = points[(i + 1) % 4] - p
            val radius = minOf(22.dp.toPx(), before.getDistance() * 0.3f, after.getDistance() * 0.3f)
            val reach = 0.26f + 0.24f * locked()
            path.reset()
            val from = p + before * reach
            val to = p + after * reach
            val a = p + direction(Offset.Zero, before) * radius
            val b = p + direction(Offset.Zero, after) * radius
            path.moveTo(from.x, from.y)
            // Pada sisi yang sangat pendek, lengkungan bisa lebih panjang dari sikunya.
            if (radius < before.getDistance() * reach) path.lineTo(a.x, a.y)
            path.quadraticTo(p.x, p.y, b.x, b.y)
            if (radius < after.getDistance() * reach) path.lineTo(to.x, to.y)
            drawPath(
                path,
                if (pass == 0) Color.Black else FrameColors[i],
                alpha = alpha().coerceIn(0f, 1f) * if (pass == 0) 0.25f else 1f,
                style = Stroke(if (pass == 0) width + 3.dp.toPx() else width, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
        if (number != null) {
            val text = measurer.measure(
                number.toString(),
                TextStyle(color = Color.Black, fontSize = 18.sp, fontWeight = FontWeight.Bold),
            )
            drawCircle(Color.White, radius = 16.dp.toPx(), center = middle, alpha = alpha())
            drawText(text, topLeft = middle - Offset(text.size.width / 2f, text.size.height / 2f), alpha = alpha())
        }
    }
}
