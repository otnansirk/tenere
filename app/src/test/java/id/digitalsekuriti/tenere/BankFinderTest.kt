package id.digitalsekuriti.tenere

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.*
import org.junit.Test

class BankFinderTest {
    private fun account(text: String, number: String, bank: String?, owner: String? = null) =
        assertEquals(text, listOf(Finding(FindingKind.BANK, number, bank = bank, owner = owner)), findInLine(text).map { it.second })
    private fun none(text: String) =
        assertTrue(text, findInLine(text).none { it.second.kind == FindingKind.BANK })
    private fun page(vararg texts: String) = findAll(texts.mapIndexed { i, text ->
        val y = i * 30f
        TextLine(text, listOf(Offset(0f, y), Offset(200f, y), Offset(200f, y + 20), Offset(0f, y + 20)))
    }).map { it.finding }

    @Test fun aBankNameOrAccountWordIsNeeded() {
        account("BCA 1234567890", "1234567890", "BCA")
        account("BCA: 123-456-7890", "1234567890", "BCA")
        account("BCA Syariah 0123456789", "0123456789", "BCA Syariah")
        account("Bank Mandiri 137 00 1234567 8", "137001234567" + "8", "Mandiri")
        account("BRI 0123-01-012345-50-1", "012301012345501", "BRI")
        account("No. Rek 1234567890", "1234567890", null)
        account("No. Rekening BNI : 1234567890 a.n. Kopi Senja", "1234567890", "BNI", "Kopi Senja")
        account("1234567890 (BCA) a/n Budi Santoso", "1234567890", "BCA", "Budi Santoso")
        account("Rek BCA 0812345678", "0812345678", "BCA")
        listOf("1234567890", "SN 8991234567890", "Order 2412260012345").forEach(::none)
    }

    @Test fun regionalAndSmallBanksAreNamed() {
        account("Bank Bali 010 02.02.12345-6", "0100202123456", "BPD Bali")
        account("BANK BPD BALI : 0100202123456", "0100202123456", "BPD Bali")
        account("BPD Bali No. Rek 0100202123456 a.n. Made Kopi", "0100202123456", "BPD Bali", "Made Kopi")
        account("Bank Jatim 0123456789", "0123456789", "Bank Jatim")
        account("Bank Sumsel Babel 1234567890", "1234567890", "Bank Sumsel Babel")
        account("Bank NTB Syariah 1234567890", "1234567890", "Bank NTB Syariah")
        account("BPR Lestari 1234567890", "1234567890", "BPR Lestari")
        account("Bank Kopi Senja no rek 1234567890", "1234567890", "Bank Kopi Senja")
        account("Bank Mandiri 1370012345678", "1370012345678", "Mandiri")
        account("Bank Transfer BCA 1234567890", "1234567890", "BCA")
        assertEquals("BPD Bali", page("Bank Bali", "0100202123456").single().bank)
        none("Bank Transfer 1234567890")
    }

    @Test fun otherNumbersNearABankNameAreNotAccounts() {
        listOf(
            "BCA 1500888", "Promo BCA 24-12-2026", "BCA 08.00 - 22.00", "BCA Rp 1.500.000.000", "BCA Rp 1500000000",
            "BCA 1.500.000.000", "BCA 4111 1111 1111 1111", "BCA WA 0812-3456-7890",
        ).forEach(::none)
    }

    @Test fun severalAccountsKeepTheirOwnBank() {
        val found = findInLine("BCA 1234567890 / BRI 012301012345501").map { it.second }
        assertEquals(listOf("BCA" to "1234567890", "BRI" to "012301012345501"), found.map { it.bank to it.value })
        val phone = findInLine("BCA 1234567890 WA 081234567890").map { it.second }
        assertEquals(listOf(FindingKind.BANK, FindingKind.PHONE), phone.map { it.kind })
    }

    @Test fun nearbyLinesNameTheBankAndTheOwner() {
        assertEquals(
            listOf(Finding(FindingKind.BANK, "1234567890", bank = "BCA", owner = "Kopi Senja")),
            page("Bank BCA", "1234567890", "a.n. Kopi Senja"),
        )
        assertEquals(
            listOf("BCA" to "1234567890", "BRI" to "012301012345501"),
            page("BCA", "1234567890", "BRI", "012301012345501").map { it.bank to it.value },
        )
        assertEquals(emptyList<Finding>(), page("Kopi Senja", "1234567890"))
    }

    @Test fun walletNumbersStayPhones() {
        val f = findInLine("DANA 081234567890").single().second
        assertEquals(FindingKind.PHONE to "DANA", f.kind to f.subtitle)
        assertEquals("Phone", findInLine("081234567890").single().second.subtitle)
    }

