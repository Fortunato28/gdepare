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
 * First, the kind of shop: in a restaurant, cafe, bar or food delivery everything goes to that
 * place's category (drinks to "Cafes & restaurants › Drinks"), even if the product alone looks like
 * groceries ([ShopKind]). Then layers, each only for what the earlier ones left:
 * 1. my rules (applied when items are created);
 * 2. built-in [ProductDictionary] (offline);
 * 3. (later) the shared GdePare catalog;
 * 4. [OpenFoodFacts] by barcode (its product name also goes through the dictionary);
 * 5. AI, if switched on (product names, plus the kind of shop such as "pharmacy"; the shop's name only
 *    if I allowed it, then the AI also tells what kind of place an unknown shop is). My own earlier
 *    choices go along as examples, so the AI sorts the way I do.
 *    After a failure (e.g. the free daily limit) the AI pauses until the provider says it can retry,
 *    so restarts don't burn the quota; "Categorise now" and "Auto" in the picker ignore the pause.
 * 6. Pharmacy: what is still unknown from a pharmacy goes to Pharmacy.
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
    suspend fun run(online: Boolean = true, forceAi: Boolean = false): Int = mutex.withLock {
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

            // The kind of shop first (automatic and empty items only; my rules and choices stay).
            val candidates = dao.venueCandidates()
            val kinds = HashMap<Long, ShopKind?>()
            // The shop's name, only if I allowed sending it to the AI (card payment, else the tax office's names).
            val shopName = HashMap<Long, String>()
            val sendNames = aiSettings.sendShopNames
            val aiUsable = aiSettings.enabled && online && (forceAi || now() >= aiSettings.pausedUntil)
            // Every receipt with something to decide: the kind of place also picks catalog entries and AI answers.
            val receiptIds = (candidates.map { it.receiptId } + dao.uncategorizedItems().map { it.receiptId }).distinct()
            receiptIds.chunked(500).forEach { ids ->
                dao.shopNames(ids).forEach { n ->
                    kinds[n.receiptId] = ShopKind.of(n)
                    // Known to the dictionary ("Wolt market" is a grocery shop): the AI isn't asked about it.
                    if (sendNames && !ShopKind.known(n)) {
                        listOf(n.payment, n.store, n.company).firstNotNullOfOrNull { dev.anton.finance.util.ShopNames.clean(it)?.takeIf(String::isNotBlank) }
                            ?.let { shopName[n.receiptId] = it }
                    }
                }
            }
            // Shops the dictionary doesn't know: the AI tells what kind of place they are (answers cached).
            if (sendNames && aiSettings.enabled) classifyShops(kinds, shopName, aiUsable)
            // With the AI available it decides (told the kind of place); the shop's rule is the fallback.
            val venueFallback = HashMap<Long, String>()
            for (item in candidates) {
                val kind = kinds[item.receiptId] ?: continue
                val key = ShopKind.keyFor(kind, item.name) ?: continue
                if (item.categoryId == null) {
                    if (aiUsable) { venueFallback[item.id] = key; continue }
                    categoryFor(key)?.let { dao.setAuto(item.id, it); done++ }
                } else {
                    // An automatic category already of this kind of place (from the AI or earlier) stays;
                    // a product-only guess like Groceries › Drinks is replaced.
                    val current = dao.stableKeyOf(item.categoryId).orEmpty()
                    if (current.startsWith("cafes_restaurants") || current.startsWith("entertainment")) continue
                    // The AI already answered for this product at this kind of place: its answer stays.
                    val asked = item.normalizedName?.let { products.byName(it, "AI", ShopKind.place(kind)) }
                    if (asked?.categoryKey == current) continue
                    categoryFor(key)?.let { if (it != item.categoryId) { dao.replaceAuto(item.id, it); done++ } }
                }
            }

            val left = mutableListOf<ItemToCategorize>()
            val aiOnly = mutableListOf<ItemToCategorize>()
            fun placeOf(item: ItemToCategorize) = ShopKind.place(kinds[item.receiptId])
            for (item in dao.uncategorizedItems()) {
                // Shared catalog, for this kind of place: by barcode, then by name.
                val place = placeOf(item)
                val fromCatalog = item.gtin?.let { products.byGtin(it, "CATALOG", place) }
                    ?: item.normalizedName?.let { products.byName(it, "CATALOG", place) }
                if (item.id in venueFallback) {
                    if (!apply(item, fromCatalog?.categoryKey)) aiOnly += item
                    continue
                }
                if (apply(item, ProductDictionary.keyFor(item.name))) continue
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
            val solved = HashSet<Long>()
            if (aiSettings.enabled) {
                // The same product at another kind of place is a separate question (a cola: shop or restaurant).
                val ask = LinkedHashMap<Pair<String, String>, MutableList<ItemToCategorize>>()
                for (item in afterOff + aiOnly) {
                    val name = item.normalizedName ?: continue
                    val place = placeOf(item)
                    val cached = products.byName(name, "AI", place)
                    if (cached != null) { if (apply(item, cached.categoryKey)) solved += item.id }
                    else ask.getOrPut(name to place) { mutableListOf() } += item
                }
                val paused = !forceAi && now() < aiSettings.pausedUntil
                if (ask.isNotEmpty() && online && !paused) {
                    val categories = dao.keyedCategories().map { it.categoryKey to it.label }
                    // My own choices teach the AI my way of sorting (product names only).
                    val examples = dao.correctionExamples(EXAMPLES).map { it.name to it.categoryKey }
                    var asked = 0
                    try {
                        ask.entries.chunked(AiCategorizer.BATCH).forEach { batch ->
                            val answers = ai.categorize(
                                batch.map { (_, items) ->
                                    val receipt = items.first().receiptId
                                    val kind = kinds[receipt]
                                    val shop = shopName[receipt]
                                    items.first().name + when {
                                        shop != null -> " (bought at \"$shop\"" + (kind?.let { ", a ${it.hint}" } ?: "") + ")"
                                        kind != null -> " (bought at a ${kind.hint})"
                                        else -> ""
                                    }
                                },
                                categories,
                                examples,
                            )
                            batch.forEachIndexed { i, (question, items) ->
                                val (name, place) = question
                                val key = answers[i]
                                products.insert(ProductEntity(normalizedName = name, source = "AI", categoryKey = key, productName = items.first().name, updatedAt = now(), place = place))
                                items.forEach { if (apply(it, key)) solved += it.id }
                                // Only printed product names (tax office or photo receipts) go to the shared catalog.
                                if (items.any { it.fiscal }) catalog?.queue(name, items.firstNotNullOfOrNull { it.gtin }, key, "ai", place)
                                asked++
                            }
                        }
                        aiSettings.lastStatus = "OK: $asked product(s) asked"
                        aiSettings.pausedUntil = 0
                    } catch (e: Exception) {
                        // Stopped from outside (the app or a job closing): not the AI's fault, no pause.
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        val pause = AiCategorizer.pauseAfter(e)
                        aiSettings.pausedUntil = now() + pause
                        val until = java.time.Instant.ofEpochMilli(now() + pause).atZone(dev.anton.finance.util.Time.ZONE)
                            .format(java.time.format.DateTimeFormatter.ofPattern("d MMM HH:mm"))
                        aiSettings.lastStatus = "Error: " + e.aiMessage() + "\nPaused until $until (\"Categorise now\" tries anyway)."
                    }
                }
            }
            // Restaurant items the AI didn't decide (or couldn't be asked): the shop's rule.
            for (item in aiOnly) {
                if (item.id !in solved) venueFallback[item.id]?.let { apply(item, it) }
            }
            // Still unknown from a pharmacy: it's a pharmacy purchase.
            for (item in afterOff) {
                if (item.id in solved || kinds[item.receiptId] != ShopKind.PHARMACY) continue
                apply(item, "pharmacy")
            }
            if (online) runCatching { catalog?.sendQueued() }
            done
        }
    }

    /**
     * Fills [kinds] for receipts whose shop the dictionary didn't recognise, by asking the AI about the
     * shop's name. Answers (also "not a special kind") are cached, so each shop is asked about once.
     */
    private suspend fun classifyShops(kinds: HashMap<Long, ShopKind?>, shopName: Map<Long, String>, aiUsable: Boolean) {
        val unknown = shopName.filterKeys { kinds[it] == null }
        if (unknown.isEmpty()) return
        val ask = LinkedHashMap<String, MutableList<Long>>()
        for ((receipt, name) in unknown) {
            val key = SHOP_PREFIX + dev.anton.finance.wallet.MerchantCategories.normalize(name)
            val cached = products.byName(key, SHOP_SOURCE)
            if (cached != null) kinds[receipt] = cached.categoryKey?.let { k -> ShopKind.entries.firstOrNull { it.name == k } }
            else ask.getOrPut(name) { mutableListOf() } += receipt
        }
        if (ask.isEmpty() || !aiUsable) return
        try {
            ask.entries.chunked(AiCategorizer.BATCH).forEach { batch ->
                val answers = ai.classifyShops(batch.map { it.key })
                batch.forEachIndexed { i, (name, receipts) ->
                    if (i !in answers) return@forEachIndexed // not answered: ask again next time
                    val kind = answers[i]
                    products.insert(
                        ProductEntity(
                            normalizedName = SHOP_PREFIX + dev.anton.finance.wallet.MerchantCategories.normalize(name),
                            source = SHOP_SOURCE, categoryKey = kind?.name, productName = name, updatedAt = now(),
                        ),
                    )
                    receipts.forEach { kinds[it] = kind }
                }
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            aiSettings.pausedUntil = now() + AiCategorizer.pauseAfter(e)
            aiSettings.lastStatus = "Error: " + e.aiMessage()
        }
    }

    companion object {
        /** How many of my own choices the AI sees as examples. */
        const val EXAMPLES = 60
        const val SHOP_SOURCE = "AI_SHOP"
        private const val SHOP_PREFIX = "shop:"
    }

    /** Kind of place of a receipt ("" = a shop), for sharing my own choice with the catalog. */
    suspend fun placeOf(receiptId: Long): String {
        val names = dao.shopNames(listOf(receiptId)).firstOrNull() ?: return ""
        ShopKind.of(names)?.let { return ShopKind.place(it) }
        // A shop the AI classified earlier (only if I allowed sending shop names).
        val shop = listOf(names.payment, names.store, names.company)
            .firstNotNullOfOrNull { dev.anton.finance.util.ShopNames.clean(it)?.takeIf(String::isNotBlank) } ?: return ""
        val cached = products.byName(SHOP_PREFIX + dev.anton.finance.wallet.MerchantCategories.normalize(shop), SHOP_SOURCE)
        return ShopKind.place(cached?.categoryKey?.let { k -> ShopKind.entries.firstOrNull { it.name == k } })
    }

    /** "Auto" in the category picker: forget my rule and the AI's earlier answer for this name, decide again. */
    /** Returns true if a category was found. */
    suspend fun reset(itemId: Long): Boolean {
        dao.resetToAuto(itemId)?.let { products.forgetAiAnswer(it) }
        run(forceAi = true)
        return dao.categoryOf(itemId) != null
    }
}
