package id.digitalsekuriti.doboosgps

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
}
