package id.digitalsekuriti.tenere

import org.junit.Assert.*
import org.junit.Test

class ScanLogicTest {
    @Test fun acceptsWebLinks() {
        assertEquals("example.com", webLinkOrNull(" https://example.com/a?b=1 ")?.host)
        assertEquals("http://example.com", webLinkOrNull("HTTP://example.com")?.url)
    }

    @Test fun showsRealHostForDeceptiveLink() {
        assertEquals("evil.test", webLinkOrNull("https://bank.co.id@evil.test/login")?.host)
    }

    @Test fun rejectsNonWebContent() {
        listOf("8991234567890", "", "javascript:alert(1)", "intent://x#Intent;end", "tel:123",
            "WIFI:S:home;P:secret;;", "https://", "hello world").forEach { assertNull(it, webLinkOrNull(it)) }
    }

    @Test fun historyMovesDuplicateToTopAndIsCapped() {
        val a = ScanItem("a", "QR Code", 1)
        val b = ScanItem("b", "QR Code", 2)
        val again = a.copy(time = 3)
        assertEquals(listOf(again, b), listOf(b, a).withNew(again))

        val many = (0..150).fold(emptyList<ScanItem>()) { l, i -> l.withNew(ScanItem("$i", "QR Code", i.toLong())) }
        assertEquals(MAX_HISTORY, many.size)
        assertEquals("150", many.first().value)
    }

    private val none = emptySet<String>()

    @Test fun lockReportsSingleCodeOnceUntilItLeaves() {
        val lock = ScanLock()
        assertEquals(none, lock.update(setOf("a"), 0))
        assertEquals(setOf("a"), lock.update(setOf("a"), 600))
        assertEquals(none, lock.update(setOf("a"), 2000))
        assertEquals(none, lock.update(none, 2100))
        assertEquals(none, lock.update(none, 3200))
        assertEquals(none, lock.update(setOf("a"), 3300))
        assertEquals(setOf("a"), lock.update(setOf("a"), 3900))
    }

    @Test fun lockWaitsForSecondCodeAndReportsBoth() {
        val lock = ScanLock()
        lock.update(setOf("a"), 0)
        lock.update(setOf("a", "b"), 400)
        assertEquals(none, lock.update(setOf("a", "b"), 700))
        assertEquals(setOf("a", "b"), lock.update(setOf("a", "b"), 1000))
        assertEquals(none, lock.update(setOf("a"), 1100)) // one disappeared: do not report again
    }

    @Test fun lockDoesNotWaitForeverForUnstableCode() {
        val lock = ScanLock()
        lock.update(setOf("a"), 0)
        assertEquals(none, lock.update(setOf("a", "x"), 500))
        assertEquals(none, lock.update(setOf("a", "y"), 1000))
        assertEquals(setOf("a"), lock.update(setOf("a", "z"), 1500))
    }

    @Test fun lockIsSilentWhilePaused() {
        val lock = ScanLock()
        lock.update(setOf("a"), 0)
        assertEquals(none, lock.update(setOf("a"), 700, enabled = false))
        assertEquals(setOf("a"), lock.update(setOf("a"), 800))
    }

    @Test fun codesReadMoreThanOnceJoinTheFirstResult() {
        val lock = ScanLock()
        lock.update(setOf("a"), 0)
        // "b" appears at the end of the wait: included if confirmed, and does not trigger a second result.
        lock.update(setOf("a", "b"), 1400)
        assertEquals(setOf("a", "b"), lock.update(setOf("a", "b"), 1500, confirmed = setOf("a", "b")))
        assertEquals(emptySet<String>(), lock.update(setOf("a", "b"), 2200, confirmed = setOf("a", "b")))
    }
}
