package id.digitalsekuriti.tenere

import android.net.Uri
import androidx.compose.ui.geometry.Offset

/** Supported social networks; [hints] are words people usually write near an account name. */
enum class Social(val label: String, private val base: String, vararg val hints: String) {
    INSTAGRAM("Instagram", "https://www.instagram.com/", "instagram", "insta", "ig"),
    TIKTOK("TikTok", "https://www.tiktok.com/@", "tiktok", "tik tok", "tt"),
    FACEBOOK("Facebook", "https://www.facebook.com/", "facebook", "fb"),
    THREADS("Threads", "https://www.threads.net/@", "threads", "thread", "threats", "threat"),
    X("X", "https://x.com/", "twitter", "x"),
    YOUTUBE("YouTube", "https://www.youtube.com/@", "youtube", "yt"),
    TELEGRAM("Telegram", "https://t.me/", "telegram", "tele", "tg");

    /** On Facebook people often write the page name, not the username, so names with spaces are searched. */
    fun url(name: String, encode: (String) -> String = Uri::encode): String {
        val clean = name.trim().removePrefix("@")
        return if (this == FACEBOOK && ' ' in clean) "https://www.facebook.com/search/top?q=" + encode(clean)
        else base + encode(clean.filterNot { it.isWhitespace() })
    }
}

/** [TEXT] is any other text, only used when the user taps it. */
enum class FindingKind { ACCOUNT, PHONE, BANK, EMAIL, WEBSITE, TEXT }

/**
 * Text the user can act on. [socials] are ordered by the closest hint. [bank] is the bank of an account
 * number, or the e-wallet of a phone number; [owner] is the account holder printed next to it.
 */
data class Finding(
    val kind: FindingKind,
    val value: String,
    val socials: List<Social> = emptyList(),
    val whatsapp: Boolean = false,
    val bank: String? = null,
    val owner: String? = null,
) {
    /** Keeps details that an earlier reading of the same text already found. */
    fun orDetailsOf(old: Finding?): Finding = if (old == null) this else copy(
        socials = socials.ifEmpty { old.socials },
        whatsapp = whatsapp || old.whatsapp,
        bank = bank ?: old.bank,
        owner = owner ?: old.owner,
    )

    val id: String get() = "$kind|${value.lowercase()}"
    val title: String
        get() = when (kind) {
            FindingKind.ACCOUNT -> if (' ' in value) value else "@$value"
            FindingKind.PHONE -> if (value.startsWith("+")) value else value.chunked(4).joinToString("-")
            FindingKind.BANK -> listOfNotNull(bank, value).joinToString(" · ")
            else -> value
        }
    val subtitle: String
        get() = when (kind) {
            FindingKind.ACCOUNT -> socials.joinToString(", ") { it.label }.ifEmpty { "Account" }
            FindingKind.PHONE -> bank ?: if (whatsapp) "WhatsApp" else "Phone"
            FindingKind.BANK -> owner ?: "Bank account"
            FindingKind.EMAIL -> "Email"
            FindingKind.WEBSITE -> "Website"
            FindingKind.TEXT -> "Text"
        }
}

/** One line read by the camera; [corners] run clockwise from the top left of the text. */
data class TextLine(val text: String, val corners: List<Offset>) {
    val center: Offset get() = corners.fold(Offset.Zero) { sum, c -> sum + c } / corners.size.toFloat()
    val height: Float get() = (corners[3] - corners[0]).getDistance()
}

data class LineFinding(val line: Int, val range: IntRange, val finding: Finding)

// Android's regex engine (ICU) reads "[:" ... ":]" as a POSIX class and can crash, while the JVM accepts it.
// So never start a character class with a colon.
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
    // "x" is too common (as in "2 x 500 ml"), so it only counts when followed by a colon or standing alone.
    val counts = word != "x" || text.trim().length == 1 || text.substring(m.range.last + 1).trimStart().startsWith(":")
    Words[word]?.takeIf { counts }
}.distinct().toList()

/** A plausible phone number, as 08xx or +country code. Null for anything else. */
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

