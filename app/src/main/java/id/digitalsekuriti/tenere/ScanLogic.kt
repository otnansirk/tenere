package id.digitalsekuriti.tenere

import java.net.URI

data class ScanItem(val value: String, val format: String, val time: Long)

const val MAX_HISTORY = 100

/** Newest item first; the same value is never stored twice. */
fun List<ScanItem>.withNew(item: ScanItem): List<ScanItem> =
    (listOf(item) + filterNot { it.value == item.value && it.format == item.format }).take(MAX_HISTORY)

/** A web link that may be opened. Other schemes (intent:, javascript:, tel:, etc.) are rejected. */
data class WebLink(val url: String, val host: String)

fun webLinkOrNull(text: String): WebLink? {
    val uri = runCatching { URI(text.trim()) }.getOrNull() ?: return null
    val scheme = uri.scheme?.lowercase()
    if (scheme != "http" && scheme != "https") return null
    // the real host, not the part before '@' that is often used to deceive
    val host = uri.host ?: return null
    return WebLink(scheme + uri.toString().substring(scheme.length), host)
}

/**
 * Decides when visible codes are ready to show. A code must be stable for [holdMs];
 * if another code has just appeared, it waits (at most [maxWaitMs]) so that
 * all of them show together. A reported code does not trigger a new result until
 * it has been out of view for more than [forgetMs].
 */
class ScanLock(
    private val holdMs: Long = 600,
    private val maxWaitMs: Long = 1500,
    private val forgetMs: Long = 1000,
) {
    private val firstSeen = mutableMapOf<String, Long>()
    private val reported = mutableMapOf<String, Long>() // id -> last seen

    /** Marks codes as already reported, so they stay quiet until they leave the view. */
    fun silence(ids: Set<String>, now: Long) = ids.forEach { reported[it] = now }

    /**
     * Call on every frame. Returns all codes that are ready, or empty if it is not time yet.
     * [confirmed] codes (read more than once) are included even before [holdMs] has passed.
     */
    fun update(
        visible: Set<String>,
        now: Long,
        enabled: Boolean = true,
        confirmed: Set<String> = emptySet(),
    ): Set<String> {
        firstSeen.keys.retainAll(visible)
        visible.forEach { firstSeen.getOrPut(it) { now } }
        reported.keys.filter { it in visible }.forEach { reported[it] = now }
        reported.values.removeAll { now - it > forgetMs }
        if (!enabled) return emptySet()

        val ready = visible.filterTo(mutableSetOf()) { now - firstSeen.getValue(it) >= holdMs }
        val unreported = ready.filter { it !in reported }
        if (unreported.isEmpty()) return emptySet()
        val waitedEnough = unreported.any { now - firstSeen.getValue(it) >= maxWaitMs }
        if (ready.size < visible.size && !waitedEnough) return emptySet()
        ready += visible.filter { it in confirmed }
        ready.forEach { reported[it] = now }
        return ready
    }
}
