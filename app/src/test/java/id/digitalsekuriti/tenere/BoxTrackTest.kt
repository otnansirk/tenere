package id.digitalsekuriti.tenere

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.*
import org.junit.Test

class BoxTrackTest {
    private val square = listOf(Offset(0f, 0f), Offset(10f, 0f), Offset(10f, 10f), Offset(0f, 10f))
    private val code = SeenCode("a", "QR Code", square)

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
        assertEquals(2, emptyList<BoxTrack>().merge(listOf(code, code), 0).map { it.key }.toSet().size)
    }

    @Test fun numbersAreStableAndOnlyUsedForSeveralCodes() {
        val other = code.copy(value = "0")
        val first = emptyList<BoxTrack>().merge(listOf(code), 0)
        assertTrue(numbersFor(first.visibleCodes().map { it.id }).isEmpty())
        val both = first.merge(listOf(other, code), 30)
        assertEquals(mapOf(code.id to 1, other.id to 2), numbersFor(both.visibleCodes().map { it.id }))
        val missed = both.merge(listOf(other), 60)
        assertEquals(both.visibleCodes().map { it.id }, missed.visibleCodes().map { it.id })
    }

    @Test fun identicalCodesAreListedOnce() {
        assertEquals(1, emptyList<BoxTrack>().merge(listOf(code, code), 0).visibleCodes().size)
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