/** WhatsApp links use the country code without the plus sign. */
fun whatsAppUrl(phone: String): String {
    val digits = phone.filter { it.isDigit() }
    return "https://wa.me/" + if (digits.startsWith("0")) "62" + digits.drop(1) else digits
}

/** Searches one line. Hints between the previous finding and this one come first. */
fun findInLine(line: String, near: List<String> = emptyList()): List<Pair<IntRange, Finding>> {
    val found = mutableListOf<Pair<IntRange, Finding>>()
    var rest = line
    // Recognized parts are masked so that later patterns do not read them again.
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
        // Stop before another hint on the same line, for example "FB: Kopi Senja IG: kopi".
        val end = listOfNotNull(Hint.find(group.value)?.range?.first, WhatsApp.find(group.value)?.range?.first).minOrNull()
        val name = (if (end != null) group.value.take(end) else group.value).trimEnd(' ', '.', '-')
        if (name.count { it.isLetter() } < 3) null
        else (group.range.first until group.range.first + name.length) to Finding(FindingKind.ACCOUNT, name, listOf(Social.FACEBOOK))
    }
    scan(HintedName) { m ->
        val (word, gap, name) = m.destructured
        val marked = ':' in gap || '=' in gap
        // Without a colon, "TikTok Shop" is not an account, but "IG kopi_senja" is.
        val looksLikeName = name.any { it.isLetter() } && name.lowercase() !in Words && name.lowercase() != "wa" &&
            (marked || (word.lowercase() != "x" && name.any { it == '_' || it == '.' }))
        if (looksLikeName) m.groups[3]!!.range to Finding(FindingKind.ACCOUNT, name, listOfNotNull(Words[word.lowercase()])) else null
    }
    scan(Website) { m ->
        val text = m.value.trimEnd('.', ',', ')')
        m.range.takeIf { webLinkOrNull(websiteUrl(text)) != null }?.let { it to Finding(FindingKind.WEBSITE, text) }
    }
    findAccounts(rest, near).forEach { item ->
        found += item
        rest = rest.replaceRange(item.first, "|".repeat(item.first.last - item.first.first + 1))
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
            FindingKind.PHONE -> finding.copy(whatsapp = finding.whatsapp || WhatsApp.containsMatchIn(line), bank = walletIn(before))
            else -> finding
        }
    }
}

fun websiteUrl(text: String): String = if (text.startsWith("http", ignoreCase = true)) text else "https://$text"

/** Searches all lines. Accounts without a hint on their own line use the hint from the nearest line. */
fun findAll(lines: List<TextLine>): List<LineFinding> = lines.flatMapIndexed { i, line ->
    val near = lines.filterIndexed { j, _ -> j != i }
        .map { it to (it.center - line.center).getDistance() }
        .filter { (other, distance) -> distance <= 3 * maxOf(line.height, other.height) + line.width() / 2 }
        .sortedBy { it.second }.map { it.first }
    // The bank name is usually printed above its number, so lines below come last.
    val aboveFirst = near.sortedBy { it.center.y > line.center.y + line.height / 2 }.map { it.text }
    findInLine(line.text, aboveFirst).map { (range, finding) ->
        val better = when {
            finding.kind == FindingKind.ACCOUNT && finding.socials.isEmpty() ->
                finding.copy(socials = near.map { hintsIn(it.text) }.firstOrNull { it.isNotEmpty() }.orEmpty())
            finding.kind == FindingKind.BANK && finding.owner != null ->
                finding.copy(owner = wholeOwner(finding.owner, listOf(line) + near))
            finding.kind == FindingKind.PHONE && !finding.whatsapp ->
                finding.copy(
                    whatsapp = near.any { WhatsApp.containsMatchIn(it.text) },
                    bank = finding.bank ?: aboveFirst.firstNotNullOfOrNull(::walletIn),
                )
            else -> finding
        }
        LineFinding(i, range, better)
    }
}

private fun TextLine.width(): Float = (corners[1] - corners[0]).getDistance()

