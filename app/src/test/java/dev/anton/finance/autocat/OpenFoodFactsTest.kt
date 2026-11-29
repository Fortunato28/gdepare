package dev.anton.finance.autocat

import org.junit.Assert.assertEquals
import org.junit.Test

class OpenFoodFactsTest {
    @Test
    fun mostSpecificTagWins() {
        // Real tags of products from my receipts.
        assertEquals("groceries.sauces_canned", OpenFoodFacts.keyFor(listOf("en:pestos", "en:cooking-sauces", "en:green-pestos")))
        assertEquals("groceries.fish_seafood", OpenFoodFacts.keyFor(listOf("en:canned-tunas", "en:tuna-chunks", "en:Tunjevina")))
        assertEquals("groceries.sweets_snacks", OpenFoodFacts.keyFor(listOf("en:biscuits-and-cakes", "en:biscuits-and-crackers", "en:biscuits")))
        assertEquals("groceries.dairy_eggs", OpenFoodFacts.keyFor(listOf("en:beverages", "en:dairy-drinks", "en:flavoured-milks", "en:chocolate-milks")))
        assertEquals("groceries.alcohol", OpenFoodFacts.keyFor(listOf("en:beverages", "en:alcoholic-beverages", "en:beers")))
    }
}
