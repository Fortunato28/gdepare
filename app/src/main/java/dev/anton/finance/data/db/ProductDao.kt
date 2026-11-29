package dev.anton.finance.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query

data class ShareableItem(val normalizedName: String?, val gtin: String?, val categoryKey: String?)

@Dao
interface ProductDao {
    @Query("SELECT * FROM products WHERE gtin = :gtin AND source = :source ORDER BY updatedAt DESC LIMIT 1")
    suspend fun byGtin(gtin: String, source: String): ProductEntity?

    @Query("SELECT * FROM products WHERE normalizedName = :name AND source = :source ORDER BY updatedAt DESC LIMIT 1")
    suspend fun byName(name: String, source: String): ProductEntity?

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
     * of receipts downloaded from the tax office (real product names): never names I typed myself
     * (manual expenses, card payments), which can be personal.
     */
    @Query(
        "SELECT i.normalizedName AS normalizedName, i.gtin AS gtin, c.stableKey AS categoryKey " +
            "FROM items i JOIN categories c ON c.id = i.categoryId JOIN receipts r ON r.id = i.receiptId " +
            "WHERE i.id = :itemId AND r.status = 'FETCHED'",
    )
    suspend fun shareableItem(itemId: Long): ShareableItem?

    @Query("SELECT stableKey FROM categories WHERE id = :categoryId")
    suspend fun keyOf(categoryId: Long): String?

    /** "Auto" pressed: ask the AI again for this name. */
    @Query("DELETE FROM products WHERE normalizedName = :name AND source = 'AI'")
    suspend fun forgetAiAnswer(name: String)
}
