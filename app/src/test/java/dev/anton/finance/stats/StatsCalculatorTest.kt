package dev.anton.finance.stats

import dev.anton.finance.data.db.Frequency
import dev.anton.finance.data.db.ReceiptSource
import dev.anton.finance.data.db.ReceiptType
import dev.anton.finance.data.db.StatItemRow
import dev.anton.finance.rates.CurrencyConverter
import dev.anton.finance.util.Time
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StatsCalculatorTest {
    private val nov = LocalDate.of(2026, 11, 1)
    private val conv = CurrencyConverter(
        (0L..90L).associate { nov.minusMonths(1).plusDays(it) to mapOf("EUR" to BigDecimal.ONE, "RSD" to BigDecimal("100")) },
    )
    private val cats = listOf(
        CategoryInfo(1, "Groceries", "🛒", null, null),
        CategoryInfo(2, "Fish", "🐟", null, 1),
        CategoryInfo(3, "Fuel", "⛽", null, null),
    )

    private var nextReceipt = 1L
    private fun item(
        day: Int, amount: Long, cat: Long?, name: String = "x", receipt: Long = nextReceipt++, currency: String = "RSD",
        store: String? = null, unit: Long = amount, vat: Int? = null, month: LocalDate = nov, type: ReceiptType = ReceiptType.SALE,
        payment: String? = null,
    ) = StatItemRow(
        receipt, Time.toEpochMillis(month.withDayOfMonth(day), LocalTime.NOON), name, name.lowercase(), 1000, unit, amount,
        vat, cat, currency, type, ReceiptSource.CAMERA, store, null, null, null, payment,
    )

    @Test
    fun totalsCategoriesDrillAndComparison() {
        val rows = listOf(
            item(2, 10_000, 2, "Losos", store = "272 Maxi", vat = 2000, payment = "CARD"), // 100 RSD = 1 EUR
            item(3, 20_000, 1, "Hleb", store = "272 Maxi", payment = "CARD"),
            item(5, 500, 3, "Fuel", currency = "EUR", payment = "CASH"),
            item(10, 5_000, null, "Unknown"),
            item(15, 30_000, 1, "Old", month = nov.minusMonths(1)), // previous month
            item(6, 1_000, 1, "Return", type = ReceiptType.REFUND),
        )
        val p = Period.of(PeriodKind.MONTH, nov)
        val s = StatsCalculator.compute(rows, p, "EUR", conv, cats, emptyList(), emptyList(), today = LocalDate.of(2026, 11, 30))

        assertEquals(100 + 200 + 500 + 50 - 10L, s.total)
        assertEquals(300L, s.previousTotal)
        assertEquals(5, s.receipts)
        // categories at top level: Groceries = fish 100 + bread 200 - refund 10
        val groceries = s.categories.first { it.key == 1L }
        assertEquals(290L, groceries.amount)
        assertEquals(true, groceries.hasChildren)
        assertEquals(50L, s.uncategorizedAmount)
        // drill into Groceries: Fish 100, Groceries itself 190
        val drill = StatsCalculator.compute(rows, p, "EUR", conv, cats, emptyList(), emptyList(), drillCategory = 1, today = LocalDate.of(2026, 11, 30))
        assertEquals(listOf(190L, 100L), drill.categories.map { it.amount })
        // shops: "Maxi" without the store number, 2 visits
        assertEquals("Maxi", s.shops.single().name)
        assertEquals(2, s.shops.single().visits)
        // VAT 20% included in 100 -> 16
        assertEquals(16L, s.vat)
        assertEquals(30, s.buckets.size)
        // heatmap: 2 Nov 2026 is a Monday, noon -> row 0, hour 12
        assertEquals(100L, s.weekHours[0][12])
        assertEquals(s.total, s.weekHours.sumOf { it.sum() })
        assertEquals(listOf("CASH", "CARD", "OTHER"), s.cashVsCard.map { it.first }.take(3).sortedBy { listOf("CASH", "CARD", "OTHER").indexOf(it) })
    }

    @Test
    fun priceChangeForecastAndSubscriptions() {
        val rows = listOf(
            item(1, 10_000, 1, "Milk", unit = 10_000),
            item(20, 11_000, 1, "Milk", unit = 11_000),
        )
        val today = LocalDate.of(2026, 11, 15)
        val s = StatsCalculator.compute(
            rows, Period.of(PeriodKind.MONTH, nov), "RSD", conv, cats, emptyList(),
            listOf(
                RecurringInfo(1_200_00, "RSD", Frequency.MONTHLY, 1, false),
                RecurringInfo(12_000_00, "RSD", Frequency.YEARLY, 1, false),
                RecurringInfo(999_00, "RSD", Frequency.MONTHLY, 1, true),
            ),
            today = today,
        )
        val milk = s.topByCount.single()
        assertEquals(2, milk.count)
        assertEquals(10, milk.priceChangePct)
        // Typed by hand (no normalised name): counted too, by the name as written.
        val manual = StatItemRow(
            99, Time.toEpochMillis(nov.withDayOfMonth(3), LocalTime.NOON), "Bank fee ", null, 1000, 200_00, 200_00,
            null, 1, "EUR", ReceiptType.SALE, ReceiptSource.MANUAL, null, null, "Bank fee", null, null,
        )
        val withManual = StatsCalculator.compute(rows + manual, Period.of(PeriodKind.MONTH, nov), "RSD", conv, cats, emptyList(), emptyList(), today = today)
        assertEquals("Bank fee", withManual.topByAmount.first().name)
        // 21,000 spent in the first 15 of 30 days -> on pace for 42,000
        assertEquals(42_000L, s.forecast)
        assertEquals(2_200_00L, s.subscriptionsMonthly)
        assertNull(StatsCalculator.compute(rows, Period.of(PeriodKind.MONTH, nov.minusMonths(1)), "RSD", conv, cats, emptyList(), emptyList(), today = today).forecast)
    }

    @Test
    fun periods() {
        val w = Period.of(PeriodKind.WEEK, LocalDate.of(2026, 11, 28)) // Saturday
        assertEquals(LocalDate.of(2026, 11, 23), w.from)
        assertEquals(LocalDate.of(2026, 11, 29), w.to)
        assertEquals(LocalDate.of(2026, 11, 16), w.previous().from)
        val c = Period(PeriodKind.CUSTOM, LocalDate.of(2026, 11, 10), LocalDate.of(2026, 11, 19))
        assertEquals(Period(PeriodKind.CUSTOM, LocalDate.of(2026, 10, 31), LocalDate.of(2026, 11, 9)), c.previous())
        assertEquals(12, StatsCalculator.compute(emptyList(), Period.of(PeriodKind.YEAR, nov), "RSD", conv, cats, emptyList(), emptyList()).buckets.size)
    }
}
