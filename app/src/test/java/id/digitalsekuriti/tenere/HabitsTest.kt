package id.digitalsekuriti.tenere

import org.junit.Assert.*
import org.junit.Test

class HabitsTest {
    private fun Habits.used(place: Place, times: Int) = (1..times).fold(this) { h, _ -> h.used(place) }
    private fun Habits.usesUntil(place: Place) = generateSequence(this) { it.used(place) }.indexOfFirst { it.start == place }

    @Test fun aNewUserStartsOnTextAndMovesAfterThreeUses() {
        assertEquals(Place.TEXT, Habits().start)
        assertEquals(3, Habits().usesUntil(Place.GPS))
    }

    @Test fun oneVisitElsewhereDoesNotMoveTheStart() {
        val gps = Habits().used(Place.GPS, 30)
        assertEquals(Place.GPS, gps.used(Place.DOCUMENTS).start)
        assertEquals(Place.GPS, gps.used(Place.DOCUMENTS, 2).used(Place.GPS).used(Place.TEXT).start)
    }

    @Test fun anOldHabitIsReplacedAfterAFewUses() {
        assertEquals(5, Habits().used(Place.GPS, 300).usesUntil(Place.CODE))
    }

    @Test fun takingTurnsDoesNotFlipTheStart() {
        var habits = Habits().used(Place.TEXT, 10)
        repeat(50) {
            habits = habits.used(Place.GPS).used(Place.TEXT)
            assertEquals(Place.TEXT, habits.start)
        }
    }

    @Test fun theScanTabRemembersItsOwnMode() {
        assertTrue(Habits().textFirst)
        assertFalse(Habits().used(Place.CODE, 3).textFirst)
        val gps = Habits().used(Place.CODE, 5).used(Place.GPS, 8)
        assertEquals(Place.GPS, gps.start)
        assertFalse(gps.textFirst)
    }
}
