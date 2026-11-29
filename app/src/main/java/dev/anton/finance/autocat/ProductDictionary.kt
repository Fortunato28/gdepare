package dev.anton.finance.autocat

import dev.anton.finance.util.SerbianScript
import java.util.Locale

/**
 * Built-in offline dictionary: word stems of product names -> stable category key.
 *
 * Serbian (Latin; Cyrillic is converted first, diacritics dropped: "čokolada" -> "cokolada") and English.
 * A stem matches a word that starts with it; a stem ending in "=" must be the whole word ("so=" is salt,
 * not "soja"). The first word of the name that matches decides (Serbian receipts name the product type
 * first: "Mleko čokoladno" is milk, "Čokolada mlečna" is chocolate); within a word, the longest stem wins
 * ("sirup" beats "sir").
 */
object ProductDictionary {
    private const val MEAT = "groceries.meat"
    private const val FISH = "groceries.fish_seafood"
    private const val DAIRY = "groceries.dairy_eggs"
    private const val FRUIT = "groceries.fruits"
    private const val VEG = "groceries.vegetables"
    private const val BREAD = "groceries.bread_bakery"
    private const val SWEETS = "groceries.sweets_snacks"
    private const val DRINKS = "groceries.drinks"
    private const val ALCOHOL = "groceries.alcohol"
    private const val GRAINS = "groceries.grains_pasta"
    private const val CANNED = "groceries.sauces_canned"
    private const val SPICES = "groceries.spices_oils"
    private const val FROZEN = "groceries.frozen_food"
    private const val SPORTS = "training.sports_nutrition"
    private const val CLEANING = "household_supplies.cleaning"
    private const val PAPER = "household_supplies.paper_disposables"
    private const val LAUNDRY = "household_supplies.laundry"
    private const val COSMETICS = "personal_care.cosmetics"
    private const val PHARMACY = "pharmacy"
    private const val PETS = "pets"
    private const val FUEL = "transport.fuel"
    private const val PARKING = "transport.parking"
    private const val ELECTRONICS = "electronics"
    private const val CLOTHING = "clothing"
    private const val TRAINING = "training"

