package dev.anton.finance.fiscal

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FiscalReceiptParserTest {
    private fun fixture(name: String): String =
        checkNotNull(javaClass.classLoader!!.getResource("receipts/$name")) { "no fixture $name" }.readText()

    @Test
    fun parsesMaxiReceipt() {
        val r = FiscalReceiptParser.parse(fixture("maxi_sample.json"))

        assertEquals("DEMO0001-DEMO0001-95940", r.pfrNumber)
        assertEquals(Instant.parse("2026-11-28T15:01:43Z").toEpochMilli(), r.issuedAt)
        assertEquals(307888L, r.totalAmount)
        assertFalse(r.isRefund)
        assertEquals(0, r.invoiceType)
        assertTrue(r.isValid)
        assertEquals("103482850", r.merchantPib)
        assertEquals("DELHAIZE SERBIA DOO BEOGRAD", r.merchantName)
        assertEquals("1238717", r.locationCode)
        assertEquals("272 Maxi", r.storeName)
        assertEquals("БУЛЕВАР МИХАЈЛА ПУПИНА 6А, БЕОГРАД (НОВИ БЕОГРАД)", r.address)
        assertEquals("CARD", r.paymentMethod)

        assertEquals(8, r.items.size)
        assertEquals(r.totalAmount, r.items.sumOf { it.totalAmount })

        val salmon = r.items[0]
        assertEquals("Dimljeni losos slajs 100g/KOM", salmon.name)
        assertEquals(2000L, salmon.quantity)
        assertEquals(43999L, salmon.unitPrice)
        assertEquals(87998L, salmon.totalAmount)
        assertEquals("8600197193183", salmon.gtin)
        assertEquals("Ђ", salmon.vatLabel)
        assertEquals(2000, salmon.vatRateBp)

        val buckwheat = r.items[1]
        assertEquals("Е", buckwheat.vatLabel)
        assertEquals(1000, buckwheat.vatRateBp)

        val tuna = r.items.single { it.name.startsWith("Tunj") }
        assertEquals(3000L, tuna.quantity)
        assertEquals(50997L, tuna.totalAmount)
    }

    @Test
    fun journalWrappedNamesAndMismatchedLabels() {
        val journal = """
            Назив   Цена         Кол.         Укупно
            Very long product name that does not fit
            on one line (Ђ)
                   100,00          1          100,00
            Short (Е)
                 1.200,50      0,250          300,13
            ----------------------------------------
            Ознака       Име      Стопа        Порез
            Е           П-ПДВ   10,00%         27,28
            Ђ           О-ПДВ   20,00%         16,67
        """.trimIndent()
        val items = JournalParser.items(journal)
        assertEquals(2, items.size)
        assertEquals("Ђ", items[0].label)
        assertEquals("Е", items[1].label)
        assertEquals(mapOf("Е" to 1000, "Ђ" to 2000), JournalParser.taxRates(journal))
    }

    @Test
    fun splitsLocation() {
        assertEquals("1238717" to "272 Maxi", FiscalReceiptParser.splitLocation("1238717-272 Maxi"))
        assertEquals("1198999" to "Sportska akademija", FiscalReceiptParser.splitLocation("1198999-Sportska akademija"))
        assertEquals(null to "Kiosk", FiscalReceiptParser.splitLocation("Kiosk"))
    }

    @Test(expected = FiscalParseException::class)
    fun rejectsHtml() {
        FiscalReceiptParser.parse("<html><body>Проверa рачуна</body></html>")
    }

    @Test
    fun refundAndMissingJournal() {
        val body = """
            {"invoiceRequest":{"taxId":"1","businessName":"B","locationName":"X","invoiceType":0,"transactionType":1,
              "payments":[{"paymentType":1,"amount":10.5}],
              "items":[{"name":"A","quantity":1.5,"unitPrice":7.0,"totalPrice":10.5,"gtin":null}]},
             "invoiceResult":{"totalAmount":10.5,"invoiceNumber":"N-1","sdcTime":"2026-01-01T10:00:00.123Z"},
             "journal":null,"isValid":true}
        """.trimIndent()
        val r = FiscalReceiptParser.parse(body)
        assertTrue(r.isRefund)
        assertEquals("CASH", r.paymentMethod)
        assertEquals(1050L, r.totalAmount)
        assertEquals(1500L, r.items[0].quantity)
        assertNull(r.items[0].vatLabel)
        assertNull(r.items[0].gtin)
        assertNull(r.locationCode)
    }
}
