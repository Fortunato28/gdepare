package dev.anton.finance.ocr

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Receipts whose product names the user may not read (Thai…) get the AI's English names. */
class ForeignNamesTest {
    private val day = LocalDate.of(2026, 12, 18)
    private fun item(name: String, total: Long) = DraftItem(name, 1000, total, total)
    private fun draft(vararg items: DraftItem) =
        ReceiptDraft(items.sumOf { it.total }, "THB", day, "7-Eleven", items.toList())

    @Test
    fun onlyLatinAndCyrillicAreFamiliar() {
        assertFalse(OcrRepository.foreignNames(draft(item("Mleko 2.8%", 100), item("Хлеб", 200))))
        assertTrue(OcrRepository.foreignNames(draft(item("Milk", 100), item("น้ำดื่ม", 200))))
    }

    @Test
    fun aiReadingThatAddsUpIsTaken() {
        val offline = draft(item("น้ำดืม", 1500), item("ขนม", 3500))
        val ai = draft(item("drinking water (น้ำดื่ม)", 1500), item("snack (ขนม)", 3500))
        assertSame(ai, OcrRepository.withNamesFrom(offline, ai))
    }

    @Test
    fun aiNamesOnThePhonesAmounts() {
        val offline = draft(item("น้ำดืม", 1500), item("ขนม", 3500))
        // The AI misread the total but its items match the phone's line by line.
        val ai = draft(item("drinking water (น้ำดื่ม)", 1500), item("snack (ขนม)", 3500)).copy(total = 9900)
        val merged = OcrRepository.withNamesFrom(offline, ai)
        assertEquals(listOf("drinking water (น้ำดื่ม)", "snack (ขนม)"), merged.items.map { it.name })
        assertEquals(offline.total, merged.total)
    }

    @Test
    fun differentAiItemsKeepThePhonesReading() {
        val offline = draft(item("น้ำดืม", 1500), item("ขนม", 3500))
        val ai = draft(item("drinking water", 1500)).copy(total = 5000)
        assertSame(offline, OcrRepository.withNamesFrom(offline, ai))
    }

    @Test
    fun namesMatchedByAmountEvenWhenTheAiSplitsLinesDifferently() {
        val ai = listOf(item("snack (ขนม)", 3500), item("water (น้ำ)", 1500), item("extra", 999))
        assertEquals(listOf("water (น้ำ)", "snack (ขนม)"), OcrRepository.namesByAmount(listOf(1500, 3500), ai))
        assertEquals(null, OcrRepository.namesByAmount(listOf(1500, 1500), ai))
        assertFalse(OcrRepository.foreignName("water (น้ำ)"))
    }
}