    private val entries: Map<String, List<String>> = mapOf(
        MEAT to listOf(
            "meso", "mesa=", "pilet", "pileci", "pilec", "curet", "cureci", "svinj", "junet", "junec", "jagnjet",
            "teletin", "telec", "mleveno", "kobasic", "slanin", "sunk", "prsut", "kulen", "salam", "pecenic",
            "hrenovk", "virsl", "cevap", "pljeskav", "batak", "karabatak", "krilc", "vrat=", "kare=", "rebarc",
            "chicken", "beef", "pork", "turkey", "ham=", "bacon", "sausage", "mince",
        ),
        FISH to listOf(
            "losos", "tuna", "tunj", "riba", "ribe=", "ribl", "pastrmk", "oslic", "skus", "sardin", "skamp",
            "lignj", "hobotnic", "dagnj", "harin", "bakalar", "saran", "smudj", "orad", "brancin", "inc=",
            "salmon", "fish", "shrimp", "prawn", "cod=", "mackerel",
        ),
        DAIRY to listOf(
            "mleko", "mleka=", "jogurt", "kefir", "pavlak", "kajmak", "sir=", "sira=", "sirni", "mladi sir", "kisela pavlaka",
            "maslac", "mocarel", "gauda", "edamer", "feta", "rikot", "parmezan", "ementaler", "trapist",
            "jaja", "jaje", "skyr", "milk", "cheese", "butter", "yogurt", "yoghurt", "egg=", "eggs", "cream=",
        ),
        FRUIT to listOf(
            "jabuk", "banan", "pomorand", "mandarin", "limun", "grozdj", "jagod", "malin", "borovnic", "krusk",
            "breskv", "kajsij", "sljiv", "lubenic", "dinj", "ananas", "kivi", "avokad", "smokv", "visnj",
            "tresnj", "grejp", "limet", "ribizl", "nar=", "nektarin", "apple", "orange", "lemon", "berries",
            "strawberr", "grape",
        ),
        VEG to listOf(
            "paradajz", "krastav", "paprika=", "babur", "luk=", "luka=", "krompir", "sargarep", "kupus", "salat",
            "spanac", "brokol", "karfiol", "tikvic", "patlidzan", "pecurk", "sampinjon", "rotkvic", "cvekl",
            "celer", "persun", "mirodij", "praziluk", "blitva", "rukola", "zelen=", "tomato", "potato", "onion",
            "cucumber", "carrot", "lettuce", "mushroom", "pepper=",
        ),
        BREAD to listOf(
            "hleb", "hlep", "pecivo", "kifl", "burek", "pogac", "lepinj", "tost", "kroasan", "zemick", "baget",
            "pita=", "kajzerica", "bread", "bun=", "croissant", "bagel",
        ),
        SWEETS to listOf(
            "cokolad", "cok=", "bombon", "keks", "kolac", "torta", "sladoled", "cips", "grickalic", "smoki",
            "flips", "stapic", "kikiriki", "badem", "orah", "lesnik", "indijsk", "semenk", "vafl", "napolitank",
            "cajn", "bananic", "plazma", "milka", "kinder", "snickers", "twix", "bajader", "krem=", "nutella",
            "eurokrem", "puding", "med=", "chocolate", "cookie", "biscuit", "chips", "candy", "crisps", "ice cream",
        ),
        DRINKS to listOf(
            "voda", "vode=", "mineraln", "kisela voda", "sok=", "sokovi", "nektar", "cola", "coca", "pepsi", "fanta",
            "sprite", "schweppes", "energet", "redbull", "red bull", "monster", "caj=", "kafa", "kafe", "nescafe",
            "espreso", "limunad", "ledeni", "sirup", "jupi", "water", "juice", "coffee", "tea=", "lemonade", "soda",
        ),
        ALCOHOL to listOf(
            "pivo", "piva=", "vino", "vina=", "vinjak", "rakij", "sljivovic", "vodk", "viski", "whisk", "dzin",
            "gin=", "rum=", "liker", "pelinkovac", "jager", "jelen", "heineken", "nikšićko", "niksick", "zajecarsk",
            "tuborg", "carlsberg", "beer", "wine", "prosecco", "sampanj",
        ),
        GRAINS to listOf(
            "testenin", "spaget", "makaron", "pirinac", "pirinc", "riza=", "brasno", "ovsen", "pahuljic", "musli",
            "corn flakes", "palent", "kus=", "kinoa", "heljd", "griz", "penne", "fusil", "lazanj", "rezanc",
            "rice", "pasta", "flour", "oats", "noodle", "cereal",
        ),
        CANNED to listOf(
            "kecap", "majonez", "senf", "pelat", "pesto", "sos=", "konzerv", "pasteta", "ajvar", "dzem",
            "marmelad", "kompot", "kukuruz", "grasak", "pasulj", "masline", "kiseli=", "tursija", "ketchup",
            "mayonnaise", "mustard", "sauce", "jam=", "beans",
        ),
        SPICES to listOf(
            "so=", "sol=", "ulje", "maslinovo", "biber", "zacin", "vegeta", "origano", "cimet", "secer",
            "sirce", "kvasac", "vanilin", "prasak", "bosiljak", "lovor", "kari=", "salt", "sugar", "oil=",
            "vinegar", "spice",
        ),
        FROZEN to listOf("smrznut", "zamrznut", "pomfrit", "pica=", "pizza", "frozen"),
        SPORTS to listOf(
            "creatin", "kreatin", "protein", "whey", "bcaa", "gainer", "preworkout", "amino", "izolat", "isolate",
            "kazein", "casein", "glutamin", "karnitin", "carnitine", "elektrolit",
        ),
        CLEANING to listOf(
            "deterdzent za sudove", "sredstvo", "cistac", "domestos", "sundjer", "krpa", "krpe=", "fairy",
            "cif=", "vim=", "jar=", "izbeljiv", "osvezivac", "kesa za smece", "dezinfek", "cleaner", "sponge",
        ),
        PAPER to listOf(
            "papir", "salvet", "ubrus", "maramic", "kesa", "kese=", "kesic", "folija", "vrecic", "tanjir",
            "casa=", "case=", "paper", "napkin", "tissue", "bag=",
        ),
        LAUNDRY to listOf("deterdzent", "omeksivac", "persil", "ariel", "lenor", "ves=", "laundry", "detergent"),
        COSMETICS to listOf(
            "sampon", "regenerator", "tus=", "dezodor", "zub", "pasta za zube", "cetkic", "krema=", "losion", "sapun", "brijac",
            "pena=", "uloske", "tampon", "parfem", "maskar", "karmin", "shampoo", "soap", "toothpaste", "deodorant",
            "lotion",
        ),
        PHARMACY to listOf(
            "brufen", "paracetamol", "aspirin", "vitamin", "kapi=", "tablet", "flaster", "andol", "kafetin",
            "probiot", "magnezij", "magnesium", "ibuprofen", "omega",
        ),
        PETS to listOf("pse=", "psa=", "macke", "macak", "pedigree", "whiskas", "felix", "friskies", "posip", "dog=", "cat="),
        FUEL to listOf("benzin", "dizel", "eurodizel", "bmb", "gorivo", "lpg", "autogas", "fuel", "petrol", "diesel"),
        PARKING to listOf("parking"),
        ELECTRONICS to listOf("kabl", "punjac", "slusalic", "baterij", "usb", "charger", "cable", "battery"),
        CLOTHING to listOf("majic", "carap", "pantalon", "jakna", "duks", "patike", "cipel", "gace", "shirt", "socks"),
        TRAINING to listOf("clanarin", "teretan", "gym=", "fitnes", "fitness", "trening", "mesec="),
    )

    /** (stem, exact, key), longest first. Multi-word stems are matched against the whole name. */
    private val stems: List<Triple<String, Boolean, String>> = entries.flatMap { (key, list) ->
        list.map { s -> if (s.endsWith("=")) Triple(s.dropLast(1), true, key) else Triple(s, false, key) }
    }.sortedByDescending { it.first.length }

    /** Lower-case Latin without diacritics, letters and digits only. */
    fun simplify(name: String): String =
        SerbianScript.toLatin(name).lowercase(Locale.ROOT)
            .replace("đ", "dj").replace('č', 'c').replace('ć', 'c').replace('š', 's').replace('ž', 'z')
            .replace(Regex("[^a-z0-9]+"), " ").trim()

    /** Stable category key for a product name, or null if the dictionary does not know it. */
    fun keyFor(name: String): String? {
        val text = simplify(name)
        if (text.isEmpty()) return null
        // Multi-word entries first ("deterdzent za sudove" is cleaning, not laundry).
        stems.firstOrNull { (s, _, _) -> ' ' in s && " $text ".contains(" $s") }?.let { return it.third }
        text.split(' ').forEach { word ->
            if (word.length < 2 || word.all(Char::isDigit)) return@forEach
            stems.firstOrNull { (s, exact, _) -> ' ' !in s && if (exact) word == s else word.startsWith(s) }
                ?.let { return it.third }
        }
        return null
    }
}
