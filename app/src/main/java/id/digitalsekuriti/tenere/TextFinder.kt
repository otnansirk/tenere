package id.digitalsekuriti.tenere

import android.net.Uri
import androidx.compose.ui.geometry.Offset

/** Media sosial yang didukung; [hints] adalah kata petunjuk yang biasa ditulis di dekat nama akun. */
enum class Social(val label: String, private val base: String, vararg val hints: String) {
    INSTAGRAM("Instagram", "https://www.instagram.com/", "instagram", "insta", "ig"),
    TIKTOK("TikTok", "https://www.tiktok.com/@", "tiktok", "tik tok", "tt"),
    FACEBOOK("Facebook", "https://www.facebook.com/", "facebook", "fb"),
    THREADS("Threads", "https://www.threads.net/@", "threads", "thread", "threats", "threat"),
    X("X", "https://x.com/", "twitter", "x"),
    YOUTUBE("YouTube", "https://www.youtube.com/@", "youtube", "yt"),
    TELEGRAM("Telegram", "https://t.me/", "telegram", "tele", "tg");

    /** Di Facebook orang sering menulis nama halaman, bukan nama akun, jadi yang berspasi dicari. */
    fun url(name: String, encode: (String) -> String = Uri::encode): String {
        val clean = name.trim().removePrefix("@")
        return if (this == FACEBOOK && ' ' in clean) "https://www.facebook.com/search/top?q=" + encode(clean)
        else base + encode(clean.filterNot { it.isWhitespace() })
    }
}

enum class FindingKind { ACCOUNT, PHONE, EMAIL, WEBSITE }

/** Teks yang bisa ditindaklanjuti. [socials] berurutan dari petunjuk yang paling dekat. */
data class Finding(
    val kind: FindingKind,
    val value: String,
    val socials: List<Social> = emptyList(),
    val whatsapp: Boolean = false,
) {
    val id: String get() = "$kind|${value.lowercase()}"
    val title: String
        get() = when (kind) {
            FindingKind.ACCOUNT -> if (' ' in value) value else "@$value"
            FindingKind.PHONE -> if (value.startsWith("+")) value else value.chunked(4).joinToString("-")
            else -> value
        }
    val subtitle: String
        get() = when (kind) {
            FindingKind.ACCOUNT -> socials.joinToString(", ") { it.label }.ifEmpty { "Account" }
            FindingKind.PHONE -> if (whatsapp) "WhatsApp" else "Phone"
            FindingKind.EMAIL -> "Email"
            FindingKind.WEBSITE -> "Website"
        }
}

/** Satu baris hasil pembacaan kamera; [corners] mulai dari kiri atas teks, searah jarum jam. */
data class TextLine(val text: String, val corners: List<Offset>) {
    val center: Offset get() = corners.fold(Offset.Zero) { sum, c -> sum + c } / corners.size.toFloat()
    val height: Float get() = (corners[3] - corners[0]).getDistance()
}

data class LineFinding(val line: Int, val range: IntRange, val finding: Finding)

// Regex Android (ICU) membaca "[:" ... ":]" sebagai kelas POSIX dan bisa crash, padahal di JVM lolos.
// Jadi jangan memulai kelas karakter dengan titik dua.
private const val BEFORE = """(?<![A-Za-z0-9@_.])"""
private const val NAME = """[A-Za-z0-9_](?:[A-Za-z0-9_.]{0,28}[A-Za-z0-9_])"""
private val I = RegexOption.IGNORE_CASE

private val Words = Social.entries.flatMap { s -> s.hints.map { it to s } }.toMap()
private val WordPattern = Words.keys.sortedByDescending { it.length }.joinToString("|")
private val Hint = Regex("$BEFORE($WordPattern)(?![A-Za-z0-9_])", I)
private val WhatsApp = Regex("$BEFORE(?:whats ?app|wa)(?![A-Za-z0-9_])", I)

