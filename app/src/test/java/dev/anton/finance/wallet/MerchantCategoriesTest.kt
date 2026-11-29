package dev.anton.finance.wallet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MerchantCategoriesTest {
    @Test
    fun guesses() {
        assertEquals("Groceries", MerchantCategories.guessName("MAXI 272"))
        assertEquals("Sports nutrition", MerchantCategories.guessName("PROTEINI.SI SHOP USCE"))
        assertEquals("Training", MerchantCategories.guessName("SPORTSKA AKADEMIJA KOCOV"))
        assertEquals("Fuel", MerchantCategories.guessName("NIS PETROL BS 123"))
        assertEquals("Groceries", MerchantCategories.guessName("7-ELEVEN PATONG"))
        assertEquals("Food delivery", MerchantCategories.guessName("WOLT.COM"))
        // short keys only as whole words
        assertNull(MerchantCategories.guessName("PETAR DOO"))
        assertNull(MerchantCategories.guessName("NISKA BANJA KIOSK"))
    }

    @Test
    fun normalizesNumbersAway() {
        assertEquals(MerchantCategories.rulePattern("MAXI 272"), MerchantCategories.rulePattern("Maxi 105"))
    }
}
