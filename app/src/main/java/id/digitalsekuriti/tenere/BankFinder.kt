package id.digitalsekuriti.tenere

private const val START = """(?<![A-Za-z0-9@_.])"""
private const val END = """(?![A-Za-z0-9_])"""
private val I = RegexOption.IGNORE_CASE

/** Banks by the words used for them in print. Longer names come first, because "BCA Syariah" is not BCA. */
private val Banks = listOf(
    "BCA Syariah" to "bca syariah", "BCA" to "bca", "BRI" to "bri", "BNI" to "bni", "BTN" to "btn", "BSI" to "bsi",
    "Mandiri" to "mandiri", "CIMB Niaga" to "cimb(?: niaga)?", "Permata" to "permata(?: ?bank)?", "Danamon" to "danamon",
    "Jago" to "jago", "SeaBank" to "sea ?bank", "Jenius" to "jenius", "BTPN" to "btpn", "OCBC" to "ocbc(?: nisp)?",
    "Panin" to "panin(?: ?bank)?", "Bank Mega" to "bank mega", "Maybank" to "maybank", "blu by BCA" to "blu by bca",
    "Bank Neo" to "bank neo|neo ?bank", "Allo Bank" to "allo ?bank", "Muamalat" to "muamalat", "Superbank" to "superbank",
    "KB Bank" to "kb bank|kb bukopin|bukopin", "UOB" to "uob", "HSBC" to "hsbc", "DBS" to "dbs|digibank", "Hana Bank" to "(?:keb )?hana bank",
    "Krom Bank" to "krom(?: bank)?", "Bank Raya" to "bank raya", "Nobu Bank" to "nobu(?: ?bank)?", "Bank Sinarmas" to "bank sinarmas",
    // Regional development banks, which are also printed as "BPD ...".
    "BPD Bali" to regional("bali"), "Bank Aceh" to regional("aceh(?: syariah)?"), "Bank Sumut" to regional("sumut"),
    "Bank Nagari" to "bank nagari", "BRK Syariah" to "brk(?: syariah)?|" + regional("riau(?: kepri)?(?: syariah)?"),
    "Bank Jambi" to regional("jambi"), "Bank Sumsel Babel" to regional("sumsel(?: ?babel)?") + "|bsb", "Bank Bengkulu" to regional("bengkulu"),
    "Bank Lampung" to regional("lampung"), "Bank Jakarta" to regional("(?:jakarta|dki)"), "BJB Syariah" to "(?:bank )?bjb syariah",
    "BJB" to "bjb", "Bank Banten" to regional("banten"), "Bank Jateng" to regional("jateng"), "BPD DIY" to regional("(?:diy|jogja|yogyakarta)"),
    "Bank Jatim" to regional("jatim"), "Bank NTB Syariah" to regional("ntb(?: syariah)?"), "Bank NTT" to regional("ntt"),
    "Bank Kalbar" to regional("kalbar"), "Bank Kalteng" to regional("kalteng"), "Bank Kalsel" to regional("kalsel"),
    "Bankaltimtara" to "bankaltimtara|" + regional("kaltim(?:tara)?"), "Bank Sulselbar" to regional("sulselbar"),
    "Bank Sultra" to regional("sultra"), "Bank Sulteng" to regional("sulteng"), "Bank SulutGo" to regional("sulut ?go"),
    "Bank Maluku Malut" to regional("maluku(?: malut)?"), "Bank Papua" to regional("papua"),
).sortedByDescending { it.second.length }.map { (name, words) -> name to Regex("$START(?:$words)$END", I) }

private fun regional(name: String) = "(?:bank(?: bpd)?|bpd|bank pembangunan daerah) $name"

/** Any other bank, taken as printed: "Bank Lestari", "BPR Kanti", "LPD Desa Adat Kuta". */
private val OtherBank = Regex(
    """$START(?:bank|bprs?|bpd|lpd|ksp|koperasi)(?: (?!(?:transfer|account|name|no|nomor|rek|norek|rekening|an|atas|indonesia|cabang|kcp|dan|atau|ini|kami)$END)[A-Za-z]{2,}){1,3}$END""", I,
)

private val Wallets = listOf("DANA" to "dana", "OVO" to "ovo", "GoPay" to "go ?pay", "ShopeePay" to "shopee ?pay", "LinkAja" to "link ?aja")
    .map { (name, words) -> name to Regex("$START(?:$words)$END", I) }

private val AccountWord = Regex("""$START(?:no\.? ?rek|norek|rek|rekening|a/c|acc(?:ount)? ?(?:no|number))$END""", I)
private val PhoneWord = Regex("""$START(?:whats ?app|wa|telp|telepon|tlp|tel|phone|call|hp|cs|hubungi)$END""", I)
private val Rupiah = Regex("""$START(?:rp|idr)\.?\s*$""", I)
private val Thousands = Regex("""\d{1,3}(?:\.\d{3})+""")
private val Number = Regex("""(?<![A-Za-z0-9.,+])\d(?:[ .-]{0,3}\d){9,17}(?![A-Za-z0-9])(?![ .-]{0,3}\d)""")
private val Owner = Regex("""$START(?:a ?[./] ?n\.?|an\.|atas nama)\s*:?\s*([A-Za-z][A-Za-z .,'-]{2,39})""", I)

