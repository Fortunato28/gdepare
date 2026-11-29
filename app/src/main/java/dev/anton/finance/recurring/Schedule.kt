package dev.anton.finance.recurring

import dev.anton.finance.data.db.Frequency
import java.time.LocalDate

/** Due dates of a recurring expense. Pure functions, unit-tested. */
object Schedule {
    /** The k-th due date (k = 0 is [start]). Monthly/yearly count from [start], so 31 Jan -> 28 Feb -> 31 Mar. */
    fun nth(start: LocalDate, frequency: Frequency, interval: Int, k: Long): LocalDate {
        val n = k * interval.coerceAtLeast(1)
        return when (frequency) {
            Frequency.MONTHLY -> start.plusMonths(n)
            Frequency.WEEKLY -> start.plusWeeks(n)
            Frequency.YEARLY -> start.plusYears(n)
            Frequency.EVERY_N_DAYS -> start.plusDays(n)
        }
    }

    /** Due dates after [after] (exclusive, null = from the start) up to [upTo] (inclusive), at most [limit]. */
    fun due(
        start: LocalDate,
        frequency: Frequency,
        interval: Int,
        after: LocalDate?,
        upTo: LocalDate,
        end: LocalDate? = null,
        limit: Int = 120,
    ): List<LocalDate> {
        val result = mutableListOf<LocalDate>()
        var k = 0L
        while (result.size < limit) {
            val d = nth(start, frequency, interval, k++)
            if (d.isAfter(upTo) || (end != null && d.isAfter(end))) break
            if (after == null || d.isAfter(after)) result += d
            if (k > 100_000) break
        }
        return result
    }

    /** Next due date after [after] (or the first one), ignoring [upTo]. Null if past [end]. */
    fun next(start: LocalDate, frequency: Frequency, interval: Int, after: LocalDate?, end: LocalDate?): LocalDate? {
        var k = 0L
        while (k < 100_000) {
            val d = nth(start, frequency, interval, k++)
            if (end != null && d.isAfter(end)) return null
            if (after == null || d.isAfter(after)) return d
        }
        return null
    }
}
