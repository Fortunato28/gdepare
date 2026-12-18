package dev.anton.finance.ui.home

import dev.anton.finance.data.db.ReceiptListRow
import dev.anton.finance.data.db.ReceiptType
import dev.anton.finance.rates.CurrencyConverter
import dev.anton.finance.util.Time
import java.time.LocalDate
import java.time.YearMonth

/** Totals per currency code. Different currencies are never added together. */
typealias Totals = Map<String, Long>

/**
 * Total in the main currency. [approximate]: some amounts were converted at a daily rate.
 * [complete]: false if some amount had no rate (then show the original totals instead).
 */
data class Converted(val amount: Long, val currency: String, val approximate: Boolean, val complete: Boolean) {
    operator fun plus(o: Converted) =
        Converted(amount + o.amount, currency, approximate || o.approximate, complete && o.complete)
}

data class DaySection(
    val date: LocalDate,
    val totals: Totals,
    val rows: List<ReceiptListRow>,
    val converted: Converted? = null,
)

data class MonthSection(
    val month: YearMonth,
    val totals: Totals,
    val days: List<DaySection>,
    val converted: Converted? = null,
)

/** Sum of [rows] converted to [currency]. */
fun totalIn(rows: List<ReceiptListRow>, currency: String, converter: CurrencyConverter): Converted =
    rows.map { it.convertedTo(currency, converter) }.fold(Converted(0, currency, false, true)) { a, b -> a + b }

/** Converts one row to [main] at the rate of its day. */
fun ReceiptListRow.convertedTo(main: String, converter: CurrencyConverter): Converted {
    val signed = signedAmount()
    if (currency == main) return Converted(signed, main, approximate = false, complete = true)
    val value = converter.convert(signed, currency, main, Time.localDate(occurredAt))
    return Converted(value ?: 0, main, approximate = true, complete = value != null)
}

fun sumTotals(parts: List<Totals>): Totals {
    val result = linkedMapOf<String, Long>()
    parts.forEach { t -> t.forEach { (code, amount) -> result[code] = (result[code] ?: 0L) + amount } }
    return result
}

private fun rowTotals(rows: List<ReceiptListRow>): Totals =
    sumTotals(rows.map { mapOf(it.currency to it.signedAmount()) })

/** Amount counted toward totals: refunds are negative, unknown totals count as 0. */
fun ReceiptListRow.signedAmount(): Long {
    val amount = totalAmount ?: 0L
    return if (type == ReceiptType.REFUND) -amount else amount
}

/**
 * Groups rows (already sorted newest first) into months and days in the phone's time zone.
 * With [main] set, every day and month also gets a total converted to the main currency.
 */
fun buildSections(
    rows: List<ReceiptListRow>,
    main: String? = null,
    converter: CurrencyConverter = CurrencyConverter.EMPTY,
): List<MonthSection> =
    rows.groupBy { Time.localDate(it.occurredAt) }
        .map { (date, dayRows) ->
            val converted = main?.let { m ->
                dayRows.map { it.convertedTo(m, converter) }.fold(Converted(0, m, false, true)) { a, b -> a + b }
            }
            DaySection(date, rowTotals(dayRows), dayRows, converted)
        }
        .sortedByDescending { it.date }
        .groupBy { YearMonth.from(it.date) }
        .map { (month, days) ->
            val converted = main?.let { m ->
                days.mapNotNull { it.converted }.fold(Converted(0, m, false, true)) { a, b -> a + b }
            }
            MonthSection(month, sumTotals(days.map { it.totals }), days, converted)
        }