private fun lastOf(text: String, options: List<Pair<String, Regex>>): Pair<Int, String>? =
    options.flatMap { (name, pattern) -> pattern.findAll(text).map { Triple(it.range.last, it.value.length, name) } }
        .maxWithOrNull(compareBy({ it.first }, { it.second }))?.let { it.first to it.third }

/** The last bank named in [text] and where it ends. A known name wins over the general pattern at the same spot. */
private fun bankIn(text: String): Pair<Int, String>? {
    val known = lastOf(text, Banks)
    val other = OtherBank.findAll(text).lastOrNull()
    return if (other != null && (known == null || other.range.first > known.first)) other.range.last to other.value else known
}

private fun ownerIn(text: String): String? =
    Owner.find(text)?.groupValues?.get(1)?.trim(' ', '.', ',', '-')?.takeIf { it.length >= 3 }

/** 16 digits that pass the card check belong to a payment card, which must never be offered as an account. */
private fun isCard(digits: String): Boolean = digits.length == 16 && digits[0] in '2'..'6' &&
    digits.reversed().mapIndexed { i, c -> (c - '0').let { if (i % 2 == 0) it else if (it > 4) it * 2 - 9 else it * 2 } }.sum() % 10 == 0

/**
 * Bank account numbers in [line]. Bare numbers are ignored: a bank name or a word such as "Rek" must be
 * on the same line, or on one of the [near] lines, which are ordered by distance.
 */
fun findAccounts(line: String, near: List<String> = emptyList()): List<Pair<IntRange, Finding>> {
    val numbers = Number.findAll(line).toList()
    // A nearby line with its own number describes that number, not this one.
    val labels by lazy { near.filter { Number.find(it) == null } }
    return numbers.mapIndexedNotNull { i, m ->
        val digits = m.value.filter { it.isDigit() }
        val before = line.substring(if (i == 0) 0 else numbers[i - 1].range.last + 1, m.range.first)
        val after = line.substring(m.range.last + 1, numbers.getOrNull(i + 1)?.range?.first ?: line.length)
        if (isCard(digits) || Rupiah.containsMatchIn(before) || Thousands.matches(m.value)) return@mapIndexedNotNull null

        val bankBefore = bankIn(before)
        val hint = maxOf(bankBefore?.first ?: -1, AccountWord.findAll(before).lastOrNull()?.range?.last ?: -1)
        val phoneHint = PhoneWord.findAll(before).lastOrNull()?.range?.last ?: -1
        if (phoneHint > hint) return@mapIndexedNotNull null
        val looksLikePhone = phoneOrNull(m.value) != null
        if (hint < 0 && looksLikePhone) return@mapIndexedNotNull null

        // With another number to the right, the text in between is that number's label.
        val bankAfter = if (i == numbers.lastIndex) bankIn(after)?.second else null
        val bank = bankBefore?.second ?: bankAfter ?: labels.firstNotNullOfOrNull { bankIn(it)?.second }
        if (hint < 0 && bank == null && labels.none { AccountWord.containsMatchIn(it) }) return@mapIndexedNotNull null
        val owner = ownerIn(after) ?: labels.firstNotNullOfOrNull(::ownerIn)
        m.range to Finding(FindingKind.BANK, digits, bank = bank, owner = owner)
    }
}

private val NameLine = Regex("""[A-Za-z][A-Za-z .,'-]{1,39}""")
private val NotAName = Regex(
    """$START(?:bank|cabang|kcp|transfer|terima|kasih|konfirmasi|kirim|bukti|harap|mohon|silakan|silahkan|hubungi|pembayaran|bayar|total|alamat|jl|jalan|email|atau|a/n)$END""", I,
)

/**
 * [owner] with the rest of the name when it wraps onto the line right below. The line must look like part of
 * the same text: close, about as tall, not wider, in the same letter case, and without other known words.
 */
fun wholeOwner(owner: String, lines: List<TextLine>): String {
    val first = lines.firstOrNull { ownerIn(it.text) == owner && it.text.trimEnd(' ', '.', ',', '-').endsWith(owner) } ?: return owner
    val left = first.corners[3].x
    val right = first.corners[2].x
    val rest = lines.filter { it !== first }.filter { line ->
        val gap = line.corners[0].y - first.corners[3].y
        gap > -first.height * 0.5f && gap < first.height * 0.9f && line.height in first.height * 0.65f..first.height * 1.5f &&
            line.corners[0].x < right && line.corners[1].x > left && line.corners[1].x - line.corners[0].x <= (right - left) * 1.1f
    }.minByOrNull { it.corners[0].y }?.text?.trim() ?: return owner
    fun shouting(text: String) = text.none { it.isLowerCase() }
    val belongs = NameLine.matches(rest) && shouting(rest) == shouting(owner) && bankIn(rest) == null && walletIn(rest) == null &&
        !NotAName.containsMatchIn(rest) && !AccountWord.containsMatchIn(rest) && !PhoneWord.containsMatchIn(rest) && ownerIn(rest) == null
    return if (belongs) "$owner ${rest.trim(' ', '.', ',', '-')}" else owner
}

/** The e-wallet named in [text], if any. Their numbers are ordinary phone numbers. */
fun walletIn(text: String): String? = lastOf(text, Wallets)?.second