/** Text readings often miss once or twice, so boxes are held longer than for barcodes. */
const val TEXT_HOLD_MS = 1200L
private const val ENOUGH_VOTES = 2
private const val BANK_VOTES = 3 // one wrong digit sends money to someone else
private const val MAX_VOTES = 4
private const val LABEL_LEAD = 3

/**
 * How often each bank, owner and network was read next to one text. Those come from other lines, whose
 * letters are misread now and then, so the shown one only changes when another clearly leads.
 */
data class LabelCounts(
    val bank: Map<String, Int> = emptyMap(),
    val owner: Map<String, Int> = emptyMap(),
    val socials: Map<List<Social>, Int> = emptyMap(),
) {
    fun plus(f: Finding) = LabelCounts(bank.count(f.bank), owner.count(f.owner), socials.count(f.socials.ifEmpty { null }))

    /** [new] with the labels of [old], except where the count now favors the new ones. */
    fun settle(old: Finding, new: Finding) = new.orDetailsOf(old).copy(
        bank = bank.pick(old.bank, new.bank),
        owner = owner.pick(old.owner, new.owner),
        socials = socials.pick(old.socials.ifEmpty { null }, new.socials.ifEmpty { null }).orEmpty(),
    )

    private fun <T : Any> Map<T, Int>.count(value: T?) = if (value == null) this else this + (value to (this[value] ?: 0) + 1)
    private fun <T : Any> Map<T, Int>.pick(old: T?, new: T?): T? = when {
        old == null -> new
        new == null -> old
        else -> if ((this[new] ?: 0) >= (this[old] ?: 0) + LABEL_LEAD) new else old
    }
}

/**
 * One text, followed by its position rather than its content, so one misread letter does not
 * move the box. The content in use ([chosen]) only changes when another reading clearly wins ([votes]).
 */
data class TextTrack(
    val box: BoxTrack,
    val votes: Map<String, Int>,
    val findings: Map<String, Finding>,
    val chosen: String? = null,
    val labels: Map<String, LabelCounts> = emptyMap(),
) {
    val sure: Finding? get() = chosen?.let { findings[it] }
}

fun List<TextTrack>.follow(seen: List<Pair<SeenCode, Finding>>, now: Long): List<TextTrack> {
    val free = toMutableList()
    fun distance(track: TextTrack, code: SeenCode) = (track.box.code.middle() - code.middle()).getDistance()
    // Match identical content first (nearest first), then the rest by position.
    val pairs = arrayOfNulls<TextTrack>(seen.size)
    seen.indices.flatMap { i -> filter { seen[i].second.id in it.votes }.map { i to it } }
        .sortedBy { (i, track) -> distance(track, seen[i].first) }
        .forEach { (i, track) -> if (pairs[i] == null && track in free) { pairs[i] = track; free -= track } }
    // Texts missed this time move along with the others, so their boxes do not lag behind.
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
        val counts = (old?.labels?.get(found.id) ?: LabelCounts()).plus(found)
        val finding = old?.findings?.get(found.id)?.let { counts.settle(it, found) } ?: found
        val top = votes.maxByOrNull { it.value }!!
        val topKind = if (top.key == found.id) found.kind else old?.findings?.get(top.key)?.kind
        val chosen = when {
            top.value < (if (topKind == FindingKind.BANK) BANK_VOTES else ENOUGH_VOTES) -> old?.chosen
            old?.chosen == null || top.value >= (votes[old.chosen] ?: 0) + 2 -> top.key
            else -> old.chosen
        }
        val corners = when {
            old == null -> code.corners
            // Misreads often cut words short; keep the size of a box that is already certain.
            chosen != null && found.id != chosen -> old.box.code.moved(shift).corners
            else -> old.box.code.corners.steadyTo(code.corners)
        }
        TextTrack(
            BoxTrack(old?.box?.key ?: "${found.id}|$now|$i", code.copy(corners = corners), old?.box?.firstSeen ?: now, now),
            votes,
            (old?.findings.orEmpty() + (found.id to finding))
                // The reading that just lost is needed once more to replace its button's content.
                .filterKeys { it in votes || it == chosen || it == old?.chosen },
            chosen,
            (old?.labels.orEmpty() + (found.id to counts)).filterKeys { it in votes || it == chosen },
        )
    }
    val kept = free.filter { now - it.box.lastSeen <= TEXT_HOLD_MS + BOX_FADE_MS }.map {
        it.copy(box = it.box.copy(code = it.box.code.moved(shift), visible = now - it.box.lastSeen <= TEXT_HOLD_MS))
    }
    return fresh + kept
}

