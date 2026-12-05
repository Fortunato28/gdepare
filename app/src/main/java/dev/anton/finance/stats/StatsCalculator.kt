package dev.anton.finance.stats

import dev.anton.finance.data.db.Frequency
import dev.anton.finance.data.db.ReceiptType
import dev.anton.finance.data.db.StatItemRow
import dev.anton.finance.rates.CurrencyConverter
import dev.anton.finance.util.ShopNames
import dev.anton.finance.util.Time
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

enum class PeriodKind { WEEK, MONTH, YEAR, CUSTOM }

/** Inclusive date range. */
data class Period(val kind: PeriodKind, val from: LocalDate, val to: LocalDate) {
    val days: Long get() = ChronoUnit.DAYS.between(from, to) + 1

    /** The same kind of period just before this one. */
    fun previous(): Period = when (kind) {
        PeriodKind.WEEK -> of(kind, from.minusWeeks(1))
        PeriodKind.MONTH -> of(kind, from.minusMonths(1))
        PeriodKind.YEAR -> of(kind, from.minusYears(1))
        PeriodKind.CUSTOM -> Period(kind, from.minusDays(days), from.minusDays(1))
    }

    fun next(): Period = when (kind) {
        PeriodKind.WEEK -> of(kind, from.plusWeeks(1))
        PeriodKind.MONTH -> of(kind, from.plusMonths(1))
        PeriodKind.YEAR -> of(kind, from.plusYears(1))
        PeriodKind.CUSTOM -> Period(kind, to.plusDays(1), to.plusDays(days))
    }

    operator fun contains(d: LocalDate) = !d.isBefore(from) && !d.isAfter(to)

    companion object {
        fun of(kind: PeriodKind, anchor: LocalDate): Period = when (kind) {
            PeriodKind.WEEK -> {
                val start = anchor.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                Period(kind, start, start.plusDays(6))
            }
            PeriodKind.MONTH -> YearMonth.from(anchor).let { Period(kind, it.atDay(1), it.atEndOfMonth()) }
            PeriodKind.YEAR -> Period(kind, anchor.withDayOfYear(1), anchor.withDayOfYear(anchor.lengthOfYear()))
            PeriodKind.CUSTOM -> Period(kind, anchor, anchor)
        }
    }
}

data class Bucket(val label: String, val from: LocalDate, val amount: Long)
data class Share(val key: Long?, val name: String, val icon: String?, val color: Long?, val amount: Long, val hasChildren: Boolean)
data class TopItem(
    val name: String,
    val count: Int,
    val amount: Long,
    val priceChangePct: Int?,
    val icon: String? = null,
    val color: Long? = null,
)
data class ShopStat(val name: String, val visits: Int, val amount: Long) {
    val average: Long get() = if (visits == 0) 0 else amount / visits
}
data class BigPurchase(val receiptId: Long, val title: String, val at: Long, val amount: Long)
data class CategoryInfo(val id: Long, val name: String, val icon: String?, val color: Long?, val parentId: Long?)
data class AccountInfo(val id: Long, val name: String, val icon: String?, val color: Long?)
data class RecurringInfo(val amount: Long, val currency: String, val frequency: Frequency, val interval: Int, val paused: Boolean)

data class Stats(
    val period: Period,
    val currency: String,
    val total: Long,
    val previousTotal: Long,
    /** Some amounts had no exchange rate yet and are left out. */
    val incomplete: Boolean,
    val receipts: Int,
    val dailyAverage: Long,
    /** Current month/week/year only: total expected by its end at the current pace. */
    val forecast: Long?,
    val buckets: List<Bucket>,
    val categories: List<Share>,
    val topByCount: List<TopItem>,
    val topByAmount: List<TopItem>,
    val shops: List<ShopStat>,
    val accounts: List<Share>,
    val cashVsCard: List<Pair<String, Long>>,
    val weekdays: List<Long>,
    /** Spending by day of week (Mon..Sun) × hour (0..23), Belgrade time; recurring expenses left out (their time is made up). */
    val weekHours: List<List<Long>> = List(7) { List(24) { 0L } },
    val vat: Long,
    val biggest: List<BigPurchase>,
    val subscriptionsMonthly: Long,
    val uncategorizedAmount: Long,
)

