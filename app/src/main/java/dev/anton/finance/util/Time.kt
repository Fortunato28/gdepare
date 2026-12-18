package dev.anton.finance.util

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * All stored times are UTC epoch millis; everything is displayed in the phone's time zone, so that
 * abroad a payment shows the local time (a Grab ride in Phuket at 17:05, not 11:05 Belgrade time).
 */
object Time {
    val ZONE: ZoneId get() = ZoneId.systemDefault()

    /** The app's language (per-app language setting, else the phone's). */
    fun locale(): Locale = Locale.getDefault()

    private fun f(pattern: String) = DateTimeFormatter.ofPattern(pattern, locale())

    /** "November 2026" / "Ноябрь 2026": stand-alone month name (not the genitive "ноября"), capitalised. */
    fun monthYear(month: YearMonth): String =
        f("LLLL yyyy").format(month).replaceFirstChar { it.titlecase(locale()) }

    private val timeFormat = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

    fun localDate(epochMillis: Long): LocalDate =
        Instant.ofEpochMilli(epochMillis).atZone(ZONE).toLocalDate()

    fun yearMonth(epochMillis: Long): YearMonth = YearMonth.from(localDate(epochMillis))

    fun formatDay(date: LocalDate): String = f("EEE, d MMM yyyy").format(date)

    /** "Fri, 27 Nov"; the year only if it is not the current one. */
    fun formatDayShort(date: LocalDate): String =
        if (date.year == today().year) f("EEE, d MMM").format(date) else formatDay(date)

    fun formatMonth(month: YearMonth): String = monthYear(month)

    fun formatTime(epochMillis: Long): String =
        timeFormat.format(Instant.ofEpochMilli(epochMillis).atZone(ZONE))

    /** Epoch millis for [date] at [time], both in the phone's time zone. */
    fun toEpochMillis(date: LocalDate, time: LocalTime): Long =
        date.atTime(time).atZone(ZONE).toInstant().toEpochMilli()

    /** Material DatePicker works with UTC-midnight millis; convert them to a calendar date. */
    fun datePickerMillisToDate(millis: Long): LocalDate =
        Instant.ofEpochMilli(millis).atZone(ZoneId.of("UTC")).toLocalDate()

    fun dateToDatePickerMillis(date: LocalDate): Long =
        date.atStartOfDay(ZoneId.of("UTC")).toInstant().toEpochMilli()

    fun today(): LocalDate = LocalDate.now(ZONE)

    fun nowTime(): LocalTime = LocalTime.now(ZONE).withNano(0)
}
