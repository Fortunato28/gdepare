package dev.anton.finance.data.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/** An item name that has no category yet, with how often it occurs. */
data class UncategorizedName(
    val normalizedName: String,
    /** One of the original spellings, for display. */
    val name: String,
    val count: Int,
    val total: Long,
    val currency: String,
)

data class ItemToCategorize(
    val id: Long,
    val name: String,
    val normalizedName: String?,
    val gtin: String?,
    /** Items on the receipt: a single one is often the whole purchase named after the shop. */
    val itemCount: Int = 1,
    val receiptId: Long = 0,
    /** From a printed receipt (tax office or photo): its name is a real product name, fine to share. */
    val fiscal: Boolean = false,
)

/** An item that may get its category from the kind of shop (only empty or automatic ones). */
data class VenueItem(
    val id: Long,
    val receiptId: Long,
    val name: String,
    val categoryId: Long?,
    val categorySource: CategorySource?,
    val normalizedName: String? = null,
)

/** Every name the shop of a receipt is known by: tax office store and company, card payment, note. */
data class ReceiptShopNames(val receiptId: Long, val store: String?, val company: String?, val payment: String?, val note: String?)

data class KeyedCategory(val categoryKey: String, val label: String)

/** One of my own category choices, shown to the AI as an example ("dukat mleko 2.8%" -> groceries.dairy_eggs). */
data class CorrectionExample(val name: String, val categoryKey: String)

data class RuleWithCategory(
    val id: Long,
    val pattern: String,
    val categoryId: Long,
    val categoryName: String,
    val categoryIcon: String?,
    val createdAt: Long,
)

/**
 * Category rules: normalized item name -> category.
 * Setting a category by hand creates/updates the rule and applies it to every item with the same
 * name that has no category or got its category from a rule. Manually set items are never overridden.
 */
@Dao
interface CategorizeDao {
    @Query("SELECT normalizedName FROM items WHERE id = :itemId")
    suspend fun normalizedNameOf(itemId: Long): String?

    @Query("UPDATE items SET categoryId = :categoryId, categorySource = 'MANUAL' WHERE id = :itemId")
    suspend fun setManual(itemId: Long, categoryId: Long)

    @Query("UPDATE category_rules SET categoryId = :categoryId WHERE pattern = :pattern")
    suspend fun updateRule(pattern: String, categoryId: Long): Int

    @Query("INSERT INTO category_rules (pattern, categoryId, createdAt) VALUES (:pattern, :categoryId, :now)")
    suspend fun insertRule(pattern: String, categoryId: Long, now: Long)

    @Query(
        "UPDATE items SET categoryId = :categoryId, categorySource = 'RULE' " +
            "WHERE normalizedName = :pattern AND (categoryId IS NULL OR categorySource IN ('RULE', 'AUTO'))",
    )
    suspend fun applyRule(pattern: String, categoryId: Long): Int

    @Query("SELECT categoryId FROM category_rules WHERE pattern = :pattern")
    suspend fun ruleFor(pattern: String): Long?

    @Transaction
    suspend fun upsertRule(pattern: String, categoryId: Long, now: Long) {
        if (updateRule(pattern, categoryId) == 0) insertRule(pattern, categoryId, now)
    }

    /** Manual category for one item; also teaches the rule for its name. */
    @Transaction
    suspend fun setItemCategory(itemId: Long, categoryId: Long, now: Long) {
        val pattern = normalizedNameOf(itemId)
        if (pattern != null) {
            upsertRule(pattern, categoryId, now)
            applyRule(pattern, categoryId)
        }
        setManual(itemId, categoryId)
    }

    /** Category for every item with this name (from the Uncategorized screen). */
    @Transaction
    suspend fun categorizeName(pattern: String, categoryId: Long, now: Long) {
        upsertRule(pattern, categoryId, now)
        applyRule(pattern, categoryId)
    }

    @Query(
        """
        SELECT i.normalizedName AS normalizedName, MIN(i.name) AS name, COUNT(*) AS count,
               SUM(i.totalAmount) AS total, MIN(r.currency) AS currency
        FROM items i JOIN receipts r ON r.id = i.receiptId
        WHERE i.categoryId IS NULL AND i.normalizedName IS NOT NULL AND r.deletedAt IS NULL AND i.notMine = 0
        GROUP BY i.normalizedName
        ORDER BY count DESC, total DESC
        """,
    )
    fun observeUncategorized(): Flow<List<UncategorizedName>>