/** All statistics are computed here from plain rows: pure and unit-tested. */
object StatsCalculator {
    private data class Row(val src: StatItemRow, val date: LocalDate, val amount: Long, val unitPrice: Long)

    fun compute(
        items: List<StatItemRow>,
        period: Period,
        currency: String,
        converter: CurrencyConverter,
        categories: List<CategoryInfo>,
        accounts: List<AccountInfo>,
        recurring: List<RecurringInfo>,
        /** Category being drilled into (its subcategories are listed), or null for the top level. */
        drillCategory: Long? = null,
        today: LocalDate = Time.today(),
    ): Stats {
        var incomplete = false
        fun convert(rows: List<StatItemRow>, p: Period): List<Row> = rows.mapNotNull { r ->
            val d = Time.localDate(r.at)
            if (d !in p) return@mapNotNull null
            val sign = if (r.type == ReceiptType.REFUND) -1 else 1
            val amount = converter.convert(r.totalAmount, r.currency, currency, d)
            val unit = converter.convert(r.unitPrice, r.currency, currency, d)
            if (amount == null || unit == null) {
                incomplete = true
                null
            } else {
                Row(r, d, sign * amount, unit)
            }
        }
        val rows = convert(items, period)
        val prev = convert(items, period.previous()).sumOf { it.amount }
        val total = rows.sumOf { it.amount }
        val receiptsCount = rows.map { it.src.receiptId }.distinct().size

        // Average per day over the days that have passed in this period.
        val lastDay = minOf(period.to, today)
        val elapsed = if (lastDay.isBefore(period.from)) period.days else ChronoUnit.DAYS.between(period.from, lastDay) + 1
        val dailyAverage = if (elapsed > 0) total / elapsed else 0
        val forecast = if (period.kind != PeriodKind.CUSTOM && today in period && elapsed < period.days) {
            total * period.days / elapsed
        } else {
            null
        }

        val catById = categories.associateBy { it.id }
        fun topLevel(id: Long?): Long? = id?.let { catById[it]?.parentId ?: it }
        val categoryShares = if (drillCategory == null) {
            rows.groupBy { topLevel(it.src.categoryId) }.map { (id, rs) ->
                val c = id?.let { catById[it] }
                Share(id, c?.name ?: "", c?.icon, c?.color, rs.sumOf { it.amount }, categories.any { it.parentId == id })
            }
        } else {
            rows.filter { topLevel(it.src.categoryId) == drillCategory }.groupBy { it.src.categoryId }.map { (id, rs) ->
                val c = id?.let { catById[it] }
                Share(id, c?.name ?: "", c?.icon, c?.color, rs.sumOf { it.amount }, false)
            }
        }.sortedByDescending { it.amount }

        // Every expense counts, typed by hand too (rent, a 200 EUR fee): its name is what was bought.
        // Receipt items group by their normalised name; the rest by the name as written, case ignored.
        val byItem = rows.groupBy { r ->
            r.src.normalizedName?.takeUnless { it.startsWith("wallet:") }
                ?: r.src.name.trim().lowercase().replace(Regex("\\s+"), " ")
        }.filterKeys { it.isNotEmpty() }
        val topItems = byItem.map { (_, rs) ->
            val sorted = rs.sortedBy { it.src.at }
            val change = if (sorted.size >= 2 && sorted.first().unitPrice > 0) {
                ((sorted.last().unitPrice - sorted.first().unitPrice) * 100 / sorted.first().unitPrice).toInt()
            } else {
                null
            }
            val cat = sorted.last().src.categoryId?.let { catById[it] }
            TopItem(
                sorted.last().src.name.trim(), rs.map { it.src.receiptId }.distinct().size, rs.sumOf { it.amount }, change,
                cat?.icon, cat?.color,
            )
        }

        val byReceipt = rows.groupBy { it.src.receiptId }
        fun titleOf(r: StatItemRow) = ShopNames.clean(r.storeName) ?: r.note ?: catById[r.categoryId ?: -1]?.name ?: r.name
        val shops = byReceipt.values
            .filter { it.first().src.storeName != null || it.first().src.merchantName != null }
            .groupBy { ShopNames.clean(it.first().src.storeName) ?: it.first().src.merchantName!! }
            .map { (name, receipts) -> ShopStat(name, receipts.size, receipts.sumOf { r -> r.sumOf { it.amount } }) }
            .sortedByDescending { it.amount }

        val accById = accounts.associateBy { it.id }
        val accountShares = rows.groupBy { it.src.accountId }.map { (id, rs) ->
            val a = id?.let { accById[it] }
            Share(id, a?.name ?: "", a?.icon, a?.color, rs.sumOf { it.amount }, false)
        }.sortedByDescending { it.amount }

        val cashCard = byReceipt.values.groupBy { rs ->
            val m = rs.first().src.paymentMethod.orEmpty()
            when {
                m.contains("CASH") -> "CASH"
                m.contains("CARD") -> "CARD"
                else -> "OTHER"
            }
        }.map { (k, list) -> k to list.sumOf { r -> r.sumOf { it.amount } } }.sortedByDescending { it.second }

        val weekdays = (1..7).map { dow -> rows.filter { it.date.dayOfWeek.value == dow }.sumOf { it.amount } }
        val grid = Array(7) { LongArray(24) }
        rows.filter { it.src.source != dev.anton.finance.data.db.ReceiptSource.RECURRING }.forEach { r ->
            val t = java.time.Instant.ofEpochMilli(r.src.at).atZone(Time.ZONE)
            grid[t.dayOfWeek.value - 1][t.hour] += r.amount
        }
        val weekHours = grid.map { it.toList() }

        val vat = rows.sumOf { r -> r.src.vatRateBp?.let { bp -> r.amount * bp / (10_000 + bp) } ?: 0 }

        val biggest = byReceipt.map { (id, rs) -> BigPurchase(id, titleOf(rs.first().src), rs.first().src.at, rs.sumOf { it.amount }) }
            .sortedByDescending { it.amount }.take(5)

        val monthly = recurring.filter { !it.paused }.sumOf { r ->
            val perMonth = when (r.frequency) {
                Frequency.MONTHLY -> r.amount.toDouble() / r.interval
                Frequency.WEEKLY -> r.amount * 52.0 / 12 / r.interval
                Frequency.YEARLY -> r.amount / 12.0 / r.interval
                Frequency.EVERY_N_DAYS -> r.amount * 365.0 / 12 / r.interval
            }
            (converter.convert(perMonth.toLong(), r.currency, currency, today) ?: 0)
        }

        return Stats(
            period = period,
            currency = currency,
            total = total,
            previousTotal = prev,
            incomplete = incomplete,
            receipts = receiptsCount,
            dailyAverage = dailyAverage,
            forecast = forecast,
            buckets = buckets(rows, period),
            categories = categoryShares,
            topByCount = topItems.sortedWith(compareByDescending<TopItem> { it.count }.thenByDescending { it.amount }).take(10),
            topByAmount = topItems.sortedByDescending { it.amount }.take(10),
            shops = shops.take(10),
            accounts = accountShares,
            cashVsCard = cashCard,
            weekdays = weekdays,
            weekHours = weekHours,
            vat = vat,
            biggest = biggest,
            subscriptionsMonthly = monthly,
            uncategorizedAmount = rows.filter { it.src.categoryId == null }.sumOf { it.amount },
        )
    }

    /** Columns: days (week, month, custom up to ~2 months) or months (year, longer custom). */
    private fun buckets(rows: List<Row>, period: Period): List<Bucket> {
        val byMonth = period.kind == PeriodKind.YEAR || period.days > 62
        return if (byMonth) {
            val months = generateSequence(YearMonth.from(period.from)) { it.plusMonths(1) }
                .takeWhile { !it.isAfter(YearMonth.from(period.to)) }.toList()
            months.map { m ->
                Bucket(m.month.getDisplayName(java.time.format.TextStyle.SHORT_STANDALONE, java.util.Locale.getDefault()), m.atDay(1), rows.filter { YearMonth.from(it.date) == m }.sumOf { it.amount })
            }
        } else {
            generateSequence(period.from) { it.plusDays(1) }.takeWhile { !it.isAfter(period.to) }.map { d ->
                val label = if (period.kind == PeriodKind.WEEK) {
                    d.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT_STANDALONE, java.util.Locale.getDefault())
                } else {
                    d.dayOfMonth.toString()
                }
                Bucket(label, d, rows.filter { it.date == d }.sumOf { it.amount })
            }.toList()
        }
    }
}
