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

    // A 7-Eleven receipt in Thailand as text recognition gives it (made-up numbers and products).
    private val sevenEleven = """CP ALL,PTTOR ฉลองปิโตรเลียม(01234)(01234)
TAX#0100000000001 (VAT Included)
Vat Code 01234 POS#E000000000000001
ใบเสร็จรับเงิน/ใบกำกับภาษีอย่างย่อ
1 โค้กไม่มีน้ำตาล 2 ลิ 44.00
1 เรดบูลโซดา 20.00
2 ซูชิโรลปูอัด @27.00 54.00
1 ข้าวปั้นแซลมอน 30.00
ยอดรวม 148.00
1 ส่วนลดเรดบูลโซดา_1 ด. 4.00
ยอดสุทธิ 5 ชิ้น 144.00
บัตรเครดิต 144.00
400000xxxxxx0000
R#0000000000P1 :0000000 18/12/69 20:44
7-11PTTOR CHALONGPETRO
CHALONG MUEANGPHUKET
PHUKET
VISA CARD
DEC 18, 2026 20:45
SALE"""

    @Test
    fun thaiSevenEleven() {
        val d = ReceiptTextParser.parse(listOf(sevenEleven), LocalDate.of(2026, 12, 19))
        assertEquals(14400L, d.total) // the net total, not the subtotal before the discount
        assertEquals("THB", d.currency)
        assertEquals(LocalDate.of(2026, 12, 18), d.date) // 2569 in the Buddhist era
        assertEquals(java.time.LocalTime.of(20, 44), d.time)
        assertEquals("7-Eleven", d.shop)
        assertEquals(5, d.items.size)
        assertEquals(listOf(4400L, 2000L, 5400L, 3000L, -400L), d.items.map { it.total })
        assertEquals(2000L, d.items[2].quantity) // two sushi rolls
        assertEquals(14400L, d.items.sumOf { it.total })
    }

    @Test
    fun thaiSevenEleven_garbledLabels() {
        // How Tesseract's Thai model really garbles it: "ยอดรวม" -> "ยจดราม", "ส่วนลด" -> "ส่จนลด",
        // "ยอดสุทธิ" -> "vans", the "@" lost, a stray digit before a line.
        val garbled = sevenEleven.replace("ยอดรวม", "ยจดราม").replace("1 ส่วนลด", "1 ส่จนลด").replace("ยอดสุทธิ", "vans")
            .replace("@27.00", "27.00").replace("1 ข้าวปั้นแซลมอน", "3   1 ข้าวปั้นแซลมอน")
        val d = ReceiptTextParser.parse(listOf(garbled), LocalDate.of(2026, 12, 19))
        assertEquals(14400L, d.total)
        assertEquals(listOf(4400L, 2000L, 5400L, 3000L, -400L), d.items.map { it.total })
        assertEquals(listOf(1000L, 1000L, 2000L, 1000L, 1000L), d.items.map { it.quantity })
    }

    @Test
    fun thaiMisreadAmountFixedByAnotherPass() {
        // Tesseract read 20.00 as 26.00; ML Kit (another pass, digits only) read it right.
        val misread = sevenEleven.replace("1 เรดบูลโซดา 20.00", "1 เรดบูลโซดา 26.00")
        val mlKit = "44.00\n20.00\n54.00\n30.00\n148.00\n4.00\n144.00\n144.00"
        val d = ReceiptTextParser.parse(listOf(mlKit, misread), LocalDate.of(2026, 12, 19))
        assertEquals(14400L, d.total)
        assertEquals(listOf(4400L, 2000L, 5400L, 3000L, -400L), d.items.map { it.total })
    }

    @Test
    fun serbianAmount711IsNotSevenEleven() {
        val d = ReceiptTextParser.parse(listOf("1238717-272 Maxi\nПФР време 01.12.2026\nУкупан износ 7-11\nMleko 711,00"), LocalDate.of(2026, 12, 19))
        assert(d.shop != "7-Eleven") { d.shop.toString() }
    }
}
