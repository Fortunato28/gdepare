package dev.anton.finance.autocat

import dev.anton.finance.data.db.ReceiptShopNames
import dev.anton.finance.wallet.MerchantCategories

/**
 * What kind of place a receipt is from, when it decides the category better than the product does:
 * a cola in a pizzeria is a restaurant drink, not groceries; anything without a guess in a
 * pharmacy is a pharmacy purchase. [hint] is the word given to the AI (never the shop's name).
 */
enum class ShopKind(val hint: String) {
    RESTAURANT("restaurant"),
    FAST_FOOD("fast food place"),
    CAFE("cafe"),
    DELIVERY("food delivery"),
    BAR("bar"),
    PHARMACY("pharmacy"),
    ;

    companion object {
        private val byGuess = mapOf(
            "Restaurants" to RESTAURANT,
            "Fast food" to FAST_FOOD,
            "Coffee" to CAFE,
            "Food delivery" to DELIVERY,
            "Bars & nightlife" to BAR,
            "Pharmacy" to PHARMACY,
        )

        /**
         * From every name the shop is known by. The card payment's name usually says most
         * ("Pietra Pizzeria & Cocktail Bar" where the tax office only has "Pietra").
         */
        /**
         * The first name the shop dictionary knows decides; a delivery service (Wolt, Glovo: the card
         * payment's or the company's name) only when no other name is known. "Wolt market" is a grocery
         * shop, a restaurant's receipt brought by Wolt is a restaurant's.
         */
        /** The shop dictionary knows one of the names (a shop, if [of] gives no kind): no need to ask the AI. */
        fun known(names: ReceiptShopNames): Boolean =
            listOf(names.payment, names.store, names.note, names.company).any { n -> n?.let(MerchantCategories::guessName) != null }

        fun of(names: ReceiptShopNames): ShopKind? {
            val guesses = listOf(names.payment, names.store, names.note, names.company)
                .mapNotNull { n -> n?.let(MerchantCategories::guessName) }
            val chosen = guesses.firstOrNull { byGuess[it] != DELIVERY } ?: guesses.firstOrNull()
            return chosen?.let(byGuess::get)
        }

        private val coffeeWords = Regex(
            """(?iu)\b(espres+o|kafa|kafe|coffee|cappuc+ino|kapu[cč]ino|latte|macchiato|makijato|americano|flat white|nescafe|turska kafa|domaća kafa)""",
        )
        private val drinkWords = Regex(
            """(?iu)\b(coca|cola|pepsi|sprite|fanta|schweppes|tonic|tonik|voda|water|rosa|knjaz|sok|juice|limunad|lemonad|cedevita|guarana|red ?bull|ice ?tea|ledeni|čaj|caj|tea|pivo|beer|lager|jelen|lav|zaječarsk|nik[sš]i[cć]|heineken|tuborg|vino|wine|prosecco|spritz|aperol|negroni|mojito|koktel|cocktail|margarita|rakij|šljivovic|sljivovic|gin|vodka|whisk|viski|rum|tequila|j[aä]ger|liker|campari|martini|shot)""",
        )

        /**
         * The kind of place as kept with catalog entries and AI answers whose category depends on it:
         * "restaurant", "fast_food", "cafe", "delivery", "bar"; "" for a shop (a pharmacy too: there the
         * product decides).
         */
        fun place(kind: ShopKind?): String = when (kind) {
            null, PHARMACY -> ""
            else -> kind.name.lowercase()
        }

        fun isCoffee(name: String) = coffeeWords.containsMatchIn(MerchantCategories.normalize(name))

        fun isDrink(name: String): Boolean {
            val key = ProductDictionary.keyFor(name)
            return key == "groceries.drinks" || key == "groceries.alcohol" || drinkWords.containsMatchIn(MerchantCategories.normalize(name))
        }

        /** Category key for an item from this kind of place, or null when the product itself should decide. */
        fun keyFor(kind: ShopKind, itemName: String): String? = when (kind) {
            DELIVERY -> "cafes_restaurants.food_delivery"
            BAR -> "entertainment.bars_nightlife"
            PHARMACY -> null
            RESTAURANT, FAST_FOOD, CAFE -> when {
                isCoffee(itemName) -> "cafes_restaurants.coffee"
                isDrink(itemName) -> "cafes_restaurants.drinks"
                kind == FAST_FOOD -> "cafes_restaurants.fast_food"
                kind == CAFE -> "cafes_restaurants.coffee"
                else -> "cafes_restaurants.restaurants"
            }
        }
    }
}
