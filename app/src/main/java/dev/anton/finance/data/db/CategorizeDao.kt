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
)

data class KeyedCategory(val categoryKey: String, val label: String)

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
        WHERE i.categoryId IS NULL AND i.normalizedName IS NOT NULL AND r.deletedAt IS NULL
        GROUP BY i.normalizedName
        ORDER BY count DESC, total DESC
        """,
    )
    fun observeUncategorized(): Flow<List<UncategorizedName>>

    @Query(
        """
        SELECT COUNT(DISTINCT i.normalizedName) FROM items i JOIN receipts r ON r.id = i.receiptId
        WHERE i.categoryId IS NULL AND i.normalizedName IS NOT NULL AND r.deletedAt IS NULL
        """,
    )
    fun observeUncategorizedCount(): Flow<Int>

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
            "(SELECT COUNT(*) FROM items x WHERE x.receiptId = i.receiptId) AS itemCount " +
            "FROM items i JOIN receipts r ON r.id = i.receiptId " +
            "WHERE i.categoryId IS NULL AND r.deletedAt IS NULL",
    )
    suspend fun uncategorizedItems(): List<ItemToCategorize>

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

    /** Stable keys of usable categories with their names ("groceries.fish_seafood" -> "Groceries › Fish & seafood"). */
    @Query(
        "SELECT c.stableKey AS categoryKey, CASE WHEN p.id IS NULL THEN c.name ELSE p.name || ' › ' || c.name END AS label " +
            "FROM categories c LEFT JOIN categories p ON p.id = c.parentId " +
            "WHERE c.stableKey IS NOT NULL AND c.archived = 0 ORDER BY c.stableKey",
    )
    suspend fun keyedCategories(): List<KeyedCategory>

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
