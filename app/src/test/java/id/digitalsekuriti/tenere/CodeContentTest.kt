package id.digitalsekuriti.tenere

import org.junit.Assert.*
import org.junit.Test

class CodeContentTest {
    @Test fun wifiWithEscapes() {
        assertEquals(
            Wifi("Kopi;Enak", "a:b\\n,1", "WPA/WPA2", true),
            parseContent("""WIFI:T:WPA;S:Kopi\;Enak;P:a\:b\\n\,1;H:true;;"""),
        )
        assertEquals(Wifi("Guest", "", "Open", false), parseContent("WIFI:S:Guest;T:nopass;;"))
        assertEquals("WPA3", (parseContent("WIFI:T:SAE;S:x;P:12345678;;") as Wifi).security)
        assertTrue(parseContent("WIFI:T:WPA;P:x;;") is PlainText)
    }

    @Test fun vCard() {
        val c = parseContent(
            "BEGIN:VCARD\r\nVERSION:3.0\r\nN:Doe;Jane;;Dr.;\r\nitem1.TEL;TYPE=CELL:+628123\r\n" +
                "TEL;VALUE=uri:tel:+6221555\r\nEMAIL:jane@example.com\r\nORG:Acme\\, Inc.;Sales\r\n" +
                "ADR;TYPE=WORK:;;Jl. Satu 1;Jakarta;;10110;Indonesia\r\nNOTE:line one\\nline\r\n  two\r\n" +
                "URL:https://example.com\r\nEND:VCARD",
        ) as Contact
        assertEquals("Dr. Jane Doe", c.name)
        assertEquals(listOf("+628123", "+6221555"), c.phones)
        assertEquals("Acme, Inc., Sales", c.company)
        assertEquals("Jl. Satu 1, Jakarta, 10110, Indonesia", c.address)
        assertEquals("line one\nline two", c.note)
        assertEquals("https://example.com", c.website)
    }

    @Test fun vCardQuotedPrintableAndMeCard() {
        val v = parseContent("BEGIN:VCARD\nFN;CHARSET=UTF-8;ENCODING=QUOTED-PRINTABLE:Ren=C3=A9\nEND:VCARD") as Contact
        assertEquals("René", v.name)
        val m = parseContent("MECARD:N:Doe,Jane;TEL:123;TEL:456;EMAIL:j@example.com;;") as Contact
        assertEquals("Jane Doe", m.name)
        assertEquals(listOf("123", "456"), m.phones)
    }

    private fun tlv(tag: String, value: String) = tag + "%02d".format(value.length) + value
    private fun qris(amount: String? = null): String {
        val body = tlv("00", "01") + tlv("01", "11") +
            tlv("51", tlv("00", "ID.CO.QRIS.WWW") + tlv("02", "ID1234567890123") + tlv("03", "UMI")) +
            tlv("52", "5812") + tlv("53", "360") + (amount?.let { tlv("54", it) } ?: "") +
            tlv("58", "ID") + tlv("59", "WARUNG CONTOH") + tlv("60", "JAKARTA") + "6304"
        return body + "%04X".format(crc16(body))
    }

    @Test fun qrisPayment() {
        assertEquals(0x29B1, crc16("123456789")) // standard check value for CRC-16/CCITT-FALSE
        assertEquals(Payment(true, "WARUNG CONTOH", "JAKARTA", null, "ID1234567890123", true), parseContent(qris()))
        assertEquals("IDR 25,000", (parseContent(qris("25000")) as Payment).amount)
        assertFalse((parseContent(qris().replace("WARUNG", "WARONG")) as Payment).checksumOk)
        assertTrue(parseContent(qris().dropLast(10)) is PlainText)
        assertTrue(parseContent("0002011234567") is PlainText)
    }

    @Test fun summaryHidesWifiPassword() {
        assertEquals("Wi-Fi: Home", summary("WIFI:T:WPA;S:Home;P:secret123;;"))
        assertEquals("8991234567890", summary("8991234567890"))
    }
}
