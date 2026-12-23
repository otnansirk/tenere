package id.digitalsekuriti.tenere

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.*
import org.junit.Test

class BoxTrackTest {
    private val square = listOf(Offset(0f, 0f), Offset(10f, 0f), Offset(10f, 10f), Offset(0f, 10f))
    private val code = SeenCode("a", "QR Code", square)
    private fun SeenCode.at(x: Float) = copy(corners = square.map { it + Offset(x, 0f) })

    @Test fun missedFramesKeepBoxThenFadeThenRemove() {
        val start = emptyList<BoxTrack>().merge(listOf(code), 0)
        assertTrue(start.merge(emptyList(), 200).single().visible)
        assertFalse(start.merge(emptyList(), 500).single().visible)
        assertTrue(start.merge(emptyList(), 700).isEmpty())
        assertTrue(start.merge(emptyList(), 500).merge(listOf(code), 550).single().visible)
    }

    @Test fun rotatedCornerOrderIsAligned() {
        val start = emptyList<BoxTrack>().merge(listOf(code), 0)
        val rotated = code.copy(corners = square.drop(2) + square.take(2))
        assertEquals(square, start.merge(listOf(rotated), 30).single().code.corners)
    }

    @Test fun identicalCodesGetSeparateBoxes() {
        assertEquals(2, emptyList<BoxTrack>().merge(listOf(code, code.at(50f)), 0).map { it.key }.toSet().size)
    }

    @Test fun oneCodeReportedTwiceGetsOneBox() {
        assertEquals(1, emptyList<BoxTrack>().merge(listOf(code, code.at(1f)), 0).size)
    }

    @Test fun identicalCodesGetTheirOwnNumbersAndKeepTheirPlaces() {
        val start = emptyList<BoxTrack>().merge(listOf(code, code.at(50f)), 0)
        assertEquals(listOf(1, 2), numbersFor(start.inOrder().map { it.key }).values.toList())
        fun places(list: List<BoxTrack>) = list.associate { it.key to it.code.corners[0].x }
        assertEquals(places(start), places(start.merge(listOf(code.at(50f), code), 30)))
        // A code missed for one frame keeps its place and is not taken over by its twin.
        assertEquals(places(start), places(start.merge(listOf(code.at(50f)), 30)))
    }

    @Test fun numbersAreStableAndOnlyUsedForSeveralCodes() {
        val other = code.copy(value = "0")
        val first = emptyList<BoxTrack>().merge(listOf(code), 0)
        assertTrue(numbersFor(first.inOrder().map { it.key }).isEmpty())
        val both = first.merge(listOf(other, code), 30)
        assertEquals(mapOf("${code.id}|1" to 1, "${other.id}|1" to 2), numbersFor(both.inOrder().map { it.key }))
        val missed = both.merge(listOf(other), 60)
        assertEquals(both.inOrder().map { it.key }, missed.inOrder().map { it.key })
    }

    @Test
    fun frameFollowsTheOldestVisibleCode() {
        val square = homeCorners(100f, 100f)
        fun track(key: String, first: Long, visible: Boolean = true) =
            BoxTrack(key, SeenCode(key, "QR Code", square), first, first, visible)
        assertEquals("b", listOf(track("a", 5), track("b", 2)).lead()?.key)
        assertEquals("a", listOf(track("a", 5), track("b", 2, visible = false)).lead()?.key)
        assertEquals(null, listOf(track("b", 2, visible = false)).lead())
    }

    @Test
    fun outsetGrowsEverySideAndSurvivesFlatBarcodes() {
        val box = listOf(Offset(10f, 10f), Offset(30f, 10f), Offset(30f, 20f), Offset(10f, 20f))
        assertEquals(listOf(Offset(5f, 5f), Offset(35f, 5f), Offset(35f, 25f), Offset(5f, 25f)), box.outset(5f))
        val flat = listOf(Offset(0f, 0f), Offset(9f, 0f), Offset(9f, 0f), Offset(0f, 0f))
        assertTrue(flat.outset(5f).all { it.x.isFinite() && it.y.isFinite() })
    }
}
