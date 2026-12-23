package id.digitalsekuriti.tenere

import java.math.BigDecimal
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

/** Code content whose type has been recognized. */
sealed interface CodeContent

data class PlainText(val text: String) : CodeContent

data class Wifi(val ssid: String, val password: String, val security: String, val hidden: Boolean) : CodeContent

data class Contact(
    val name: String,
    val phones: List<String> = emptyList(),
    val emails: List<String> = emptyList(),
    val company: String = "",
    val title: String = "",
    val address: String = "",
    val website: String = "",
    val note: String = "",
) : CodeContent

data class Payment(
    val isQris: Boolean,
    val merchant: String,
    val city: String,
    val amount: String?,
    val merchantId: String?,
    val checksumOk: Boolean,
) : CodeContent

fun parseContent(raw: String): CodeContent {
    val text = raw.trim()
    return when {
        text.startsWith("WIFI:", ignoreCase = true) -> parseWifi(text)
        text.startsWith("BEGIN:VCARD", ignoreCase = true) -> parseVCard(text)
        text.startsWith("MECARD:", ignoreCase = true) -> parseMeCard(text)
        text.startsWith("000201") -> parsePayment(text)
        else -> null
    } ?: PlainText(raw)
}

/** Short title for the history list; the Wi-Fi password is never shown. */
fun summary(raw: String): String = when (val c = parseContent(raw)) {
    is Wifi -> "Wi-Fi: ${c.ssid}"
    is Contact -> "Contact: ${c.name}"
    is Payment -> "${if (c.isQris) "QRIS" else "Payment"}: ${c.merchant}"
    is PlainText -> c.text
}

private fun parseWifi(text: String): Wifi? {
    val fields = keyedFields(text.substring(5))
    val ssid = fields["S"]?.firstOrNull().orEmpty()
    if (ssid.isEmpty()) return null
    val password = fields["P"]?.firstOrNull().orEmpty()
    val type = fields["T"]?.firstOrNull().orEmpty().uppercase()
    val security = when {
        type == "NOPASS" || (type.isEmpty() && password.isEmpty()) -> "Open"
        type == "SAE" || type == "WPA3" -> "WPA3"
        type.isEmpty() || type == "WPA" || type == "WPA2" || type == "WPA/WPA2" -> "WPA/WPA2"
        else -> type
    }
    return Wifi(ssid, password, security, fields["H"]?.firstOrNull().equals("true", ignoreCase = true))
}

private fun parseMeCard(text: String): Contact? {
    val f = keyedFields(text.substring(7))
    fun one(key: String) = f[key]?.firstOrNull().orEmpty()
    // MECARD name format: "Last,First"
    val name = one("N").split(',').map { it.trim() }.filter { it.isNotEmpty() }.reversed().joinToString(" ")
    return contactOrNull(
        Contact(name, f["TEL"].orEmpty(), f["EMAIL"].orEmpty(), one("ORG"), one("TITLE"), one("ADR"), one("URL"), one("NOTE")),
    )
}

private fun parseVCard(text: String): Contact? {
    val lines = text
        .replace(Regex("=\r?\n"), "") // quoted-printable line continuation (vCard 2.1)
        .replace(Regex("\r?\n[ \t]"), "") // regular line continuation
        .lines()
    val fields = mutableMapOf<String, MutableList<String>>()
    for (line in lines) {
        val colon = line.indexOfOutsideQuotes(':')
        if (colon < 0) continue
        val head = line.substring(0, colon).uppercase()
        var value = line.substring(colon + 1).trim()
        if ("QUOTED-PRINTABLE" in head) value = decodeQuotedPrintable(value)
        if (value.isNotEmpty()) fields.getOrPut(head.substringBefore(';').substringAfterLast('.')) { mutableListOf() } += value
    }
    fun one(key: String) = fields[key]?.firstOrNull().orEmpty()
    fun parts(key: String) = splitUnescaped(one(key), ';').map { unescape(it).trim() }

    val n = parts("N") // last;first;middle;prefix;suffix
    val structured = listOf(3, 1, 2, 0, 4).mapNotNull { n.getOrNull(it) }.filter { it.isNotEmpty() }.joinToString(" ")
    return contactOrNull(
        Contact(
            name = unescape(one("FN")).ifBlank { structured },
            phones = fields["TEL"].orEmpty().map { unescape(it).removePrefix("tel:") },
            emails = fields["EMAIL"].orEmpty().map { unescape(it) },
            company = parts("ORG").filter { it.isNotEmpty() }.joinToString(", "),
            title = unescape(one("TITLE")),
            address = parts("ADR").filter { it.isNotEmpty() }.joinToString(", "),
            website = unescape(one("URL")),
            note = unescape(one("NOTE")),
        ),
    )
}

