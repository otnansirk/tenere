package id.digitalsekuriti.tenere

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

/** A tap on the camera image; [count] makes every tap a new one, even at the same point. */
data class Tap(val point: Offset, val count: Int)

sealed interface AimResult {
    data object Waiting : AimResult
    data object Nothing : AimResult
    data class Found(val finding: Finding) : AimResult
}

private const val PLAIN_TEXT_MS = 700L // leaves time for the camera to focus
private const val GIVE_UP_MS = 2500L
private const val UNSURE_GIVE_UP_MS = 4500L

/** Reads the one text the user tapped at [point], looking only inside [frame]. */
class TextAim(val point: Offset, val frame: List<Offset>, private val started: Long) {
    private val texts = mutableMapOf<String, Int>()

    /** The tapped text, for the frame on screen. */
    var box: BoxTrack? = null
        private set

    /**
     * Something useful in the tapped line (an account, phone or bank number) wins once it is certain.
     * Any other text is offered as it is, so a tap on readable text always leads somewhere.
     */
    fun update(lines: List<TextLine>, tracks: List<TextTrack>, now: Long): AimResult {
        val line = lines.map { it to it.corners.distanceTo(point) }.filter { (l, d) -> d <= l.height }.minByOrNull { it.second }?.first
        val target = line?.let { l ->
            tracks.filter { it.box.visible && l.corners.distanceTo(it.box.code.middle()) == 0f }
                .minByOrNull { it.box.code.corners.distanceTo(point) }
        }
        if (line != null) {
            texts[line.text] = (texts[line.text] ?: 0) + 1
            box = BoxTrack("aim", SeenCode("aim", "TEXT", target?.box?.code?.corners ?: line.corners), started, now)
        }
        target?.sure?.let { return AimResult.Found(it) }

        val elapsed = now - started
        val best = texts.maxByOrNull { it.value }
        return when {
            // An unconfirmed number is never passed off as plain text: a wrong digit could cost money.
            target != null -> if (elapsed >= UNSURE_GIVE_UP_MS) AimResult.Nothing else AimResult.Waiting
            best != null && (elapsed >= GIVE_UP_MS || elapsed >= PLAIN_TEXT_MS && best.value >= 2) ->
                AimResult.Found(Finding(FindingKind.TEXT, best.key.trim()))
            elapsed >= GIVE_UP_MS -> AimResult.Nothing
            else -> AimResult.Waiting
        }
    }
}

/** Waits for the code the user tapped at [point]. */
class CodeAim(private val point: Offset, private val started: Long) {
    fun expired(now: Long) = now - started >= GIVE_UP_MS

    fun pick(visible: List<BoxTrack>): BoxTrack? = visible.map { it to it.code.corners.distanceTo(point) }
        .filter { (track, distance) -> distance <= (track.code.corners[2] - track.code.corners[0]).getDistance() / 4 }
        .minByOrNull { it.second }?.first
}

/** Zero inside the upright box around these corners. */
fun List<Offset>.distanceTo(point: Offset): Float {
    val dx = maxOf(minOf { it.x } - point.x, 0f, point.x - maxOf { it.x })
    val dy = maxOf(minOf { it.y } - point.y, 0f, point.y - maxOf { it.y })
    return Offset(dx, dy).getDistance()
}

/** The strip that is read for a tap: full width and as tall as the usual frame, kept on screen. */
fun tapCorners(point: Offset, width: Float, height: Float): List<Offset> {
    val tall = height * 0.24f
    val top = (point.y - tall / 2).coerceIn(0f, height - tall)
    return listOf(Offset(0f, top), Offset(width, top), Offset(width, top + tall), Offset(0f, top + tall))
}

/** A short ring that shows the tap was received. */
@Composable
fun TapRing(tap: Tap?) {
    if (tap == null) return
    val progress = remember(tap) { Animatable(0f) }
    LaunchedEffect(tap) { progress.animateTo(1f, tween(600)) }
    Canvas(Modifier.fillMaxSize()) {
        val p = progress.value
        val radius = (44.dp.toPx()) - 14.dp.toPx() * minOf(1f, p * 2)
        val alpha = if (p < 0.5f) 1f else 2f * (1f - p)
        drawCircle(Color.Black, radius, tap.point, alpha * 0.25f, Stroke(5.dp.toPx()))
        drawCircle(Color.White, radius, tap.point, alpha, Stroke(2.dp.toPx()))
    }
}
