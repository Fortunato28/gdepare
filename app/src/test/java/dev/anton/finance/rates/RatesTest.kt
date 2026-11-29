package dev.anton.finance.rates

import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RatesTest {
    private val fixture = javaClass.classLoader!!.getResource("rates_eur_2026-11-20.json")!!.readText()

    @Test
    fun parsesRealResponse() {
        val r = RatesParser.parse(fixture)
        assertEquals(LocalDate.of(2026, 11, 20), r.date)
        assertEquals(BigDecimal("117.69401979"), r.perEur["RSD"])
        assertEquals(BigDecimal.ONE, r.perEur["EUR"])
        assert(r.perEur.size > 300)
    }

    private val d20 = LocalDate.of(2026, 11, 20)
    private val converter = CurrencyConverter(
        mapOf(
            d20 to mapOf("EUR" to BigDecimal.ONE, "RSD" to BigDecimal("117.5"), "USD" to BigDecimal("1.1")),
            LocalDate.of(2026, 11, 25) to mapOf("EUR" to BigDecimal.ONE, "RSD" to BigDecimal("117.0")),
        ),
    )

    @Test
    fun convertsAtDayRate() {
        // 3,078.88 RSD -> EUR at 117.5 = 26.2032 -> 26.20
        assertEquals(2620L, converter.convert(307888, "RSD", "EUR", d20))
        // cross rate RSD -> USD: 117.50 RSD = 1 EUR = 1.10 USD
        assertEquals(110L, converter.convert(11750, "RSD", "USD", d20))
        assertEquals(500L, converter.convert(500, "EUR", "EUR", d20))
    }

    @Test
    fun fallsBackToNearestEarlierThenLaterDay() {
        assertEquals(LocalDate.of(2026, 11, 25), converter.rateDate(LocalDate.of(2026, 11, 27), "RSD", "EUR"))
        assertEquals(d20, converter.rateDate(LocalDate.of(2026, 11, 22), "RSD", "EUR"))
        // USD only known on the 20th: the 27th falls back to it
        assertEquals(d20, converter.rateDate(LocalDate.of(2026, 11, 27), "RSD", "USD"))
        assertEquals(d20, converter.rateDate(LocalDate.of(2026, 11, 1), "RSD", "EUR"))
    }

    @Test
    fun missingRatesGiveNull() {
        assertNull(converter.convert(100, "THB", "EUR", d20))
        assertNull(converter.convert(100, "RSD", "EUR", LocalDate.of(2025, 1, 1)))
        assertNull(CurrencyConverter.EMPTY.convert(100, "RSD", "EUR", d20))
    }
}
