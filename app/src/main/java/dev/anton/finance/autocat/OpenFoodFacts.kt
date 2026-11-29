package dev.anton.finance.autocat

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Open Food Facts (openfoodfacts.org): free open database of food products by barcode, no key.
 * Only the barcode is sent. Its category tags go from general to specific
 * ("en:beverages", ..., "en:chocolate-milks"); the most specific one we can map decides.
 */
class OpenFoodFacts(
    private val client: OkHttpClient = OkHttpClient.Builder().callTimeout(20, TimeUnit.SECONDS).build(),
    private val baseUrl: String = "https://world.openfoodfacts.org",
) {
    data class Answer(val found: Boolean, val productName: String?, val tags: List<String>, val raw: String)

    /** Null on network trouble (try again later); found=false if the barcode is unknown. */
    fun lookup(gtin: String): Answer? {
        val request = Request.Builder()
            .url("$baseUrl/api/v2/product/$gtin.json?fields=product_name,categories_tags")
            // Open Food Facts asks apps to identify themselves; no personal data.
            .header("User-Agent", "GdePare/1.0 (Android; open-source expense tracker)")
            .build()
        return try {
            client.newCall(request).execute().use { r ->
                if (r.code == 404) return Answer(false, null, emptyList(), "")
                if (!r.isSuccessful) return null
                val raw = r.body.string()
                val json = Json.parseToJsonElement(raw) as? JsonObject ?: return null
                val product = json["product"] as? JsonObject
                if (json["status"]?.jsonPrimitive?.intOrNull != 1 || product == null) return Answer(false, null, emptyList(), raw)
                val tags = (product["categories_tags"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
                Answer(true, product["product_name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }, tags, raw)
            }
        } catch (e: IOException) {
            null
        } catch (e: RuntimeException) {
            null
        }
    }

    companion object {
        /** OFF tag (without "en:") -> stable category key. Checked from the most specific tag. */
        private val tagMap: List<Pair<Regex, String>> = listOf(
            "protein-powders|bodybuilding|sports-nutrition|dietary-supplements-for-sport" to "training.sports_nutrition",
            "pet-food|dog-food|cat-food" to "pets",
            "alcoholic-beverages|beers|wines|spirits|liqueurs|ciders" to "groceries.alcohol",
            "dairy-drinks|milks|flavoured-milks|cheeses|yogurts|dairies|butters|creams|eggs|kefir" to "groceries.dairy_eggs",
            "fishes|fish|seafood|tunas|salmons|canned-fishes|sardines|shrimps" to "groceries.fish_seafood",
            "meats|hams|sausages|poultry|chickens|beef|pork|salamis" to "groceries.meat",
            "frozen-foods|frozen" to "groceries.frozen_food",
            "chocolates|confectioneries|candies|biscuits|cakes|sweet-snacks|salty-snacks|chips|crisps|nuts|snacks|ice-creams|desserts|spreads|honeys" to "groceries.sweets_snacks",
            "breads|bakery|viennoiseries|pastries" to "groceries.bread_bakery",
            "waters|juices|sodas|soft-drinks|coffees|teas|energy-drinks|beverages|plant-based-milks" to "groceries.drinks",
            "pastas|rices|flours|breakfast-cereals|cereals|buckwheat|groats|grains|legumes-and-their-products" to "groceries.grains_pasta",
            "sauces|pestos|condiments|canned|jams|ketchup|mayonnaises|mustards|pickles" to "groceries.sauces_canned",
            "oils|vegetable-oils|olive-oils|salts|sugars|spices|vinegars|baking" to "groceries.spices_oils",
            "fruits|fresh-fruits" to "groceries.fruits",
            "vegetables|fresh-vegetables|potatoes|mushrooms" to "groceries.vegetables",
        ).map { (p, k) -> Regex("^($p)$|-($p)$") to k }

        fun keyFor(tags: List<String>): String? {
            tags.asReversed().forEach { t ->
                val tag = t.substringAfter(':').lowercase()
                tagMap.firstOrNull { (re, _) -> re.containsMatchIn(tag) }?.let { return it.second }
            }
            // Untranslated tags ("en:Tunjevina"): try the dictionary on them.
            tags.asReversed().forEach { t -> ProductDictionary.keyFor(t.substringAfter(':'))?.let { return it } }
            return null
        }
    }
}
