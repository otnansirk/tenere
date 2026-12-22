package id.digitalsekuriti.tenere

import org.junit.Assert.*
import org.junit.Test

class TripTest {
    // Ke utara lalu ke timur, masing-masing sekitar 1112 m
    private val route = Route(listOf(GeoPoint(0.0, 0.0), GeoPoint(0.01, 0.0), GeoPoint(0.01, 0.01)))
    private val half = route.length / 2

    @Test fun lengthPositionAndBearing() {
        assertEquals(2224.0, route.length, 2.0)
        assertEquals(0.005, route.at(half / 2).first.lat, 1e-6)
        assertEquals(0f, route.at(half / 2).second, 0.1f)
        assertEquals(90f, route.at(half * 1.5).second, 0.1f)
        assertEquals(route.points.last(), route.at(1e9).first)
        assertEquals(90f, route.at(1e9).second, 0.1f)
        assertEquals(route.points.first(), route.at(-5.0).first)
    }

    @Test fun duplicatePointsAreHarmless() {
        val p = GeoPoint(0.0, 0.0)
        val q = GeoPoint(0.0, 0.01)
        val r = Route(listOf(p, p, q, q))
        listOf(0.0, 500.0, r.length).forEach { d -> assertFalse(r.at(d).first.lng.isNaN()) }
        assertEquals(90f, r.at(r.length).second, 0.1f)
    }

    @Test fun movesAtSpeedAndStopsAtDestination() {
        val trip = Trip(route, speedKmh = 36, backAndForth = false)
        assertEquals(100.0, trip.advance(10.0).traveled, 1e-6)
        val end = trip.advance(1e6)
        assertTrue(end.arrived)
        assertFalse(end.moving)
        assertSame(end, end.advance(10.0))
        val paused = trip.copy(paused = true)
        assertSame(paused, paused.advance(10.0))
    }

    @Test fun backAndForthTurnsAround() {
        val trip = Trip(route, speedKmh = 36, backAndForth = true, traveled = route.length - 50)
        val back = trip.advance(10.0)
        assertFalse(back.forward)
        assertEquals(route.length - 50, back.traveled, 1e-6)
        assertEquals(270f, back.bearing, 0.1f)
        val again = back.copy(traveled = 30.0).advance(10.0)
        assertTrue(again.forward)
        assertEquals(70.0, again.traveled, 1e-6)
        assertFalse(trip.advance(1e6).arrived)
    }

    @Test fun formatting() {
        assertEquals("850 m", formatDistance(850.4))
        assertEquals("10.7 km", formatDistance(10693.0))
        assertEquals("16 min", formatDuration(10693.0, 40))
        assertEquals("2 h 8 min", formatDuration(10693.0, 5))
    }
}
