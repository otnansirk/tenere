package id.digitalsekuriti.tenere

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.*
import org.junit.Test

class TextFinderTest {
    private fun one(text: String): Finding = findInLine(text).map { it.second }.also { assertEquals(text, 1, it.size) }.single()
    private fun none(text: String) = assertEquals(text, emptyList<Finding>(), findInLine(text).map { it.second })
    private fun account(text: String, name: String, vararg socials: Social) {
        val f = one(text)
        assertEquals(text, FindingKind.ACCOUNT to name, f.kind to f.value)
        assertEquals(text, socials.toList(), f.socials)
    }

    @Test fun hintWordsChooseTheNetwork() {
        account("IG: @kopi_senja", "kopi_senja", Social.INSTAGRAM)
        account("ig : kopi_senja", "kopi_senja", Social.INSTAGRAM)
        account("IG kopi.senja", "kopi.senja", Social.INSTAGRAM)
        account("Tik Tok @kopisenja", "kopisenja", Social.TIKTOK)
        account("threats @kopisenja", "kopisenja", Social.THREADS)
        account("X: @kopisenja", "kopisenja", Social.X)
        account("YT = kopisenja", "kopisenja", Social.YOUTUBE)
        account("IG & TikTok: @kopisenja", "kopisenja", Social.INSTAGRAM, Social.TIKTOK)
        account("@kopisenja (Instagram)", "kopisenja", Social.INSTAGRAM)
        account("@kopisenja", "kopisenja")
    }

    @Test fun facebookPageNamesKeepTheirSpaces() {
        account("FB: Kopi Senja Jogja", "Kopi Senja Jogja", Social.FACEBOOK)
        val both = findInLine("Fb: Kopi Senja IG: @kopi_senja").map { it.second }
        assertEquals(listOf("Kopi Senja", "kopi_senja"), both.map { it.value })
        assertEquals(listOf(listOf(Social.FACEBOOK), listOf(Social.INSTAGRAM)), both.map { it.socials })
    }

    @Test fun ordinaryTextIsIgnored() {
        listOf(
            "KOPI SENJA", "Buka 08.00 - 22.00", "Es kopi susu Rp18.000", "TikTok Shop", "Follow IG kami", "2 x 500 ml",
            "Exp 12-02-2027", "SN 8991234567890", "Diskon 50% s/d 31/12/2026", "Jl. Kaliurang KM 5,5 No. 12", "IG", "WA",
            "No. Rek 1234567890", "Aqua 600ml x 24",
        ).forEach(::none)
    }

    @Test fun phonesNeedARealPrefix() {
        assertEquals(Finding(FindingKind.PHONE, "081234567890", whatsapp = true), one("WA 0812-3456-7890"))
        assertEquals("081234567890", one("+62 812 3456 7890").value)
        assertEquals("081234567890", one("wa.me/6281234567890").value)
        assertEquals("0274512345", one("Telp (0274) 512345".replace("(", "").replace(")", "")).value)
        assertEquals("+6591234567", one("+65 9123 4567").value)
        assertEquals("https://wa.me/6281234567890", whatsAppUrl("081234567890"))
        assertEquals("https://wa.me/6591234567", whatsAppUrl("+6591234567"))
        assertEquals("0812-3456-7890", one("0812 3456 7890").title)
    }

    @Test fun linksAndEmails() {
        account("instagram.com/kopi_senja", "kopi_senja", Social.INSTAGRAM)
        account("https://www.tiktok.com/@kopisenja", "kopisenja", Social.TIKTOK)
        assertEquals(FindingKind.EMAIL to "halo@kopisenja.co.id", one("Email: halo@kopisenja.co.id").let { it.kind to it.value })
        assertEquals(FindingKind.WEBSITE to "www.kopisenja.com", one("www.kopisenja.com").let { it.kind to it.value })
        assertEquals(FindingKind.WEBSITE, one("instagram.com/p/Cabc123").kind)
    }

    @Test fun urlsAreBuiltSafely() {
        val encode = { s: String -> java.net.URLEncoder.encode(s, "UTF-8") }
        assertEquals("https://www.instagram.com/kopi_senja", Social.INSTAGRAM.url("@kopi_senja ", encode))
        assertEquals("https://www.tiktok.com/@kopisenja", Social.TIKTOK.url("kopi senja", encode))
        assertEquals("https://www.facebook.com/search/top?q=Kopi+Senja", Social.FACEBOOK.url("Kopi Senja", encode))
        assertEquals("https://x.com/a%2F..%3Fb", Social.X.url("a/..?b", encode))
    }

    @Test fun hintOnANearbyLineIsUsedButNotAFarOne() {
        fun line(text: String, y: Float) =
            TextLine(text, listOf(Offset(0f, y), Offset(100f, y), Offset(100f, y + 20), Offset(0f, y + 20)))
        assertEquals(listOf(Social.INSTAGRAM), findAll(listOf(line("Instagram", 0f), line("@kopi", 30f))).single().finding.socials)
        assertEquals(emptyList<Social>(), findAll(listOf(line("Instagram", 0f), line("@kopi", 900f))).single().finding.socials)
        assertTrue(findAll(listOf(line("WhatsApp", 0f), line("081234567890", 30f))).single().finding.whatsapp)
    }

