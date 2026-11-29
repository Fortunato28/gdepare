package dev.anton.finance.autocat

import dev.anton.finance.data.db.CategorizeDao
import dev.anton.finance.data.db.ItemToCategorize
import dev.anton.finance.data.db.ProductDao
import dev.anton.finance.data.db.ProductEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Gives every item without a category a guessed one (source AUTO, shown with a mark).
 * Layers, each only for what the earlier ones left:
 * 1. my rules (applied when items are created);
 * 2. built-in [ProductDictionary] (offline);
 * 3. (later) the shared GdePare catalog;
 * 4. [OpenFoodFacts] by barcode (its product name also goes through the dictionary);
 * 5. AI, if switched on (only product names are sent).
 * Answers from 4 and 5 are cached in `products`, so the same product is never looked up twice.
 * Never touches items with a category: rules and my own choices always win.
 */
class AutoCategorizer(
    private val dao: CategorizeDao,
    private val products: ProductDao,
    private val off: OpenFoodFacts,
    private val ai: AiCategorizer,
    private val aiSettings: AiSettings,
    private val catalog: SharedCatalog? = null,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val mutex = Mutex()

    /** Returns how many items got a category. Safe to call often; runs one at a time. */
    suspend fun run(online: Boolean = true): Int = mutex.withLock {
        withContext(Dispatchers.IO) {
            val keyCache = HashMap<String, Long?>()
            suspend fun categoryFor(key: String): Long? = keyCache.getOrPut(key) {
                // A missing or archived subcategory falls back to its parent.
                dao.categoryByKey(key) ?: key.substringBeforeLast('.', "").takeIf { it.isNotEmpty() }?.let { dao.categoryByKey(it) }
            }
            var done = 0
            suspend fun apply(item: ItemToCategorize, key: String?): Boolean {
                val category = key?.let { categoryFor(it) } ?: return false
                dao.setAuto(item.id, category)
                done++
                return true
            }

            if (online) runCatching { catalog?.refreshIfOld() }
            val left = mutableListOf<ItemToCategorize>()
            for (item in dao.uncategorizedItems()) {
                if (apply(item, ProductDictionary.keyFor(item.name))) continue
                // Shared catalog: by barcode, then by name.
                val fromCatalog = item.gtin?.let { products.byGtin(it, "CATALOG") }
                    ?: item.normalizedName?.let { products.byName(it, "CATALOG") }
                if (apply(item, fromCatalog?.categoryKey)) continue
                left += item
            }

            // Open Food Facts by barcode (cached; a miss is cached too).
            val afterOff = mutableListOf<ItemToCategorize>()
            for (item in left) {
                val gtin = item.gtin?.takeIf { it.length in 8..14 && it.all(Char::isDigit) }
                if (gtin == null) { afterOff += item; continue }
                var cached = products.byGtin(gtin, "OFF")
                if (cached == null && online) {
                    val answer = off.lookup(gtin)
                    if (answer != null) {
                        val key = OpenFoodFacts.keyFor(answer.tags) ?: answer.productName?.let(ProductDictionary::keyFor)
                        cached = ProductEntity(
                            gtin = gtin, normalizedName = item.normalizedName, source = "OFF", categoryKey = key,
                            productName = answer.productName, payload = answer.raw.take(20_000).ifEmpty { null }, updatedAt = now(),
                        )
                        products.insert(cached)
                    }
                }
                if (!apply(item, cached?.categoryKey)) afterOff += item
            }
            // A one-item receipt named after the shop ("Sportska akademija"): guess by the shop name.
            val iterator = afterOff.iterator()
            while (iterator.hasNext()) {
                val item = iterator.next()
                if (item.itemCount != 1) continue
                val name = dev.anton.finance.wallet.MerchantCategories.guessName(item.name) ?: continue
                val category = dao.categoryByName(name) ?: continue
                dao.setAuto(item.id, category)
                done++
                iterator.remove()
            }

            // AI for the rest, by name: cached answers first, then one request per batch of new names.
            if (aiSettings.enabled) {
                val ask = LinkedHashMap<String, MutableList<ItemToCategorize>>()
                for (item in afterOff) {
                    val name = item.normalizedName ?: continue
                    val cached = products.byName(name, "AI")
                    if (cached != null) apply(item, cached.categoryKey) else ask.getOrPut(name) { mutableListOf() } += item
                }
                if (ask.isNotEmpty() && online) {
                    val categories = dao.keyedCategories().map { it.categoryKey to it.label }
                    var asked = 0
                    try {
                        ask.entries.chunked(AiCategorizer.BATCH).forEach { batch ->
                            val answers = ai.categorize(batch.map { it.value.first().name }, categories)
                            batch.forEachIndexed { i, (name, items) ->
                                val key = answers[i]
                                products.insert(ProductEntity(normalizedName = name, source = "AI", categoryKey = key, productName = items.first().name, updatedAt = now()))
                                items.forEach { apply(it, key) }
                                catalog?.queue(name, items.firstNotNullOfOrNull { it.gtin }, key, "ai")
                                asked++
                            }
                        }
                        aiSettings.lastStatus = "OK: $asked product(s) asked"
                    } catch (e: Exception) {
                        aiSettings.lastStatus = "Error: " + e.aiMessage()
                    }
                }
            }
            if (online) runCatching { catalog?.sendQueued() }
            done
        }
    }

    /** "Auto" in the category picker: forget my rule and the AI's earlier answer for this name, decide again. */
    /** Returns true if a category was found. */
    suspend fun reset(itemId: Long): Boolean {
        dao.resetToAuto(itemId)?.let { products.forgetAiAnswer(it) }
        run()
        return dao.categoryOf(itemId) != null
    }
}
