package id.digitalsekuriti.tenere

import org.junit.Assert.*
import org.junit.Test

class FavoritesTest {
    private val office = GeoPoint(-6.2, 106.8)
    private val home = GeoPoint(-6.9, 107.6)

    @Test fun addRenameAndUniqueIds() {
        val list = emptyList<Favorite>().added("  My   office ", office, 5).added("Home", home, 5)
        assertEquals(listOf("Home", "My office"), list.map { it.name })
        assertEquals(2, list.map { it.id }.toSet().size)
        assertEquals(listOf("House", "My office"), list.renamed(list[0].id, "House").map { it.name })
        assertEquals("", cleanName("  \n "))
    }

    @Test fun findsPointWithinRounding() {
        val list = emptyList<Favorite>().added("Office", office, 1)
        assertEquals("Office", list.at(GeoPoint(-6.200001, 106.799999))?.name)
        assertNull(list.at(GeoPoint(-6.2001, 106.8)))
    }
}