    @Query(
        """
        SELECT COUNT(DISTINCT i.normalizedName) FROM items i JOIN receipts r ON r.id = i.receiptId
        WHERE i.categoryId IS NULL AND i.normalizedName IS NOT NULL AND r.deletedAt IS NULL AND i.notMine = 0
        """,
    )
    fun observeUncategorizedCount(): Flow<Int>

    /** "Not mine": paid for someone else, left out of statistics (and of "needs a category"). */
    @Query("UPDATE items SET notMine = :notMine WHERE id = :itemId")
    suspend fun setNotMine(itemId: Long, notMine: Boolean)

    /** From the Uncategorized list: every still uncategorized item with this name is not mine. */
    @Query(
        "UPDATE items SET notMine = 1 WHERE normalizedName = :normalizedName AND categoryId IS NULL " +
            "AND receiptId IN (SELECT id FROM receipts WHERE deletedAt IS NULL)",
    )
    suspend fun notMineByName(normalizedName: String)

    @Query(
        """
        SELECT cr.id, cr.pattern, cr.categoryId, c.name AS categoryName, c.icon AS categoryIcon, cr.createdAt
        FROM category_rules cr JOIN categories c ON c.id = cr.categoryId
        ORDER BY cr.pattern
        """,
    )
    fun observeRules(): Flow<List<RuleWithCategory>>

    /** Items still without a category (receipts not in the trash), for automatic categorisation. */
    @Query(
        "SELECT i.id, i.name, i.normalizedName, i.gtin, " +
            "(SELECT COUNT(*) FROM items x WHERE x.receiptId = i.receiptId) AS itemCount, i.receiptId, " +
            "(r.status IN ('FETCHED', 'RECOGNIZED') OR (r.status = 'MANUAL' AND r.source IN ('CAMERA', 'GALLERY'))) AS fiscal " +
            "FROM items i JOIN receipts r ON r.id = i.receiptId " +
            "WHERE i.categoryId IS NULL AND r.deletedAt IS NULL AND i.notMine = 0",
    )
    suspend fun uncategorizedItems(): List<ItemToCategorize>

    /** Items without a category or with an automatic one (never my rules or my choices). */
    @Query(
        "SELECT i.id, i.receiptId, i.name, i.normalizedName, i.categoryId, i.categorySource FROM items i JOIN receipts r ON r.id = i.receiptId " +
            "WHERE r.deletedAt IS NULL AND (i.categoryId IS NULL OR i.categorySource = 'AUTO')",
    )
    suspend fun venueCandidates(): List<VenueItem>

    @Query(
        "SELECT r.id AS receiptId, s.name AS store, m.name AS company, " +
            "(SELECT w.merchant FROM wallet_payments w WHERE w.receiptId = r.id AND w.status = 'MATCHED' LIMIT 1) AS payment, " +
            "r.note AS note " +
            "FROM receipts r LEFT JOIN stores s ON s.id = r.storeId LEFT JOIN merchants m ON m.id = s.merchantId " +
            "WHERE r.id IN (:receiptIds)",
    )
    suspend fun shopNames(receiptIds: List<Long>): List<ReceiptShopNames>

    /** Stable key of a category, or of its parent for my own subcategory. */
    @Query("SELECT COALESCE(c.stableKey, p.stableKey) FROM categories c LEFT JOIN categories p ON p.id = c.parentId WHERE c.id = :categoryId")
    suspend fun stableKeyOf(categoryId: Long): String?

    /** Automatic categories of a receipt's items are forgotten (rules and my choices stay), to decide again. */
    @Query("UPDATE items SET categoryId = NULL, categorySource = NULL WHERE receiptId = :receiptId AND categorySource = 'AUTO'")
    suspend fun clearAutoOf(receiptId: Long)

    @Query("SELECT receiptId FROM items WHERE id = :itemId")
    suspend fun receiptOf(itemId: Long): Long?

