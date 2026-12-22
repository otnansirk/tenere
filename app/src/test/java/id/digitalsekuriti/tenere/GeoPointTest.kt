package id.digitalsekuriti.tenere

import org.junit.Assert.*
import org.junit.Test
import java.util.Locale

class GeoPointTest {
    private val jakarta = GeoPoint(-6.2, 106.8)

    @Test fun parsesCommonFormats() {
        listOf(
            "-6.2, 106.8", "-6.2 106.8", "(-6.2,106.8)", "geo:-6.2,106.8?z=15",
            "https://www.google.com/maps/@-6.2,106.8,15z", "https://maps.google.com/?q=-6.2,106.8",
            "https://www.google.com/maps/search/?api=1&query=-6.2%2C106.8",
        ).forEach { assertEquals(it, jakarta, parsePoint(it)) }
    }

    @Test fun rejectsInvalid() {
        listOf("", "Jakarta", "91, 0", "0, 181", "12", "Jl. Sudirman 10, 12190").forEach { assertNull(it, parsePoint(it)) }
    }

    @Test fun textRoundTripIgnoresPhoneLocale() {
        val old = Locale.getDefault()
        try {
            Locale.setDefault(Locale("id", "ID"))
            assertEquals("-6.200000, 106.800000", jakarta.toString())
            assertEquals(jakarta, parsePoint(jakarta.toString()))
        } finally {
            Locale.setDefault(old)
        }
    }
}
