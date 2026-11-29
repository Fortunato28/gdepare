package dev.anton.finance.wallet

import java.util.Locale

/**
 * Guessing a category from the merchant name of a card payment.
 * Names are normalized ("MAXI 272" and "Maxi 105" -> "maxi"); the dictionary maps name fragments to
 * starter category names (most specific first). Used only when there is no receipt.
 */
object MerchantCategories {
    fun normalize(merchant: String): String =
        dev.anton.finance.util.SerbianScript.toLatin(merchant).lowercase(Locale.ROOT)
            .replace(Regex("""[^\p{L}&+ ]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()

    /** Pattern stored in item.normalizedName / category_rules for wallet expenses. */
    fun rulePattern(merchant: String) = "wallet:" + normalize(merchant)

    private val dictionary: List<Pair<String, String>> = listOf(
        // sports nutrition before generic shop words
        "protein" to "Sports nutrition", "suplement" to "Sports nutrition",
        // groceries
        "maxi" to "Groceries", "idea" to "Groceries", "lidl" to "Groceries", "tempo" to "Groceries",
        "univerexport" to "Groceries", "roda" to "Groceries", "mercator" to "Groceries", "aman" to "Groceries",
        "gomex" to "Groceries", "dis market" to "Groceries", "shop&go" to "Groceries", "spar" to "Groceries",
        "billa" to "Groceries", "carrefour" to "Groceries", "aldi" to "Groceries", "kaufland" to "Groceries",
        "tesco" to "Groceries", "big c" to "Groceries", "tops" to "Groceries", "family mart" to "Groceries",
        "familymart" to "Groceries", "lotus" to "Groceries", "makro" to "Groceries", "eleven" to "Groceries",
        "supermarket" to "Groceries", "market" to "Groceries", "pekara" to "Bread & bakery", "bakery" to "Bread & bakery",
        // pharmacy, care
        "apoteka" to "Pharmacy", "pharmacy" to "Pharmacy", "benu" to "Pharmacy", "jankovic" to "Pharmacy",
        "boots" to "Pharmacy", "lilly" to "Personal care", "dm drogerie" to "Personal care", "douglas" to "Cosmetics",
        "sephora" to "Cosmetics", "frizer" to "Hairdresser", "barber" to "Hairdresser", "salon" to "Hairdresser",
        // transport
        "nis" to "Fuel", "petrol" to "Fuel", "omv" to "Fuel", "shell" to "Fuel", "lukoil" to "Fuel",
        "gazprom" to "Fuel", "ptt" to "Fuel", "esso" to "Fuel", "uber" to "Taxi", "yandex" to "Taxi",
        "cargo" to "Taxi", "bolt" to "Taxi", "naxi" to "Taxi", "taxi" to "Taxi", "grab" to "Taxi",
        "parking" to "Parking", "parkiral" to "Parking", "gsp" to "Public transport", "bus plus" to "Public transport",
        "srbijavoz" to "Public transport", "bts" to "Public transport", "mrt" to "Public transport",
        // food out
        "wolt" to "Food delivery", "glovo" to "Food delivery", "foodpanda" to "Food delivery",
        "mcdonald" to "Fast food", "kfc" to "Fast food", "burger" to "Fast food", "subway" to "Fast food",
        "pizza" to "Fast food", "starbucks" to "Coffee", "coffee" to "Coffee", "caffe" to "Coffee",
        "cafe" to "Coffee", "kafe" to "Coffee", "restoran" to "Restaurants", "restaurant" to "Restaurants",
        "kafana" to "Restaurants", "pizzeria" to "Restaurants", "trattoria" to "Restaurants", "osteria" to "Restaurants",
        "cocktail" to "Bars & nightlife", "bistro" to "Restaurants", "grill" to "Restaurants", "pub" to "Bars & nightlife",
        "club" to "Bars & nightlife",
        // training, fun
        "gym" to "Training", "fitness" to "Training", "teretana" to "Training", "sportsk" to "Training",
        "yoga" to "Training", "crossfit" to "Training", "cineplexx" to "Cinema", "cinestar" to "Cinema",
        "cinema" to "Cinema", "bioskop" to "Cinema",
        // shopping
        "zara" to "Clothing", "h&m" to "Clothing", "reserved" to "Clothing", "waikiki" to "Clothing",
        "bershka" to "Clothing", "pull&bear" to "Clothing", "gigatron" to "Electronics",
        "tehnomanija" to "Electronics", "winwin" to "Electronics", "ikea" to "Furniture", "jysk" to "Furniture",
        "pevex" to "Repairs", "bauhaus" to "Repairs", "obi" to "Repairs",
        // services
        "netflix" to "Subscriptions", "spotify" to "Subscriptions", "youtube" to "Subscriptions",
        "google" to "Subscriptions", "apple com" to "Subscriptions", "openai" to "Subscriptions",
        "chatgpt" to "Subscriptions", "yettel" to "Phone & internet", "telenor" to "Phone & internet",
        "mts" to "Phone & internet", "sbb" to "Phone & internet", "hotel" to "Travel", "airbnb" to "Travel",
        "booking" to "Travel", "air serbia" to "Travel", "wizz" to "Travel", "ryanair" to "Travel",
        "airasia" to "Travel", "infostan" to "Utilities", "eps" to "Electricity", "vodovod" to "Water",
        "stomatolog" to "Dentist", "dental" to "Dentist", "klinika" to "Doctor", "clinic" to "Doctor",
        "hospital" to "Doctor", "zoo" to "Pets", "pet" to "Pets",
    )

    /**
     * Starter category name for a merchant, or null. Short keys (up to 4 letters, e.g. "nis", "pet")
     * match whole words only; longer ones also match the start of a word ("sportsk" -> "sportska").
     */
    fun guessName(merchant: String): String? {
        val words = " " + normalize(merchant) + " "
        return dictionary.firstOrNull { (key, _) ->
            words.contains(" $key ") || (key.length > 4 && words.contains(" $key"))
        }?.second
    }
}
