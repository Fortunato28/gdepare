package dev.anton.finance.ocr

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

/** Fixtures are real Tesseract output (best models, srp+srp_latn+eng) of my receipt photos. */
class ReceiptTextParserTest {
    private fun t(name: String) = javaClass.classLoader!!.getResource("ocr/$name")!!.readText()
    private val today = LocalDate.of(2026, 11, 28)

    @Test
    fun gymReceipt() {
        val d = ReceiptTextParser.parse(listOf(t("gym_pass1.txt"), t("gym_pass2.txt")), today)
        assertEquals(385000L, d.total)
        assertEquals(LocalDate.of(2026, 11, 28), d.date)
        assertEquals("RSD", d.currency)
    }

    @Test
    fun sportShopReceipt() {
        val d = ReceiptTextParser.parse(listOf(t("sport_pass1.txt"), t("sport_pass2.txt")), today)
        assertEquals(219000L, d.total)
        assertEquals(LocalDate.of(2026, 11, 28), d.date)
    }

    @Test
    fun maxiReceiptDateAndShop() {
        val d = ReceiptTextParser.parse(listOf(t("maxi_pass1.txt")), today)
        assertEquals(LocalDate.of(2026, 11, 28), d.date) // "28-Mov-26": OCR read N as M
        // The store (as for QR receipts), not the company; shown as "Maxi" (ShopNames.clean drops the number).
        assertEquals("Maxi", dev.anton.finance.util.ShopNames.clean(d.shop))
    }

    @Test
    fun amountsAndDates() {
        assertEquals(385000L, ReceiptTextParser.amount("3.850,00"))
        assertEquals(385000L, ReceiptTextParser.amount("3,850.00"))
        assertEquals(219000L, ReceiptTextParser.amount("2190,00"))
        assertEquals(LocalDate.of(2026, 3, 5), ReceiptTextParser.date("ИТОГО 450.00\n05.03.2026 14:22", today))
        assertEquals(LocalDate.of(2026, 11, 2), ReceiptTextParser.date("02 ноя 2026", today))
        assertEquals("RUB", ReceiptTextParser.currency("ИТОГ ≡ 450.00 руб"))
        assertEquals(45000L, ReceiptTextParser.total("Milk 150.00\nBread 300.00\nTOTAL 450.00"))
    }

    @Test
    fun phoneOcrOfGymAndSportReceipts() {
        // Real output of the app on my phone (Tesseract, 2 passes) that previously gave wrong results.
        val gym = ReceiptTextParser.parse(listOf(t("gym_phone.txt")), today)
        assertEquals(385000L, gym.total) // was 641.67 (the VAT, printed twice)
        val sport = ReceiptTextParser.parse(listOf(t("sport_phone.txt")), today)
        assertEquals(219000L, sport.total)
        val item = sport.items.single()
        assert(item.name.contains("Supreme Pure Creatine")) { item.name }
        assertEquals(219000L, item.total)
    }

    @Test
    fun repairsDigits() {
        assertEquals("3.850,00", ReceiptTextParser.repairNumbers("3.B50,00"))
        assertEquals("3.850,00", ReceiptTextParser.repairNumbers("3. 850,00"))
        assertEquals("641,67", ReceiptTextParser.repairNumbers("641, 67"))
        assertEquals("BEOGRAD 2026", ReceiptTextParser.repairNumbers("BEOGRAD 2026"))
    }

    @Test
    fun phoneOcrWithLatinPass() {
        // Real app output on my phone: ML Kit (Latin) + 2 Tesseract passes.
        fun passes(n: String) = t(n).split("\n\n----\n\n")
        val gym = ReceiptTextParser.parse(passes("gym_phone3.txt"), today)
        assertEquals(385000L, gym.total)
        assertEquals("RSD", gym.currency)
        assertEquals("Sportska akademija", gym.shop) // not "DHCKAIHM PA4YH" (ФИСКАЛНИ РАЧУН read as Latin)
        val sport = ReceiptTextParser.parse(passes("sport_phone3.txt"), today)
        assertEquals(219000L, sport.total)
        assertEquals("RSD", sport.currency) // not USD: "ПФР" was read as "II$P"
        assert(sport.shop == null || !sport.shop!!.contains("BHOG")) { sport.shop.toString() }
        assert(sport.items.single().name.contains("Creatine"))
    }
}