/**
 * The boxes to draw: one per button, even if the same text appears in several places. Until there
 * is a button, only the text read first, so the frame moves at once without flickering on unsure readings.
 */
fun List<TextTrack>.boxesFor(chips: List<Chip>): List<BoxTrack> {
    val ids = chips.mapTo(mutableSetOf()) { it.finding.id }
    val picked = filter { it.chosen in ids }.map { it.box }
    if (picked.any { it.visible }) {
        // The one visible the longest, so the box does not jump to its twin.
        val one = filter { it.chosen in ids && it.box.visible }
            .sortedWith(compareBy({ it.box.firstSeen }, { it.box.key })).distinctBy { it.chosen }
        return one.map { it.box } + picked.filter { !it.visible }
    }
    return picked + listOfNotNull(filter { it.chosen !in ids }.map { it.box }.lead())
}

/**
 * Time that only runs while there are readings. After a pause (results open, camera stall),
 * boxes that were visible are then not treated as long gone.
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

/** On the same line and overlapping, even if the length or type was read differently. */
private fun SeenCode.samePlace(other: SeenCode): Boolean {
    val width = width()
    if (width < 1f) return false
    val along = (corners[1] - corners[0]) / width
    val gap = other.middle() - middle()
    val x = gap.x * along.x + gap.y * along.y
    val y = gap.y * along.x - gap.x * along.y
    return kotlin.math.abs(y) < maxOf(height(), other.height()) * 0.7f && kotlin.math.abs(x) < (width + other.width()) / 2
}

/** Dampens small jitter between readings; real movement is followed right away. */
private fun List<Offset>.steadyTo(new: List<Offset>): List<Offset> {
    val farthest = indices.maxOf { (new[it] - this[it]).getDistance() }
    val height = (new[3] - new[0]).getDistance()
    val pull = (farthest / (height * 1.5f + 1f)).coerceIn(0.25f, 1f)
    return indices.map { this[it] + (new[it] - this[it]) * pull }
}

const val CHIP_HOLD_MS = 4000L
const val MAX_CHIPS = 3

/** [labels] live here as well as in the track, so they survive when the text is lost and found again. */
data class Chip(val finding: Finding, val lastSeen: Long, val labels: LabelCounts = LabelCounts())

/**
 * The choices on screen. Their order is fixed and missing ones are held briefly, so that
 * buttons do not move just as they are tapped. [seen] is ordered by distance to the center.
 * [tracks] is used to replace a button's content in place when its reading turns out to be wrong.
 */
fun List<Chip>.updated(seen: List<Finding>, now: Long, tracks: List<TextTrack> = emptyList()): List<Chip> {
    val byId = seen.associateBy { it.id }
    val replaced = tracks.flatMap { t -> t.sure?.let { s -> (t.findings.keys - s.id).map { it to s } }.orEmpty() }
        .filter { it.first !in byId }.toMap()
    val kept = map { chip -> replaced[chip.finding.id]?.let { Chip(it, now) } ?: chip }.distinctBy { it.finding.id }.filter { it.finding.id in byId || now - it.lastSeen <= CHIP_HOLD_MS }.map { chip ->
        // The same text can appear twice with different labels around it; stay with the one already shown.
        val same = seen.filter { it.id == chip.finding.id }
        if (same.isEmpty()) return@map chip
        val fresh = same.firstOrNull { it.orDetailsOf(chip.finding) == chip.finding } ?: same.first()
        val labels = chip.labels.plus(fresh)
        Chip(labels.settle(chip.finding, fresh), now, labels)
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
