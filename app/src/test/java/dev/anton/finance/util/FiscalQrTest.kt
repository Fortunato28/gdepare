package dev.anton.finance.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FiscalQrTest {
    @Test
    fun acceptsFiscalLinks() {
        val url = "https://suf.purs.gov.rs/v/?vl=A0VXTkdBM1NQ"
        assertEquals(url, FiscalQr.parse(url))
        assertEquals(url, FiscalQr.parse("  $url\n"))
    }

    @Test
    fun rejectsOthers() {
        assertNull(FiscalQr.parse(null))
        assertNull(FiscalQr.parse("hello"))
        assertNull(FiscalQr.parse("https://example.com/v/?vl=abc"))
        assertNull(FiscalQr.parse("https://suf.purs.gov.rs/"))
        assertNull(FiscalQr.parse("https://suf.purs.gov.rs.evil.com/v/?vl=abc"))
    }
}
