package dev.anton.finance.autocat

import dev.anton.finance.data.db.ReceiptShopNames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShopKindTest {
    private fun names(store: String? = null, company: String? = null, payment: String? = null) =
        ReceiptShopNames(1, store, company, payment, null)

    @Test
    fun kindComesFromAnyNameThePlaceIsKnownBy() {
        // The tax office only says "Pietra"; the card payment says what it is.
        assertEquals(ShopKind.RESTAURANT, ShopKind.of(names("Pietra", "VINCERIJA D.O.O.", "Pietra Pizzeria & Cocktail Bar")))
        assertEquals(ShopKind.PHARMACY, ShopKind.of(names("Apoteka ogranak BENU 478", "АУ BENU")))
        assertNull(ShopKind.of(names("272 Maxi", "DELHAIZE SERBIA DOO BEOGRAD")))
    }

    @Test
    fun restaurantItemsGoToTheRestaurantCategory() {
        assertEquals("cafes_restaurants.drinks", ShopKind.keyFor(ShopKind.RESTAURANT, "Coca cola zero 0.25"))
        assertEquals("cafes_restaurants.restaurants", ShopKind.keyFor(ShopKind.RESTAURANT, "Mortadella e pistacchi"))
        assertEquals("cafes_restaurants.coffee", ShopKind.keyFor(ShopKind.RESTAURANT, "Espresso"))
        assertEquals("cafes_restaurants.drinks", ShopKind.keyFor(ShopKind.RESTAURANT, "Aperol Spritz"))
        assertEquals("cafes_restaurants.fast_food", ShopKind.keyFor(ShopKind.FAST_FOOD, "Big Mac"))
        assertEquals("entertainment.bars_nightlife", ShopKind.keyFor(ShopKind.BAR, "Nachos"))
        assertNull(ShopKind.keyFor(ShopKind.PHARMACY, "LRP CICAPLAST BALZ.100ML"))
    }

    @Test
    fun pauseFollowsTheProvidersRetryTime() {
        val quota = AiCategorizer.AiException("HTTP 429: limit exceeded... Please retry in 15h4m49.6s.", 429)
        assertEquals(15 * 3_600_000L + 4 * 60_000L + 49_600L, AiCategorizer.pauseAfter(quota))
        assertEquals(3_600_000L, AiCategorizer.pauseAfter(AiCategorizer.AiException("HTTP 429: busy", 429)))
        assertEquals(15 * 60_000L, AiCategorizer.pauseAfter(java.io.IOException("timeout")))
    }
}