    @Query(
        "SELECT id FROM categories WHERE archived = 0 AND (name = :name OR stableKey = :key OR stableKey LIKE '%.' || :key) " +
            "ORDER BY (name = :name) DESC, parentId IS NOT NULL LIMIT 1",
    )
    suspend fun categoryByNameOrKey(name: String, key: String): Long?

    suspend fun categoryByName(name: String): Long? = categoryByNameOrKey(name, Seed.slug(name))

    @Query("SELECT categoryId FROM items WHERE id = :itemId")
    suspend fun categoryOf(itemId: Long): Long?

    /** Category for a stable key, if it exists and is not archived. */
    @Query("SELECT id FROM categories WHERE stableKey = :key AND archived = 0 LIMIT 1")
    suspend fun categoryByKey(key: String): Long?

    /** Only fills empty items: never overrides a rule or my choice. */
    @Query("UPDATE items SET categoryId = :categoryId, categorySource = 'AUTO' WHERE id = :itemId AND categoryId IS NULL")
    suspend fun setAuto(itemId: Long, categoryId: Long)

    /** Replaces an automatic category with a better automatic one (the shop's kind); never a rule or my choice. */
    @Query(
        "UPDATE items SET categoryId = :categoryId, categorySource = 'AUTO' " +
            "WHERE id = :itemId AND (categoryId IS NULL OR categorySource = 'AUTO')",
    )
    suspend fun replaceAuto(itemId: Long, categoryId: Long)

    /** Stable keys of usable categories with their names ("groceries.fish_seafood" -> "Groceries › Fish & seafood"). */
    @Query(
        "SELECT c.stableKey AS categoryKey, CASE WHEN p.id IS NULL THEN c.name ELSE p.name || ' › ' || c.name END AS label " +
            "FROM categories c LEFT JOIN categories p ON p.id = c.parentId " +
            "WHERE c.stableKey IS NOT NULL AND c.archived = 0 ORDER BY c.stableKey",
    )
    suspend fun keyedCategories(): List<KeyedCategory>

    /**
     * My rules as examples for the AI, newest first: only names of real products (on a tax-office
     * receipt), never card-payment merchants or what I typed for a manual expense; only categories
     * the AI can answer with (a subcategory of my own counts as its parent).
     */
    @Query(
        "SELECT cr.pattern AS name, COALESCE(c.stableKey, p.stableKey) AS categoryKey " +
            "FROM category_rules cr JOIN categories c ON c.id = cr.categoryId LEFT JOIN categories p ON p.id = c.parentId " +
            "WHERE cr.pattern NOT LIKE 'wallet:%' AND c.archived = 0 AND COALESCE(c.stableKey, p.stableKey) IS NOT NULL " +
            "AND EXISTS (SELECT 1 FROM items i JOIN receipts r ON r.id = i.receiptId " +
            "WHERE i.normalizedName = cr.pattern AND (r.status IN ('FETCHED', 'RECOGNIZED') OR (r.status = 'MANUAL' AND r.source IN ('CAMERA', 'GALLERY')))) " +
            "ORDER BY cr.createdAt DESC, cr.id DESC LIMIT :limit",
    )
    suspend fun correctionExamples(limit: Int): List<CorrectionExample>

    @Query("DELETE FROM category_rules WHERE pattern = :pattern")
    suspend fun deleteRuleFor(pattern: String)

    @Query(
        "UPDATE items SET categoryId = NULL, categorySource = NULL " +
            "WHERE id = :itemId OR (normalizedName = :pattern AND categorySource IN ('RULE', 'AUTO'))",
    )
    suspend fun clearForAuto(itemId: Long, pattern: String?)

    /**
     * "Auto" in the category picker: forget my rule for this name and let automatic categorisation
     * decide again (for this item and same-named items that were not set by hand).
     */
    @Transaction
    suspend fun resetToAuto(itemId: Long): String? {
        val pattern = normalizedNameOf(itemId)
        if (pattern != null) deleteRuleFor(pattern)
        clearForAuto(itemId, pattern)
        return pattern
    }

    /** Deleting a rule does not change items that already got a category. */
    @Query("DELETE FROM category_rules WHERE id = :id")
    suspend fun deleteRule(id: Long)
}
