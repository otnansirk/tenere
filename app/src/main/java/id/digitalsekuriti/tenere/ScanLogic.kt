package id.digitalsekuriti.tenere

import java.net.URI

data class ScanItem(val value: String, val format: String, val time: Long)

const val MAX_HISTORY = 100

/** Item terbaru di atas; nilai yang sama tidak disimpan dua kali. */
fun List<ScanItem>.withNew(item: ScanItem): List<ScanItem> =
    (listOf(item) + filterNot { it.value == item.value && it.format == item.format }).take(MAX_HISTORY)

/** Link web yang boleh dibuka. Skema lain (intent:, javascript:, tel:, dst.) ditolak. */
data class WebLink(val url: String, val host: String)

fun webLinkOrNull(text: String): WebLink? {
    val uri = runCatching { URI(text.trim()) }.getOrNull() ?: return null
    val scheme = uri.scheme?.lowercase()
    if (scheme != "http" && scheme != "https") return null
    // host asli, bukan bagian sebelum '@' yang sering dipakai untuk menipu
    val host = uri.host ?: return null
    return WebLink(scheme + uri.toString().substring(scheme.length), host)
}

/**
 * Menentukan kapan kode yang terlihat siap ditampilkan. Kode harus stabil selama [holdMs];
 * kalau ada kode lain yang baru muncul, ditunggu dulu (paling lama [maxWaitMs]) supaya
 * semuanya tampil bersama. Kode yang sudah dilaporkan tidak memicu hasil lagi sebelum
 * hilang dari kamera lebih dari [forgetMs].
 */
class ScanLock(
    private val holdMs: Long = 600,
    private val maxWaitMs: Long = 1500,
    private val forgetMs: Long = 1000,
) {
    private val firstSeen = mutableMapOf<String, Long>()
    private val reported = mutableMapOf<String, Long>() // id -> terakhir terlihat

    /**
     * Panggil tiap frame. Mengembalikan semua kode yang siap, atau kosong bila belum waktunya.
     * Kode [confirmed] (sudah terbaca lebih dari sekali) ikut dibawa walau belum genap [holdMs].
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
