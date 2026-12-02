package dev.anton.finance.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query

data class ShareableItem(val normalizedName: String?, val gtin: String?, val categoryKey: String?, val receiptId: Long = 0)

/** A categorised item of a receipt read off a photo, with how its category was chosen. */
data class PhotoItemChoice(val normalizedName: String, val gtin: String?, val categoryKey: String, val categorySource: String?, val receiptId: Long = 0)

@Dao
interface ProductDao {
    /** [place]: kind of place the answer is for ("" = a shop); see [ProductEntity.place]. */
    @Query("SELECT * FROM products WHERE gtin = :gtin AND source = :source AND place = :place ORDER BY updatedAt DESC LIMIT 1")
    suspend fun byGtin(gtin: String, source: String, place: String = ""): ProductEntity?

    @Query("SELECT * FROM products WHERE normalizedName = :name AND source = :source AND place = :place ORDER BY updatedAt DESC LIMIT 1")
    suspend fun byName(name: String, source: String, place: String = ""): ProductEntity?

    @Insert
    suspend fun insert(product: ProductEntity): Long

    @Query("DELETE FROM products WHERE source = :source")
    suspend fun deleteSource(source: String)

    @Insert
    suspend fun insertAll(products: List<ProductEntity>)

    /** The downloaded shared catalog replaces the previous one at once. */
    @androidx.room.Transaction
    suspend fun replaceCatalog(products: List<ProductEntity>) {
        deleteSource("CATALOG")
        insertAll(products)
    }

    @Insert
    suspend fun queue(entry: CatalogOutboxEntity)

    @Query("SELECT * FROM catalog_outbox ORDER BY id LIMIT :limit")
    suspend fun outbox(limit: Int): List<CatalogOutboxEntity>

    @Query("DELETE FROM catalog_outbox WHERE id <= :maxId")
    suspend fun sent(maxId: Long)

    /**
     * For sharing a manual correction: name, barcode and stable key of the item's category. Only items
     * of printed receipts: downloaded from the tax office or read off a photo (real product names). Never
     * names I typed myself (manual expenses, card payments), which can be personal.
     */
    @Query(
        "SELECT i.normalizedName AS normalizedName, i.gtin AS gtin, c.stableKey AS categoryKey, r.id AS receiptId " +
            "FROM items i JOIN categories c ON c.id = i.categoryId JOIN receipts r ON r.id = i.receiptId " +
            "WHERE i.id = :itemId AND (r.status IN ('FETCHED', 'RECOGNIZED') OR (r.status = 'MANUAL' AND r.source IN ('CAMERA', 'GALLERY')))",
    )
    suspend fun shareableItem(itemId: Long): ShareableItem?

    /** Items of receipts read off a photo that have a category (once, to share what was set before this was shared). */
    @Query(
        "SELECT i.normalizedName AS normalizedName, i.gtin AS gtin, COALESCE(c.stableKey, p.stableKey) AS categoryKey, " +
            "i.categorySource AS categorySource, r.id AS receiptId " +
            "FROM items i JOIN receipts r ON r.id = i.receiptId JOIN categories c ON c.id = i.categoryId " +
            "LEFT JOIN categories p ON p.id = c.parentId " +
            "WHERE r.source IN ('CAMERA', 'GALLERY') AND r.status IN ('RECOGNIZED', 'MANUAL') AND r.deletedAt IS NULL " +
            "AND i.normalizedName IS NOT NULL AND COALESCE(c.stableKey, p.stableKey) IS NOT NULL",
    )
    suspend fun photoItemChoices(): List<PhotoItemChoice>

    @Query("SELECT stableKey FROM categories WHERE id = :categoryId")
    suspend fun keyOf(categoryId: Long): String?

    /** "Auto" pressed: ask the AI again for this name. */
    @Query("DELETE FROM products WHERE normalizedName = :name AND source = 'AI'")
    suspend fun forgetAiAnswer(name: String)
}