    @Test fun anAccountNeedsThreeEqualReadings() {
        val f = Finding(FindingKind.BANK, "1234567890", bank = "BCA")
        val seen = listOf(SeenCode(f.value, "BANK", listOf(Offset(0f, 0f), Offset(100f, 0f), Offset(100f, 20f), Offset(0f, 20f))) to f)
        var tracks = emptyList<TextTrack>().follow(seen, 0).follow(seen, 100)
        assertNull(tracks.single().sure)
        tracks = tracks.follow(seen.map { it.first to f.copy(bank = null) }, 200)
        assertEquals("BCA · 1234567890", tracks.single().sure?.title)
    }

    /** The holder's name is on another line and is misread half of the time. */
    @Test fun theNameUnderAButtonDoesNotKeepChanging() {
        val random = java.util.Random(3)
        val corners = listOf(Offset(0f, 0f), Offset(100f, 0f), Offset(100f, 20f), Offset(0f, 20f))
        var tracks = emptyList<TextTrack>()
        var chips = emptyList<Chip>()
        var changes = 0
        for (frame in 0 until 300) {
            val owner = when (random.nextInt(6)) { 0 -> null; 1 -> "Made Kopl"; 2 -> "Made Kop"; else -> "Made Kopi" }
            val f = Finding(FindingKind.BANK, "1234567890", bank = "BPD Bali", owner = owner)
            tracks = tracks.follow(listOf(SeenCode(f.value, "BANK", corners) to f), frame * 100L)
            val before = chips.firstOrNull()?.finding?.subtitle
            chips = chips.updated(tracks.mapNotNull { it.sure }, frame * 100L, tracks)
            if (before != null && chips.first().finding.subtitle != before) changes++
        }
        assertEquals("Made Kopi", chips.single().finding.owner)
        assertTrue("changed $changes times in 300 readings", changes <= 2)
    }

    @Test fun repeatedNumbersWithDifferentNamesDoNotAlternate() {
        fun f(owner: String) = Finding(FindingKind.BANK, "1234567890", bank = "BCA", owner = owner)
        val first = emptyList<Chip>().updated(listOf(f("Made"), f("Budi")), 0)
        val swapped = first.updated(listOf(f("Budi"), f("Made")), 100)
        assertEquals(first.single().finding, swapped.single().finding)
        assertEquals(first.single().finding, swapped.updated(listOf(f("Made"), f("Budi")), 200).single().finding)
    }

    @Test fun aNameSurvivesWhenTheTextIsLostAndFoundAgain() {
        fun f(owner: String) = listOf(Finding(FindingKind.BANK, "1234567890", bank = "BCA", owner = owner))
        var chips = emptyList<Chip>()
        repeat(20) { chips = chips.updated(f("Made Kopi"), it * 100L) }
        // A new track starts counting from zero and may settle on a misread name first.
        repeat(10) { chips = chips.updated(f("Made Kopl"), 3000L + it * 100L) }
        assertEquals("Made Kopi", chips.single().finding.owner)
        repeat(20) { chips = chips.updated(f("Budi"), 5000L + it * 100L) }
        repeat(20) { chips = chips.updated(f("Budi"), 7000L + it * 100L) }
        assertEquals("Budi", chips.single().finding.owner)
    }

    @Test fun aNameThatWrapsIsJoined() {
        fun owner(vararg texts: String) = findAll(texts.mapIndexed { i, text ->
            val y = i * 26f
            val width = text.length * 10f
            TextLine(text, listOf(Offset(0f, y), Offset(width, y), Offset(width, y + 20), Offset(0f, y + 20)))
        }).map { it.finding }.single { it.kind == FindingKind.BANK }.owner

        assertEquals("I Made Agus Kopi Senja", owner("BCA 1234567890", "a.n. I Made Agus", "Kopi Senja"))
        assertEquals("PT MAJU JAYA SEJAHTERA", owner("BCA", "1234567890", "a/n PT MAJU JAYA", "SEJAHTERA"))
        assertEquals("I Made Agus Putra", owner("BCA 1234567890 a.n. I Made Agus", "Putra"))
        // Lines that are something else stay out of the name.
        listOf("Terima kasih", "BRI", "WA 081234567890", "KOPI SENJA", "Cabang Denpasar", "Kopi enak dari kebun sendiri").forEach {
            assertEquals(it, "I Made Agus", owner("BCA 1234567890", "a.n. I Made Agus", it))
        }
        assertEquals("I Made Agus", owner("BCA 1234567890", "a.n. I Made Agus (Bali)", "Senja"))
    }
}