    @Test fun chipsStayInPlaceAndNeverExceedThree() {
        fun f(name: String) = Finding(FindingKind.ACCOUNT, name)
        val start = emptyList<Chip>().updated(listOf(f("a"), f("b")), 0)
        assertEquals(listOf("a", "b"), start.updated(listOf(f("b"), f("a")), 100).map { it.finding.value })
        assertEquals(listOf("a", "b"), start.updated(emptyList(), 3000).map { it.finding.value })
        assertTrue(start.updated(emptyList(), 5000).isEmpty())
        val moved = start.updated(listOf(f("b"), f("c"), f("d")), 100)
        assertEquals(listOf("b", "c", "d"), moved.map { it.finding.value })
        assertEquals(3, moved.updated(listOf(f("b"), f("c"), f("d"), f("e")), 200).size)
    }

    private fun seen(name: String, y: Float = 0f) = Finding(FindingKind.ACCOUNT, name).let {
        SeenCode(name, it.kind.name, listOf(Offset(0f, y), Offset(100f, y), Offset(100f, y + 20), Offset(0f, y + 20))) to it
    }

    @Test fun aMisreadLetterKeepsTheSameBoxAndTheUsualReading() {
        val first = emptyList<TextTrack>().follow(listOf(seen("kopi")), 0)
        assertNull(first.single().sure)
        val twice = first.follow(listOf(seen("kopi", 5f)), 150)
        assertEquals("kopi", twice.single().sure?.value)
        val misread = twice.follow(listOf(seen("kop1", 8f)), 300)
        assertEquals(first.single().box.key, misread.single().box.key)
        assertEquals("kopi", misread.single().sure?.value)
        val back = misread.follow(listOf(seen("kopi", 8f)), 450).single()
        assertEquals("kopi", back.sure?.value)
    }

    @Test fun nearbyTextsKeepTheirOwnBoxes() {
        val start = emptyList<TextTrack>().follow(listOf(seen("a", 0f), seen("b", 30f)), 0)
        val moved = start.follow(listOf(seen("b", 60f), seen("a", 30f)), 150)
        assertEquals(start.map { it.box.key }.toSet(), moved.map { it.box.key }.toSet())
        assertEquals(setOf("a", "b"), moved.mapNotNull { it.sure?.value }.toSet())
        assertFalse(moved.follow(emptyList(), 150 + TEXT_HOLD_MS + 1).any { it.box.visible })
        assertTrue(moved.follow(emptyList(), 2000).isEmpty())
    }

    @Test fun aCorrectedReadingReplacesItsButtonInPlace() {
        var tracks = emptyList<TextTrack>()
        var chips = emptyList<Chip>()
        listOf("kop1", "kop1", "kopi", "kopi", "kopi", "kopi").forEachIndexed { i, name ->
            tracks = tracks.follow(listOf(seen(name), seen("teh", 60f)), i * 100L)
            chips = chips.updated(tracks.mapNotNull { it.sure }, i * 100L, tracks)
        }
        assertEquals(setOf("kopi", "teh"), chips.map { it.finding.value }.toSet())
        assertEquals(2, chips.size)
    }

    /** A still camera in front of eight accounts: some readings are missing, cut off or misspelled. */
    @Test fun unsteadyReadingsDoNotMakeBoxesBlink() {
        val random = java.util.Random(7)
        var tracks = emptyList<TextTrack>()
        var chips = emptyList<Chip>()
        var shown = emptySet<String>()
        var changes = 0
        for (frame in 0 until 300) {
            val now = frame * 150L
            val read = (0 until 8).filter { random.nextFloat() > 0.3f }.map { n ->
                val name = "akun_$n" + if (random.nextFloat() < 0.15f) "x${random.nextInt(5)}" else ""
                seen(name, n * 30f + random.nextInt(4))
            }
            tracks = tracks.follow(read, now)
            chips = chips.updated(tracks.filter { it.box.visible }.mapNotNull { it.sure }, now, tracks)
            val boxes = tracks.boxesFor(chips).filter { it.visible }.map { it.key }.toSet()
            if (frame > 5 && boxes != shown) changes++
            shown = boxes
        }
        assertEquals(3, shown.size)
        assertTrue("changed $changes times in 300 readings", changes <= 3)
    }

    @Test fun repeatedTextGetsOneBoxThatStaysPut() {
        val lines = listOf(seen("kopi", 0f), seen("kopi", 60f), seen("teh", 120f))
        var tracks = emptyList<TextTrack>().follow(lines, 0).follow(lines, 100)
        val chips = emptyList<Chip>().updated(tracks.mapNotNull { it.sure }, 100, tracks)
        val first = tracks.boxesFor(chips).map { it.key }.toSet()
        assertEquals(2, first.size)
        tracks = tracks.follow(lines.reversed(), 200)
        assertEquals(first, tracks.boxesFor(chips).map { it.key }.toSet())
    }

    @Test fun aPauseDoesNotAgeTheBoxes() {
        val clock = ReadingClock()
        assertEquals(0L, clock.tick(5000))
        assertEquals(100L, clock.tick(5100))
        assertEquals(400L, clock.tick(65100))
    }
}
