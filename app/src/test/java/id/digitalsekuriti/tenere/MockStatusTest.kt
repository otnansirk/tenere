package id.digitalsekuriti.tenere

import org.junit.Assert.*
import org.junit.Test

class MockStatusTest {
    @Test fun onOnlyWhenEverySourceIsConfirmed() {
        assertEquals(MockStatus.ON, mockStatus(true, PlayState.CONFIRMED, 0))
        assertEquals(MockStatus.ON, mockStatus(true, PlayState.NOT_INSTALLED, 0))
        assertEquals(MockStatus.STARTING, mockStatus(true, PlayState.WAITING, 500))
        assertEquals(MockStatus.STARTING, mockStatus(false, PlayState.CONFIRMED, 500))
    }

    @Test fun neverStaysOnStartingForever() {
        assertEquals(MockStatus.UNCONFIRMED, mockStatus(true, PlayState.WAITING, 10_000))
        assertEquals(MockStatus.UNCONFIRMED, mockStatus(false, PlayState.CONFIRMED, 60_000))
        assertEquals(MockStatus.NEEDS_PERMISSION, mockStatus(true, PlayState.NO_PERMISSION, 0))
    }

    @Test fun readBackMustBeMockAndNearTheTarget() {
        val target = GeoPoint(-6.2, 106.8)
        val near = GeoPoint(-6.2005, 106.8) // sekitar 55 m
        assertTrue(matches(target, true, target, 0))
        assertFalse(matches(target, false, target, 0))
        assertFalse(matches(near, true, target, 0))
        assertTrue(matches(near, true, target, 40))
    }
}
