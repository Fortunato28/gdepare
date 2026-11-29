package dev.anton.finance.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MoneyTest {
    @Test
    fun parsesPlainAndDecimal() {
        assertEquals(123400L, Money.parse("1234"))
        assertEquals(123450L, Money.parse("1234.5"))
        assertEquals(123456L, Money.parse("1234,56"))
        assertEquals(50L, Money.parse(".5"))
        assertEquals(100L, Money.parse("1."))
    }

    @Test
    fun parsesGrouping() {
        assertEquals(123456L, Money.parse("1,234.56"))
        assertEquals(123456L, Money.parse("1.234,56"))
        assertEquals(123400L, Money.parse("1 234"))
        assertEquals(123400L, Money.parse("1.234"))
        assertEquals(123400L, Money.parse("1,234"))
        assertEquals(123456700L, Money.parse("1,234,567"))
    }

    @Test
    fun rejectsInvalid() {
        assertNull(Money.parse(""))
        assertNull(Money.parse("abc"))
        assertNull(Money.parse("-5"))
        assertNull(Money.parse("1.2345"))
        assertNull(Money.parse("."))
    }

    @Test
    fun formats() {
        assertEquals("0 RSD", Money.format(0))
        assertEquals("1,234 RSD", Money.format(123400))
        assertEquals("1,234.50 RSD", Money.format(123450))
        assertEquals("0.05 RSD", Money.format(5))
        assertEquals("-1,000,000.01 RSD", Money.format(-100000001))
    }
}