private val Email = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(?:\.[A-Za-z0-9-]+)*\.[A-Za-z]{2,}""")
private val WaLink = Regex("""$BEFORE(?:https?://)?wa\.me/\+?(\d{8,15})""", I)
private val SocialLink = Regex(
    """$BEFORE(?:https?://)?(?:www\.|m\.)?(instagram\.com|tiktok\.com|facebook\.com|fb\.com|threads\.net|threads\.com|x\.com|twitter\.com|youtube\.com|t\.me)/@?($NAME)(?![/?=])""", I,
)
private val LinkHosts = mapOf(
    "instagram.com" to Social.INSTAGRAM, "tiktok.com" to Social.TIKTOK, "facebook.com" to Social.FACEBOOK,
    "fb.com" to Social.FACEBOOK, "threads.net" to Social.THREADS, "threads.com" to Social.THREADS,
    "x.com" to Social.X, "twitter.com" to Social.X, "youtube.com" to Social.YOUTUBE, "t.me" to Social.TELEGRAM,
)
private val NotAccounts = setOf("p", "reel", "reels", "watch", "share", "groups", "profile.php", "hashtag", "shorts", "channel", "explore")
private val FacebookName = Regex("""$BEFORE(?:facebook|fb)\s*(?::|=)\s*([^|/,:@]{3,40})""", I)
private val HintedName = Regex("""$BEFORE($WordPattern)(\s*(?::|=)\s*|\s+)($NAME)(?![A-Za-z0-9_@])""", I)
private val AtName = Regex("""(?<![A-Za-z0-9_.])@ ?($NAME)""")
private val Website = Regex(
    """$BEFORE(?:https?://)?(?:[a-z0-9-]{2,}\.)+(?:com|id|net|org|co|io|me|shop|store|app|dev|xyz|info|biz|link|online|site|ly)(?![A-Za-z0-9])(?:/[^\s|]*)?""", I,
)
private val Phone = Regex("""(?<![A-Za-z0-9.,])(?:\+ ?\d|0|62(?=[ -]?8))[\d ().-]{6,18}\d(?![A-Za-z0-9])""")

private fun hintsIn(text: String): List<Social> = Hint.findAll(text).mapNotNull { m ->
    val word = m.groupValues[1].lowercase()
    // "x" terlalu umum (misalnya "2 x 500 ml"), jadi hanya dihitung kalau diikuti titik dua atau berdiri sendiri.
    val counts = word != "x" || text.trim().length == 1 || text.substring(m.range.last + 1).trimStart().startsWith(":")
    Words[word]?.takeIf { counts }
}.distinct().toList()

/** Nomor yang masuk akal sebagai telepon, dalam bentuk 08xx atau +kode negara. Lainnya null. */
fun phoneOrNull(raw: String): String? {
    val digits = raw.filter { it.isDigit() }
    val international = raw.trimStart().startsWith("+")
    if (international && !digits.startsWith("62")) return if (digits.length in 8..15) "+$digits" else null
    val local = if (digits.startsWith("62")) "0" + digits.drop(2) else digits
    return when {
        local.startsWith("08") -> local.takeIf { it.length in 10..13 }
        local.length > 1 && local[0] == '0' && local[1] in '2'..'7' -> local.takeIf { it.length in 9..12 }
        else -> null
    }
}

/** Alamat WhatsApp memakai kode negara tanpa tanda tambah. */
fun whatsAppUrl(phone: String): String {
    val digits = phone.filter { it.isDigit() }
    return "https://wa.me/" + if (digits.startsWith("0")) "62" + digits.drop(1) else digits
}

/** Cari dalam satu baris. Petunjuk di antara temuan sebelumnya dan temuan ini paling diutamakan. */
fun findInLine(line: String): List<Pair<IntRange, Finding>> {
    val found = mutableListOf<Pair<IntRange, Finding>>()
    var rest = line
    // Bagian yang sudah dikenali ditutup, supaya tidak dibaca lagi oleh pola berikutnya.
    fun scan(pattern: Regex, make: (MatchResult) -> Pair<IntRange, Finding>?) {
        pattern.findAll(rest).toList().forEach { m ->
            val item = make(m) ?: return@forEach
            found += item
            rest = rest.replaceRange(item.first, "|".repeat(item.first.last - item.first.first + 1))
        }
    }
    scan(Email) { it.range to Finding(FindingKind.EMAIL, it.value) }
    scan(WaLink) { m -> phoneOrNull("+" + m.groupValues[1])?.let { m.range to Finding(FindingKind.PHONE, it, whatsapp = true) } }
    scan(SocialLink) { m ->
        val name = m.groupValues[2]
        LinkHosts[m.groupValues[1].lowercase()]?.takeIf { name.lowercase() !in NotAccounts }
            ?.let { m.range to Finding(FindingKind.ACCOUNT, name, listOf(it)) }
    }
    scan(AtName) { m -> m.range to Finding(FindingKind.ACCOUNT, m.groupValues[1]) }
    scan(FacebookName) { m ->
        val group = m.groups[1]!!
        // Berhenti sebelum petunjuk lain di baris yang sama, misalnya "FB: Kopi Senja IG: kopi".
        val end = listOfNotNull(Hint.find(group.value)?.range?.first, WhatsApp.find(group.value)?.range?.first).minOrNull()
        val name = (if (end != null) group.value.take(end) else group.value).trimEnd(' ', '.', '-')
        if (name.count { it.isLetter() } < 3) null
        else (group.range.first until group.range.first + name.length) to Finding(FindingKind.ACCOUNT, name, listOf(Social.FACEBOOK))
    }
    scan(HintedName) { m ->
        val (word, gap, name) = m.destructured
        val marked = ':' in gap || '=' in gap
        // Tanpa titik dua, "TikTok Shop" bukan akun; "IG kopi_senja" iya.
        val looksLikeName = name.any { it.isLetter() } && name.lowercase() !in Words && name.lowercase() != "wa" &&
            (marked || (word.lowercase() != "x" && name.any { it == '_' || it == '.' }))
        if (looksLikeName) m.groups[3]!!.range to Finding(FindingKind.ACCOUNT, name, listOfNotNull(Words[word.lowercase()])) else null
    }
    scan(Website) { m ->
        val text = m.value.trimEnd('.', ',', ')')
        m.range.takeIf { webLinkOrNull(websiteUrl(text)) != null }?.let { it to Finding(FindingKind.WEBSITE, text) }
    }
    scan(Phone) { m -> phoneOrNull(m.value)?.let { m.range to Finding(FindingKind.PHONE, it) } }

    var previousEnd = 0
    return found.sortedBy { it.first.first }.map { (range, finding) ->
        val before = line.substring(minOf(previousEnd, range.first), range.first)
        previousEnd = range.last + 1
        range to when (finding.kind) {
            FindingKind.ACCOUNT -> {
                val fromLink = finding.socials.isNotEmpty() && hintsIn(before).isEmpty()
                val hints = if (fromLink) emptyList() else hintsIn(before).ifEmpty { hintsIn(line) }
                finding.copy(socials = (hints + finding.socials).distinct())
            }
            FindingKind.PHONE -> finding.copy(whatsapp = finding.whatsapp || WhatsApp.containsMatchIn(line))
            else -> finding
        }
    }
}

fun websiteUrl(text: String): String = if (text.startsWith("http", ignoreCase = true)) text else "https://$text"

/** Cari di semua baris. Akun tanpa petunjuk di barisnya memakai petunjuk dari baris terdekat. */
fun findAll(lines: List<TextLine>): List<LineFinding> = lines.flatMapIndexed { i, line ->
    findInLine(line.text).map { (range, finding) ->
        val near by lazy {
            lines.filterIndexed { j, _ -> j != i }
                .map { it to (it.center - line.center).getDistance() }
                .filter { (other, distance) -> distance <= 3 * maxOf(line.height, other.height) + line.width() / 2 }
                .sortedBy { it.second }.map { it.first.text }
        }
        val better = when {
            finding.kind == FindingKind.ACCOUNT && finding.socials.isEmpty() ->
                finding.copy(socials = near.map { hintsIn(it) }.firstOrNull { it.isNotEmpty() }.orEmpty())
            finding.kind == FindingKind.PHONE && !finding.whatsapp ->
                finding.copy(whatsapp = near.any { WhatsApp.containsMatchIn(it) })
            else -> finding
        }
        LineFinding(i, range, better)
    }
}

private fun TextLine.width(): Float = (corners[1] - corners[0]).getDistance()

/** Pembacaan teks sering meleset satu-dua kali, jadi kotaknya ditahan lebih lama dari barcode. */
const val TEXT_HOLD_MS = 1200L
private const val ENOUGH_VOTES = 2
private const val MAX_VOTES = 4

/**
 * Satu teks yang diikuti menurut letaknya, bukan isinya. Salah baca satu huruf jadi tidak
 * memindahkan kotak; isi yang dipakai ([chosen]) baru diganti kalau bacaan lain jelas lebih sering ([votes]).
 */
data class TextTrack(
    val box: BoxTrack,
    val votes: Map<String, Int>,
    val findings: Map<String, Finding>,
    val chosen: String? = null,
) {
    val sure: Finding? get() = chosen?.let { findings[it] }
}

fun List<TextTrack>.follow(seen: List<Pair<SeenCode, Finding>>, now: Long): List<TextTrack> {
    val free = toMutableList()
    fun distance(track: TextTrack, code: SeenCode) = (track.box.code.middle() - code.middle()).getDistance()
    // Yang isinya sama dipasangkan dulu (dari yang terdekat), baru sisanya menurut letak.
    val pairs = arrayOfNulls<TextTrack>(seen.size)
    seen.indices.flatMap { i -> filter { seen[i].second.id in it.votes }.map { i to it } }
        .sortedBy { (i, track) -> distance(track, seen[i].first) }
        .forEach { (i, track) -> if (pairs[i] == null && track in free) { pairs[i] = track; free -= track } }
    // Yang tidak terbaca kali ini ikut bergeser bersama teks lain, supaya kotaknya tidak tertinggal.
    val moves = pairs.mapIndexedNotNull { i, old -> old?.let { seen[i].first.middle() - it.box.code.middle() } }
    val shift = if (moves.isEmpty()) Offset.Zero
    else Offset(moves.map { it.x }.sorted()[moves.size / 2], moves.map { it.y }.sorted()[moves.size / 2])
    seen.forEachIndexed { i, (code, _) ->
        if (pairs[i] == null) pairs[i] = free.filter { it.box.code.moved(shift).samePlace(code) }
            .minByOrNull { distance(it, code) }?.also { free -= it }
    }
    val fresh = seen.mapIndexed { i, (code, found) ->
        val old = pairs[i]
        val votes = old?.votes.orEmpty().mapValues { (id, n) -> if (id == found.id) n else n - 1 }.filterValues { it > 0 } +
            (found.id to minOf(MAX_VOTES, (old?.votes?.get(found.id) ?: 0) + 1))
        val known = old?.findings?.get(found.id)
        val finding = if (known != null && found.socials.isEmpty() && !found.whatsapp) known else found
        val top = votes.maxByOrNull { it.value }!!
        val chosen = when {
            top.value < ENOUGH_VOTES -> old?.chosen
            old?.chosen == null || top.value >= (votes[old.chosen] ?: 0) + 2 -> top.key
            else -> old.chosen
        }
        val corners = when {
            old == null -> code.corners
            // Salah baca sering memotong kata; ukuran kotak yang sudah pasti dipertahankan.
            chosen != null && found.id != chosen -> old.box.code.moved(shift).corners
            else -> old.box.code.corners.steadyTo(code.corners)
        }
        TextTrack(
            BoxTrack(old?.box?.key ?: "${found.id}|$now|$i", code.copy(corners = corners), old?.box?.firstSeen ?: now, now),
            votes,
            (old?.findings.orEmpty() + (found.id to finding))
                // Yang baru saja kalah masih dibutuhkan sekali untuk mengganti isi tombolnya.
                .filterKeys { it in votes || it == chosen || it == old?.chosen },
            chosen,
        )
    }
    val kept = free.filter { now - it.box.lastSeen <= TEXT_HOLD_MS + BOX_FADE_MS }.map {
        it.copy(box = it.box.copy(code = it.box.code.moved(shift), visible = now - it.box.lastSeen <= TEXT_HOLD_MS))
    }
    return fresh + kept
}

/**
 * Kotak yang digambar: satu untuk tiap tombol, walau tulisan yang sama ada di beberapa tempat. Selama belum ada, satu teks yang paling dulu
 * terbaca, supaya bingkai langsung bergerak tanpa ikut berkedip mengikuti bacaan yang belum pasti.
 */
fun List<TextTrack>.boxesFor(chips: List<Chip>): List<BoxTrack> {
    val ids = chips.mapTo(mutableSetOf()) { it.finding.id }
    val picked = filter { it.chosen in ids }.map { it.box }
    if (picked.any { it.visible }) {
        // Yang paling lama terlihat, supaya kotaknya tidak pindah ke kembarannya.
        val one = filter { it.chosen in ids && it.box.visible }
            .sortedWith(compareBy({ it.box.firstSeen }, { it.box.key })).distinctBy { it.chosen }
        return one.map { it.box } + picked.filter { !it.visible }
    }
    return picked + listOfNotNull(filter { it.chosen !in ids }.map { it.box }.lead())
}

/**
 * Waktu yang hanya berjalan selama ada bacaan. Setelah jeda (hasil dibuka, kamera tersendat),
 * kotak yang tadi tampil jadi tidak dianggap sudah lama hilang.
 */
class ReadingClock(private val longestStep: Long = 300) {
    private var last: Long? = null
    private var time = 0L

    fun tick(now: Long): Long {
        time += (now - (last ?: now)).coerceIn(0, longestStep)
        last = now
        return time
    }
}

private fun SeenCode.height(): Float = (corners[3] - corners[0]).getDistance()
private fun SeenCode.width(): Float = (corners[1] - corners[0]).getDistance()
private fun SeenCode.moved(by: Offset) = if (by == Offset.Zero) this else copy(corners = corners.map { it + by })

/** Sebaris dan saling menindih, walau panjang atau jenisnya terbaca berbeda. */
private fun SeenCode.samePlace(other: SeenCode): Boolean {
    val width = width()
    if (width < 1f) return false
    val along = (corners[1] - corners[0]) / width
    val gap = other.middle() - middle()
    val x = gap.x * along.x + gap.y * along.y
    val y = gap.y * along.x - gap.x * along.y
    return kotlin.math.abs(y) < maxOf(height(), other.height()) * 0.7f && kotlin.math.abs(x) < (width + other.width()) / 2
}

/** Getaran kecil antar-bacaan diredam; gerakan sungguhan langsung diikuti. */
private fun List<Offset>.steadyTo(new: List<Offset>): List<Offset> {
    val farthest = indices.maxOf { (new[it] - this[it]).getDistance() }
    val height = (new[3] - new[0]).getDistance()
    val pull = (farthest / (height * 1.5f + 1f)).coerceIn(0.25f, 1f)
    return indices.map { this[it] + (new[it] - this[it]) * pull }
}

const val CHIP_HOLD_MS = 4000L
const val MAX_CHIPS = 3

data class Chip(val finding: Finding, val lastSeen: Long)

/**
 * Pilihan yang tampil di layar. Urutannya tetap dan yang hilang ditahan sebentar, supaya
 * tombolnya tidak berpindah saat mau diketuk. [seen] berurutan dari yang terdekat ke tengah.
 * [tracks] dipakai untuk mengganti isi tombol di tempatnya kalau bacaannya ternyata keliru.
 */
fun List<Chip>.updated(seen: List<Finding>, now: Long, tracks: List<TextTrack> = emptyList()): List<Chip> {
    val byId = seen.associateBy { it.id }
    val replaced = tracks.flatMap { t -> t.sure?.let { s -> (t.findings.keys - s.id).map { it to s } }.orEmpty() }
        .filter { it.first !in byId }.toMap()
    val kept = map { chip -> replaced[chip.finding.id]?.let { Chip(it, now) } ?: chip }.distinctBy { it.finding.id }.filter { it.finding.id in byId || now - it.lastSeen <= CHIP_HOLD_MS }.map { chip ->
        val fresh = byId[chip.finding.id] ?: return@map chip
        Chip(if (fresh.socials.isEmpty() && !fresh.whatsapp) chip.finding else fresh, now)
    }.toMutableList()
    val known = kept.mapTo(mutableSetOf()) { it.finding.id }
    byId.values.filter { it.id !in known }.forEach { fresh ->
        if (kept.size >= MAX_CHIPS) {
            val oldest = kept.filter { it.lastSeen < now }.minByOrNull { it.lastSeen } ?: return@forEach
            kept.remove(oldest)
        }
        kept += Chip(fresh, now)
    }
    return kept
}
