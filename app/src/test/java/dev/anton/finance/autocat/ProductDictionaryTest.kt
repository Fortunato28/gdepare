package dev.anton.finance.autocat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProductDictionaryTest {
    private fun k(name: String) = ProductDictionary.keyFor(name)

    @Test
    fun serbianLatinAndCyrillic() {
        assertEquals("groceries.fish_seafood", k("Dimljeni losos slajs 100g"))
        assertEquals("groceries.bread_bakery", k("ХЛЕБ БЕЛИ 500Г"))
        assertEquals("groceries.sweets_snacks", k("Čokolada mlečna Milka 80g"))
        assertEquals("groceries.dairy_eggs", k("Mleko čokoladno 0.5l"))
        assertEquals("groceries.dairy_eggs", k("Kisela pavlaka 20% mm"))
        assertEquals("groceries.drinks", k("Kisela voda Knjaz 1.5l"))
        assertEquals("groceries.vegetables", k("Beli luk"))
        assertEquals("groceries.drinks", k("Sirup malina"))
        assertEquals("groceries.dairy_eggs", k("Sir gauda"))
        assertEquals("groceries.sweets_snacks", k("Čajna peciva"))
        assertEquals("groceries.alcohol", k("Pivo Jelen 0.5l lim"))
        assertEquals("personal_care.cosmetics", k("Pasta za zube Colgate"))
        assertEquals("household_supplies.cleaning", k("Deterdžent za sudove Fairy"))
        assertEquals("household_supplies.laundry", k("Deterdžent Persil 2kg"))
        assertEquals("groceries.spices_oils", k("So morska 1kg"))
    }

    @Test
    fun sportsNutritionIsTraining() {
        assertEquals("training.sports_nutrition", k("Ostrovit Supreme Pure Creatine, 300g"))
        assertEquals("training.sports_nutrition", k("Whey protein vanilla"))
    }

    @Test
    fun unknownStaysUnknown() {
        assertNull(k("XYZ 123"))
        assertNull(k("Soja ljuspice")) // "so" (salt) only as a whole word
    }
}
