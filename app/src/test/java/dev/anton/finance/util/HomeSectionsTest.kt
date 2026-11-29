package dev.anton.finance.util

import dev.anton.finance.data.db.ReceiptListRow
import dev.anton.finance.data.db.ReceiptSource
import dev.anton.finance.data.db.ReceiptStatus
import dev.anton.finance.data.db.ReceiptType
import dev.anton.finance.ui.home.buildSections
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeSectionsTest {
    private fun row(
        id: Long,
        date: LocalDate,
        time: LocalTime,
        amount: Long?,
        type: ReceiptType = ReceiptType.SALE,
        currency: String = "RSD",
    ) =
        ReceiptListRow(
            id = id, source = ReceiptSource.MANUAL, type = type, status = ReceiptStatus.FETCHED,
            totalAmount = amount, currency = currency, occurredAt = Time.toEpochMillis(date, time),
            note = null, storeName = null, merchantName = null, categoryName = null, categoryColor = null, categoryIcon = null,
            itemCount = 1, photoCount = 0,
        )

    @Test
    fun groupsByBelgradeDayAndMonth() {
        val rows = listOf(
            // 00:30 Belgrade on Dec 1 is still Nov 30 in UTC: must land on Dec 1.
            row(5, LocalDate.of(2026, 12, 1), LocalTime.of(9, 0), 250, currency = "EUR"),
            row(4, LocalDate.of(2026, 12, 1), LocalTime.of(0, 30), 1000),
            row(3, LocalDate.of(2026, 11, 30), LocalTime.of(23, 30), 500),
            row(2, LocalDate.of(2026, 11, 30), LocalTime.of(10, 0), 300, ReceiptType.REFUND),
            row(1, LocalDate.of(2026, 11, 29), LocalTime.of(10, 0), null),
        )
        val sections = buildSections(rows)
        assertEquals(listOf(YearMonth.of(2026, 12), YearMonth.of(2026, 11)), sections.map { it.month })
        assertEquals(mapOf("EUR" to 250L, "RSD" to 1000L), sections[0].totals)
        assertEquals(mapOf("RSD" to 200L), sections[1].totals)
        assertEquals(listOf(mapOf("RSD" to 200L), mapOf("RSD" to 0L)), sections[1].days.map { it.totals })
    }

    @Test
    fun convertsTotalsToMainCurrency() {
        val d = LocalDate.of(2026, 11, 20)
        val converter = dev.anton.finance.rates.CurrencyConverter(
            mapOf(d to mapOf("EUR" to java.math.BigDecimal.ONE, "RSD" to java.math.BigDecimal("100"))),
        )
        val rows = listOf(
            row(2, d, LocalTime.of(12, 0), 1000, currency = "EUR"),
            row(1, d, LocalTime.of(10, 0), 50000), // 500 RSD = 5 EUR
        )
        val c = buildSections(rows, "EUR", converter)[0].converted!!
        assertEquals(1500L, c.amount)
        assertEquals(true, c.approximate)
        assertEquals(true, c.complete)

        val noRates = buildSections(rows, "EUR")[0].converted!!
        assertEquals(false, noRates.complete)
    }
}
