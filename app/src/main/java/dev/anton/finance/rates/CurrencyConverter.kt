package dev.anton.finance.rates

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.time.LocalDate
import java.util.TreeMap

/**
 * Converts amounts (minor units, 1/100) between currencies using the rate of the purchase date.
 * If that day has no rate, the closest earlier day is used (up to [MAX_GAP_DAYS]), then the closest later one.
 */
class CurrencyConverter(rates: Map<LocalDate, Map<String, BigDecimal>>) {
    private val byDate = TreeMap(rates)

    val isEmpty: Boolean get() = byDate.isEmpty()

    fun convert(amount: Long, from: String, to: String, date: LocalDate): Long? {
        if (from == to) return amount
        val day = ratesFor(date, from, to) ?: return null
        val result = BigDecimal.valueOf(amount)
            .multiply(day.getValue(to))
            .divide(day.getValue(from), MathContext.DECIMAL64)
        return result.setScale(0, RoundingMode.HALF_UP).longValueExact()
    }

    /** Rate actually used for a date (for showing "rate of 20 Nov"). */
    fun rateDate(date: LocalDate, from: String, to: String): LocalDate? {
        if (from == to) return date
        return candidates(date).firstOrNull { has(it, from, to) }
    }

    private fun ratesFor(date: LocalDate, from: String, to: String): Map<String, BigDecimal>? =
        rateDate(date, from, to)?.let { byDate[it] }

    private fun has(d: LocalDate, from: String, to: String) = byDate[d]?.let { from in it && to in it } == true

    private fun candidates(date: LocalDate): Sequence<LocalDate> = sequence {
        byDate[date]?.let { yield(date) }
        yieldAll(byDate.headMap(date, false).descendingKeySet().asSequence().takeWhile { !it.isBefore(date.minusDays(MAX_GAP_DAYS)) })
        yieldAll(byDate.tailMap(date, false).keys.asSequence().takeWhile { !it.isAfter(date.plusDays(MAX_GAP_DAYS)) })
    }

    companion object {
        const val MAX_GAP_DAYS = 31L
        val EMPTY = CurrencyConverter(emptyMap())
    }
}
