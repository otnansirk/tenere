package id.digitalsekuriti.tenere

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.*
import org.junit.Test

class TapScanTest {
    private fun box(x: Float, y: Float, width: Float = 200f, height: Float = 20f) =
        listOf(Offset(x, y), Offset(x + width, y), Offset(x + width, y + height), Offset(x, y + height))
    private fun aim(y: Float) = TextAim(Offset(100f, y), tapCorners(Offset(100f, y), 400f, 1000f), 0)
    private fun tracks(finding: Finding, y: Float, readings: Int) = (1..readings).fold(emptyList<TextTrack>()) { t, i ->
        t.follow(listOf(SeenCode(finding.value, finding.kind.name, box(0f, y)) to finding), i * 100L)
    }

    @Test fun theTappedAccountWinsOverItsNeighbours() {
        val kopi = Finding(FindingKind.ACCOUNT, "kopi")
        val teh = Finding(FindingKind.ACCOUNT, "teh")
        val lines = listOf(TextLine("IG @kopi", box(0f, 0f)), TextLine("IG @teh", box(0f, 60f)))
        val all = tracks(kopi, 0f, 2) + tracks(teh, 60f, 2)
        assertEquals(AimResult.Found(teh), aim(70f).update(lines, all, 200))
        assertEquals(AimResult.Found(kopi), aim(10f).update(lines, all, 200))
    }

    @Test fun otherTextIsOfferedAsItIs() {
        val lines = listOf(TextLine("Resi JX123", box(0f, 0f)))
        val aim = aim(10f)
        assertEquals(AimResult.Waiting, aim.update(lines, emptyList(), 100))
        assertEquals(AimResult.Waiting, aim.update(lines, emptyList(), 200))
        assertEquals(AimResult.Found(Finding(FindingKind.TEXT, "Resi JX123")), aim.update(lines, emptyList(), 800))
    }

    @Test fun anUncertainBankNumberIsNeverOfferedAsPlainText() {
        val lines = listOf(TextLine("BCA 1234567890", box(0f, 0f)))
        val unsure = tracks(Finding(FindingKind.BANK, "1234567890", bank = "BCA"), 0f, 2)
        val aim = aim(10f)
        listOf(100L, 1000L, 3000L).forEach { assertEquals(AimResult.Waiting, aim.update(lines, unsure, it)) }
        assertEquals(AimResult.Nothing, aim.update(lines, unsure, 5000))
    }

    @Test fun anEmptySpotGivesUp() {
        val far = listOf(TextLine("Kopi", box(0f, 0f)))
        val aim = aim(500f)
        assertEquals(AimResult.Waiting, aim.update(far, emptyList(), 1000))
        assertEquals(AimResult.Nothing, aim.update(far, emptyList(), 2600))
        assertNull(aim.box)
    }

    @Test fun aTapPicksTheCodeUnderIt() {
        fun track(key: String, x: Float) = BoxTrack(key, SeenCode(key, "QR Code", box(x, 0f, 100f, 100f)), 0, 0)
        val codes = listOf(track("a", 0f), track("b", 150f))
        assertEquals("b", CodeAim(Offset(200f, 50f), 0).pick(codes)?.key)
        assertEquals("a", CodeAim(Offset(110f, 50f), 0).pick(codes)?.key)
        assertNull(CodeAim(Offset(200f, 900f), 0).pick(codes))
    }

    @Test fun theTapStripStaysOnScreen() {
        assertEquals(0f, tapCorners(Offset(5f, 3f), 400f, 1000f)[0].y)
        assertEquals(1000f, tapCorners(Offset(5f, 990f), 400f, 1000f)[2].y)
    }

    @Test fun silencedCodesDoNotOpenByThemselves() {
        val lock = ScanLock()
        lock.update(setOf("a"), 0)
        lock.silence(setOf("a", "b"), 100)
        assertEquals(emptySet<String>(), lock.update(setOf("a", "b"), 800))
    }
}