private fun contactOrNull(c: Contact): Contact? {
    val name = c.name.ifBlank { c.company }.ifBlank { c.phones.firstOrNull() ?: c.emails.firstOrNull() ?: "" }
    return if (name.isBlank()) null else c.copy(name = name)
}

/** EMVCo payment QR; QRIS is the Indonesian version. */
private fun parsePayment(text: String): Payment? {
    val tags = parseTlv(text) ?: return null
    val merchant = tags["59"]?.trim() ?: return null
    val national = tags["51"]?.let(::parseTlv)
    val accounts = (26..51).mapNotNull { tags[it.toString()] }.mapNotNull(::parseTlv)
    val amount = tags["54"]?.toBigDecimalOrNull()?.let { formatAmount(it, tags["53"]) }
    return Payment(
        isQris = accounts.any { it["00"].equals("ID.CO.QRIS.WWW", ignoreCase = true) },
        merchant = merchant,
        city = tags["60"].orEmpty().trim(),
        amount = amount,
        merchantId = national?.get("02"),
        checksumOk = tags["63"]?.let {
            it.equals("%04X".format(Locale.ROOT, crc16(text.dropLast(4))), ignoreCase = true)
        } ?: false,
    )
}

private fun formatAmount(amount: BigDecimal, currency: String?): String {
    val code = when (currency) {
        "360" -> "IDR"
        "702" -> "SGD"
        "458" -> "MYR"
        "764" -> "THB"
        "840" -> "USD"
        else -> "Currency $currency"
    }
    return "$code " + DecimalFormat("#,##0.##", DecimalFormatSymbols(Locale.US)).format(amount)
}

/** Format: 2-digit tag, 2-digit length, then the value. Null if the structure is broken. */
private fun parseTlv(text: String): Map<String, String>? {
    val out = mutableMapOf<String, String>()
    var i = 0
    while (i < text.length) {
        if (i + 4 > text.length) return null
        val length = text.substring(i + 2, i + 4).toIntOrNull()?.takeIf { it >= 0 } ?: return null
        if (i + 4 + length > text.length) return null
        out[text.substring(i, i + 2)] = text.substring(i + 4, i + 4 + length)
        i += 4 + length
    }
    return out
}

/** CRC-16/CCITT-FALSE. */
fun crc16(text: String): Int {
    var crc = 0xFFFF
    for (byte in text.toByteArray()) {
        crc = crc xor ((byte.toInt() and 0xFF) shl 8)
        repeat(8) { crc = (if (crc and 0x8000 != 0) (crc shl 1) xor 0x1021 else crc shl 1) and 0xFFFF }
    }
    return crc
}

/** Turns "S:home;P:secret;;" into a map, with support for escaped characters (\; \: \, \\). */
private fun keyedFields(text: String): Map<String, List<String>> =
    splitUnescaped(text, ';').filter { ':' in it }
        .groupBy({ it.substringBefore(':').trim().uppercase() }, { unescape(it.substringAfter(':'), newlines = false) })
        .mapValues { (_, values) -> values.filter { it.isNotEmpty() } }

private fun splitUnescaped(text: String, separator: Char): List<String> {
    val out = mutableListOf(StringBuilder())
    var escaped = false
    for (c in text) {
        if (c == separator && !escaped) out += StringBuilder() else out.last().append(c)
        escaped = c == '\\' && !escaped
    }
    return out.map { it.toString() }
}

private fun unescape(text: String, newlines: Boolean = true): String =
    Regex("""\\(.)""").replace(text) { m -> if (newlines && m.groupValues[1].lowercase() == "n") "\n" else m.groupValues[1] }

private fun String.indexOfOutsideQuotes(target: Char): Int {
    var quoted = false
    forEachIndexed { i, c -> if (c == '"') quoted = !quoted else if (c == target && !quoted) return i }
    return -1
}

private fun decodeQuotedPrintable(text: String): String {
    val out = java.io.ByteArrayOutputStream()
    var i = 0
    while (i < text.length) {
        val hex = if (text[i] == '=' && i + 3 <= text.length) text.substring(i + 1, i + 3).toIntOrNull(16) else null
        if (hex != null) { out.write(hex); i += 3 } else { out.write(text[i].toString().toByteArray()); i++ }
    }
    return out.toString("UTF-8")
}
