package dev.anton.finance.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/** One row of the main receipt list. */
data class ReceiptListRow(
    val id: Long,
    val source: ReceiptSource,
    val type: ReceiptType,
    val status: ReceiptStatus,
    val totalAmount: Long?,
    val currency: String,
    /** issuedAt, or createdAt if the purchase time is not known yet. */
    val occurredAt: Long,
    val note: String?,
    val storeName: String?,
    val merchantName: String?,
    /**
     * The receipt's main category: the top-level category (not the subcategory) with the most money
     * among its items; on a tie, the one that comes first.
     */
    val categoryName: String?,
    val categoryColor: Long?,
    val categoryIcon: String?,
    val itemCount: Int,
    val photoCount: Int,
    val accountName: String? = null,
    val accountColor: Long? = null,
    val accountIcon: String? = null,
    /** Filled from text read on the photo (stays true after I confirm or edit it). */
    val fromPhoto: Boolean = false,
)

@Dao
interface ReceiptDao {
    @Insert
    suspend fun insertReceipt(receipt: ReceiptEntity): Long

    @Insert
    suspend fun insertItem(item: ItemEntity): Long

    @Transaction
    suspend fun insertManual(receipt: ReceiptEntity, item: ItemEntity): Long {
        val id = insertReceipt(receipt)
        insertItem(item.copy(receiptId = id))
        return id
    }

    @Query(
        """
        SELECT r.id, r.source, r.type, r.status, r.totalAmount, r.currency,
               COALESCE(r.issuedAt, r.createdAt) AS occurredAt,
               r.note,
               s.name AS storeName,
               m.name AS merchantName,
               (SELECT t.name FROM items i JOIN categories c ON c.id = i.categoryId
                 JOIN categories t ON t.id = COALESCE(c.parentId, c.id)
                 WHERE i.receiptId = r.id GROUP BY t.id ORDER BY SUM(i.totalAmount) DESC, MIN(i.position) LIMIT 1) AS categoryName,
               (SELECT t.color FROM items i JOIN categories c ON c.id = i.categoryId
                 JOIN categories t ON t.id = COALESCE(c.parentId, c.id)
                 WHERE i.receiptId = r.id GROUP BY t.id ORDER BY SUM(i.totalAmount) DESC, MIN(i.position) LIMIT 1) AS categoryColor,
               (SELECT t.icon FROM items i JOIN categories c ON c.id = i.categoryId
                 JOIN categories t ON t.id = COALESCE(c.parentId, c.id)
                 WHERE i.receiptId = r.id GROUP BY t.id ORDER BY SUM(i.totalAmount) DESC, MIN(i.position) LIMIT 1) AS categoryIcon,
               (SELECT COUNT(*) FROM items i WHERE i.receiptId = r.id) AS itemCount,
               (SELECT COUNT(*) FROM receipt_photos p WHERE p.receiptId = r.id) AS photoCount,
               a.name AS accountName, a.color AS accountColor, a.icon AS accountIcon,
               (r.storeId IS NULL AND EXISTS (SELECT 1 FROM ocr_results o WHERE o.receiptId = r.id AND o.total IS NOT NULL)) AS fromPhoto
        FROM receipts r
        LEFT JOIN stores s ON s.id = r.storeId
        LEFT JOIN merchants m ON m.id = s.merchantId
        LEFT JOIN accounts a ON a.id = r.accountId
        WHERE (r.deletedAt IS NOT NULL) = :trash
        ORDER BY occurredAt DESC, r.id DESC
        """,
    )
    fun observeReceiptList(trash: Boolean = false): Flow<List<ReceiptListRow>>

    @Query(
        """
        SELECT r.id, r.source, r.type, r.status, r.totalAmount, r.currency,
               COALESCE(r.issuedAt, r.createdAt) AS occurredAt,
               r.note,
               s.name AS storeName,
               m.name AS merchantName,
               (SELECT t.name FROM items i JOIN categories c ON c.id = i.categoryId
                 JOIN categories t ON t.id = COALESCE(c.parentId, c.id)
                 WHERE i.receiptId = r.id GROUP BY t.id ORDER BY SUM(i.totalAmount) DESC, MIN(i.position) LIMIT 1) AS categoryName,
               (SELECT t.color FROM items i JOIN categories c ON c.id = i.categoryId
                 JOIN categories t ON t.id = COALESCE(c.parentId, c.id)
                 WHERE i.receiptId = r.id GROUP BY t.id ORDER BY SUM(i.totalAmount) DESC, MIN(i.position) LIMIT 1) AS categoryColor,
               (SELECT t.icon FROM items i JOIN categories c ON c.id = i.categoryId
                 JOIN categories t ON t.id = COALESCE(c.parentId, c.id)
                 WHERE i.receiptId = r.id GROUP BY t.id ORDER BY SUM(i.totalAmount) DESC, MIN(i.position) LIMIT 1) AS categoryIcon,
               (SELECT COUNT(*) FROM items i WHERE i.receiptId = r.id) AS itemCount,
               (SELECT COUNT(*) FROM receipt_photos p WHERE p.receiptId = r.id) AS photoCount,
               a.name AS accountName, a.color AS accountColor, a.icon AS accountIcon,
               (r.storeId IS NULL AND EXISTS (SELECT 1 FROM ocr_results o WHERE o.receiptId = r.id AND o.total IS NOT NULL)) AS fromPhoto
        FROM receipts r
        LEFT JOIN stores s ON s.id = r.storeId
        LEFT JOIN merchants m ON m.id = s.merchantId
        LEFT JOIN accounts a ON a.id = r.accountId
        WHERE r.deletedAt IS NULL AND r.accountId = :accountId
        ORDER BY occurredAt DESC, r.id DESC
        """,
    )
    fun observeAccountReceipts(accountId: Long): Flow<List<ReceiptListRow>>

    /**
     * Receipts with items in a category or its subcategories. totalAmount here is the part of the
     * receipt spent in that category, not the whole receipt.
     */
    @Query(
        """
        SELECT r.id, r.source, r.type, r.status,
               (SELECT SUM(i.totalAmount) FROM items i WHERE i.receiptId = r.id AND i.categoryId IN
                  (SELECT k.id FROM categories k WHERE k.id = :categoryId OR k.parentId = :categoryId)) AS totalAmount,
               r.currency,
               COALESCE(r.issuedAt, r.createdAt) AS occurredAt,
               r.note,
               s.name AS storeName,
               m.name AS merchantName,
               (SELECT t.name FROM items i JOIN categories c ON c.id = i.categoryId
                 JOIN categories t ON t.id = COALESCE(c.parentId, c.id)
                 WHERE i.receiptId = r.id GROUP BY t.id ORDER BY SUM(i.totalAmount) DESC, MIN(i.position) LIMIT 1) AS categoryName,
               (SELECT t.color FROM items i JOIN categories c ON c.id = i.categoryId
                 JOIN categories t ON t.id = COALESCE(c.parentId, c.id)
                 WHERE i.receiptId = r.id GROUP BY t.id ORDER BY SUM(i.totalAmount) DESC, MIN(i.position) LIMIT 1) AS categoryColor,
               (SELECT t.icon FROM items i JOIN categories c ON c.id = i.categoryId
                 JOIN categories t ON t.id = COALESCE(c.parentId, c.id)
                 WHERE i.receiptId = r.id GROUP BY t.id ORDER BY SUM(i.totalAmount) DESC, MIN(i.position) LIMIT 1) AS categoryIcon,
               (SELECT COUNT(*) FROM items i WHERE i.receiptId = r.id) AS itemCount,
               (SELECT COUNT(*) FROM receipt_photos p WHERE p.receiptId = r.id) AS photoCount,
               a.name AS accountName, a.color AS accountColor, a.icon AS accountIcon,
               (r.storeId IS NULL AND EXISTS (SELECT 1 FROM ocr_results o WHERE o.receiptId = r.id AND o.total IS NOT NULL)) AS fromPhoto
        FROM receipts r
        LEFT JOIN stores s ON s.id = r.storeId
        LEFT JOIN merchants m ON m.id = s.merchantId
        LEFT JOIN accounts a ON a.id = r.accountId
        WHERE r.deletedAt IS NULL AND EXISTS (
            SELECT 1 FROM items i WHERE i.receiptId = r.id AND i.categoryId IN
              (SELECT k.id FROM categories k WHERE k.id = :categoryId OR k.parentId = :categoryId))
        ORDER BY occurredAt DESC, r.id DESC
        """,
    )
    fun observeCategoryReceipts(categoryId: Long): Flow<List<ReceiptListRow>>

    @Query("SELECT * FROM receipts WHERE id = :id")
    suspend fun receiptById(id: Long): ReceiptEntity?

    @Query("SELECT * FROM items WHERE receiptId = :id ORDER BY position")
    suspend fun itemsOf(id: Long): List<ItemEntity>

    @Query("UPDATE receipts SET issuedAt = :at, note = :note, accountId = :accountId WHERE id = :id")
    suspend fun updateMeta(id: Long, at: Long, note: String?, accountId: Long?)

    @Query("UPDATE receipts SET totalAmount = :amount, currency = :currency WHERE id = :id")
    suspend fun updateAmount(id: Long, amount: Long, currency: String)

    @Query(
        "UPDATE items SET unitPrice = :amount, totalAmount = :amount, categoryId = :categoryId, " +
            "categorySource = 'MANUAL' WHERE id = :itemId",
    )
    suspend fun updateSingleItem(itemId: Long, amount: Long, categoryId: Long)

    /** Edit with "✨ Auto": no category is allowed (automatic categorisation decides later, by [normalizedName]). */
    @Query(
        "UPDATE items SET unitPrice = :amount, totalAmount = :amount, categoryId = :categoryId, " +
            "categorySource = CASE WHEN :categoryId IS NULL THEN NULL ELSE 'AUTO' END, " +
            "normalizedName = :normalizedName, name = COALESCE(:name, name) WHERE id = :itemId",
    )
    suspend fun updateSingleItemAuto(itemId: Long, amount: Long, categoryId: Long?, normalizedName: String?, name: String?)

    /**
     * Edit of an expense. Amount/currency/category only for single-item expenses that are not
     * fiscal receipts ([amount] null = keep).
     */
    @Query("UPDATE receipts SET status = 'MANUAL' WHERE id = :id AND status IN ('NO_QR', 'RECOGNIZED')")
    suspend fun confirmNoQr(id: Long)

    /**
     * A receipt still in RECOGNIZED state was not edited by me (editing confirms it), so its note came
     * from recognition and may be replaced by a better reading.
     */
    @Query(
        "UPDATE receipts SET totalAmount = :total, currency = :currency, issuedAt = COALESCE(:at, issuedAt, createdAt), " +
            "note = CASE WHEN status = 'RECOGNIZED' THEN :note ELSE COALESCE(note, :note) END, " +
            "accountId = COALESCE(accountId, :accountId), status = 'RECOGNIZED' " +
            "WHERE id = :id AND status IN ('NO_QR', 'RECOGNIZED')",
    )
    suspend fun setRecognized(id: Long, total: Long, currency: String, at: Long?, note: String?, accountId: Long?): Int

    @Query("DELETE FROM items WHERE receiptId = :id")
    suspend fun deleteItemsOf(id: Long)

    /**
     * Fills a no-QR receipt from recognised text. Items are replaced only if all of them came from an
     * earlier reading (no category set by hand); otherwise they stay.
     */
    @Transaction
    suspend fun applyRecognized(
        id: Long, total: Long, currency: String, at: Long?, note: String?, accountId: Long?, items: List<ItemEntity>,
    ) {
        if (setRecognized(id, total, currency, at, note, accountId) == 0) return
        val existing = itemsOf(id)
        if (existing.isNotEmpty() && existing.none { it.categorySource == CategorySource.MANUAL }) deleteItemsOf(id)
        if (itemsOf(id).isEmpty()) items.forEach { insertItem(it.copy(receiptId = id)) }
    }

    @Transaction
    suspend fun updateExpense(
        id: Long, at: Long, note: String?, accountId: Long?, amount: Long?, currency: String?, categoryId: Long?,
        auto: AutoItem? = null,
    ) {
        updateMeta(id, at, note, accountId)
        if (amount != null && currency != null) {
            updateAmount(id, amount, currency)
            val items = itemsOf(id)
            val item = items.singleOrNull()
            if (item != null && auto != null) {
                updateSingleItemAuto(item.id, amount, categoryId, auto.normalizedName, auto.name)
            } else if (item != null && categoryId != null) {
                updateSingleItem(item.id, amount, categoryId)
            } else if (items.isEmpty() && categoryId != null) {
                // A photo-only receipt confirmed by hand (e.g. from recognised text) becomes a normal expense.
                insertItem(
                    ItemEntity(
                        receiptId = id, position = 0, name = note ?: "Receipt", quantity = 1000,
                        unitPrice = amount, totalAmount = amount, categoryId = categoryId,
                        categorySource = if (auto != null) CategorySource.AUTO else CategorySource.MANUAL,
                    ),
                )
            }
            confirmNoQr(id)
        }
    }

    @Query("UPDATE receipts SET deletedAt = :at WHERE id = :id")
    suspend fun moveToTrash(id: Long, at: Long)

    @Query("UPDATE receipts SET deletedAt = :at WHERE id IN (:ids) AND deletedAt IS NULL")
    suspend fun moveToTrash(ids: List<Long>, at: Long)

    @Query("UPDATE receipts SET deletedAt = NULL WHERE id = :id")
    suspend fun restore(id: Long)
}

/** An expense edited with "✨ Auto": the name categorisation goes by, and the item's new name (null = keep). */
data class AutoItem(val normalizedName: String?, val name: String?)

/** Item with its category name, for the receipt screen. */
data class ItemWithCategory(
    val id: Long,
    val position: Int,
    val name: String,
    val normalizedName: String?,
    val quantity: Long,
    val unitPrice: Long,
    val totalAmount: Long,
    val categoryId: Long?,
    val categorySource: CategorySource?,
    val categoryName: String?,
    val categoryColor: Long?,
    val categoryIcon: String?,
    val notMine: Boolean = false,
)

data class StoreInfo(val storeName: String?, val address: String?, val merchantName: String?, val pib: String?)

/** Outcome of attaching a camera photo. */
enum class PhotoOutcome {
    /** New receipt created, fiscal QR found. */
    NEW_WITH_QR,

    /** New receipt created, no QR. */
    NEW_NO_QR,

    /** Photo added to the receipt of this session. */
    ADDED,

    /** QR found on this photo for a receipt being photographed without QR so far. */
    QR_ADDED,

    /** This QR was already scanned earlier: the photo(s) went to that existing receipt. */
    DUPLICATE,
}

data class PhotoResult(val receiptId: Long, val outcome: PhotoOutcome)

@Dao
interface CaptureDao {
    @Insert
    suspend fun insertReceipt(receipt: ReceiptEntity): Long

    @Insert
    suspend fun insertRaw(raw: RawReceiptEntity): Long

    @Insert
    suspend fun insertPhoto(photo: ReceiptPhotoEntity): Long

    @Query("SELECT receiptId FROM raw_receipts WHERE qrUrl = :qrUrl ORDER BY id LIMIT 1")
    suspend fun receiptIdByQrUrl(qrUrl: String): Long?

    @Query("SELECT COUNT(*) FROM raw_receipts WHERE receiptId = :receiptId")
    suspend fun rawCount(receiptId: Long): Int

    @Query("SELECT COUNT(*) FROM items WHERE receiptId = :receiptId")
    suspend fun itemCount(receiptId: Long): Int

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM receipt_photos WHERE receiptId = :receiptId")
    suspend fun nextPhotoPosition(receiptId: Long): Int

    @Query("SELECT * FROM receipts WHERE id = :id")
    suspend fun receipt(id: Long): ReceiptEntity?

    @Query("UPDATE receipts SET status = :status WHERE id = :id")
    suspend fun setStatus(id: Long, status: ReceiptStatus)

    @Query("UPDATE receipts SET deletedAt = NULL WHERE id = :id")
    suspend fun restoreReceipt(id: Long)

    @Query("SELECT id FROM accounts WHERE isDefault = 1 AND archived = 0 LIMIT 1")
    suspend fun defaultAccountId(): Long?

    @Query("SELECT id FROM receipt_photos WHERE receiptId = :receiptId ORDER BY position")
    suspend fun photoIds(receiptId: Long): List<Long>

    @Query("UPDATE receipt_photos SET receiptId = :toReceiptId, position = :position WHERE id = :photoId")
    suspend fun movePhoto(photoId: Long, toReceiptId: Long, position: Int)

    /** Only used for an empty session receipt whose photos were moved to an existing receipt. */
    @Query(
        "DELETE FROM receipts WHERE id = :id AND source != 'MANUAL' " +
            "AND NOT EXISTS (SELECT 1 FROM receipt_photos WHERE receiptId = :id) " +
            "AND NOT EXISTS (SELECT 1 FROM items WHERE receiptId = :id) " +
            "AND NOT EXISTS (SELECT 1 FROM raw_receipts WHERE receiptId = :id)",
    )
    suspend fun deleteEmptyCameraReceipt(id: Long)

    /**
     * Saves one camera photo (file already written) and decides which receipt it belongs to.
     * [sessionReceiptId] is the receipt of the current camera session, or null for the first shot.
     * [qrUrl] is a fiscal receipt URL if one was found, else null.
     */
    @Transaction
    suspend fun attachPhoto(
        sessionReceiptId: Long?,
        relativePath: String,
        takenAt: Long,
        qrUrl: String?,
        source: ReceiptSource,
    ): PhotoResult {
        val existing = qrUrl?.let { receiptIdByQrUrl(it) }
        // Scanning a receipt that is in the trash brings it back.
        existing?.let { restoreReceipt(it) }

        val result: PhotoResult = if (sessionReceiptId == null) {
            when {
                existing != null -> PhotoResult(existing, PhotoOutcome.DUPLICATE)
                qrUrl != null -> {
                    val id = insertReceipt(
                        ReceiptEntity(source = source, status = ReceiptStatus.PENDING, createdAt = takenAt, accountId = defaultAccountId()),
                    )
                    insertRaw(RawReceiptEntity(receiptId = id, qrUrl = qrUrl))
                    PhotoResult(id, PhotoOutcome.NEW_WITH_QR)
                }
                else -> {
                    val id = insertReceipt(
                        ReceiptEntity(source = source, status = ReceiptStatus.NO_QR, createdAt = takenAt, accountId = defaultAccountId()),
                    )
                    PhotoResult(id, PhotoOutcome.NEW_NO_QR)
                }
            }
        } else {
            val hasQr = rawCount(sessionReceiptId) > 0
            when {
                qrUrl == null || hasQr || existing == sessionReceiptId ->
                    PhotoResult(sessionReceiptId, PhotoOutcome.ADDED)
                existing != null -> {
                    // The session receipt turns out to be one scanned before: move its photos there.
                    photoIds(sessionReceiptId).forEach { photoId ->
                        movePhoto(photoId, existing, nextPhotoPosition(existing))
                    }
                    deleteEmptyCameraReceipt(sessionReceiptId)
                    PhotoResult(existing, PhotoOutcome.DUPLICATE)
                }
                else -> {
                    insertRaw(RawReceiptEntity(receiptId = sessionReceiptId, qrUrl = qrUrl))
                    if (receipt(sessionReceiptId)?.status == ReceiptStatus.NO_QR) {
                        setStatus(sessionReceiptId, ReceiptStatus.PENDING)
                    }
                    PhotoResult(sessionReceiptId, PhotoOutcome.QR_ADDED)
                }
            }
        }

        insertPhoto(
            ReceiptPhotoEntity(
                receiptId = result.receiptId,
                relativePath = relativePath,
                takenAt = takenAt,
                position = nextPhotoPosition(result.receiptId),
            ),
        )
        return result
    }

    @Query("SELECT * FROM receipts WHERE id = :id")
    fun observeReceipt(id: Long): Flow<ReceiptEntity?>

    @Query("SELECT * FROM receipt_photos WHERE receiptId = :receiptId ORDER BY position")
    fun observePhotos(receiptId: Long): Flow<List<ReceiptPhotoEntity>>

    @Query("SELECT * FROM receipt_photos WHERE id = :id")
    suspend fun photo(id: Long): ReceiptPhotoEntity?

    @Query("SELECT * FROM raw_receipts WHERE receiptId = :receiptId ORDER BY id")
    fun observeRaw(receiptId: Long): Flow<List<RawReceiptEntity>>

    @Query(
        """
        SELECT i.id, i.position, i.name, i.normalizedName, i.quantity, i.unitPrice, i.totalAmount,
               i.categoryId, i.categorySource,
               c.name AS categoryName, c.color AS categoryColor, c.icon AS categoryIcon, i.notMine
        FROM items i LEFT JOIN categories c ON c.id = i.categoryId
        WHERE i.receiptId = :receiptId ORDER BY i.position
        """,
    )
    fun observeItems(receiptId: Long): Flow<List<ItemWithCategory>>

    @Query(
        """
        SELECT s.name AS storeName, s.address, m.name AS merchantName, m.pib
        FROM receipts r JOIN stores s ON s.id = r.storeId JOIN merchants m ON m.id = s.merchantId
        WHERE r.id = :receiptId
        """,
    )
    fun observeStoreInfo(receiptId: Long): Flow<StoreInfo?>
}

data class CategoryWithUsage(
    val id: Long,
    val name: String,
    val parentId: Long?,
    val color: Long?,
    val icon: String?,
    val archived: Boolean,
    val position: Int,
    /** Receipts (not in trash) with at least one item in this category or its subcategories. */
    val usage: Int,
)

@Dao
interface CategoryDao {
    @Query("SELECT * FROM categories WHERE archived = 0 ORDER BY position, name")
    fun observeActive(): Flow<List<CategoryEntity>>

    /** Active categories, most used first: the order of the quick-pick icon grid. */
    @Query(
        """
        SELECT c.id, c.name, c.parentId, c.color, c.icon, c.archived, c.position,
               (SELECT COUNT(DISTINCT i.receiptId) FROM items i JOIN receipts r ON r.id = i.receiptId
                 WHERE r.deletedAt IS NULL AND i.categoryId IN
                   (SELECT k.id FROM categories k WHERE k.id = c.id OR k.parentId = c.id)) AS usage
        FROM categories c WHERE c.archived = 0
        ORDER BY usage DESC, c.position, c.name
        """,
    )
    fun observeByUsage(): Flow<List<CategoryWithUsage>>

    @Query(
        """
        SELECT c.id, c.name, c.parentId, c.color, c.icon, c.archived, c.position,
               (SELECT COUNT(DISTINCT i.receiptId) FROM items i JOIN receipts r ON r.id = i.receiptId
                 WHERE r.deletedAt IS NULL AND i.categoryId IN
                   (SELECT k.id FROM categories k WHERE k.id = c.id OR k.parentId = c.id)) AS usage
        FROM categories c ORDER BY c.archived, c.position, c.name
        """,
    )
    fun observeAllForSettings(): Flow<List<CategoryWithUsage>>

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM categories")
    suspend fun nextPosition(): Int

    @Insert
    suspend fun insert(category: CategoryEntity): Long

    @Query(
        "UPDATE categories SET name = :name, parentId = :parentId, icon = :icon, color = :color, " +
            "archived = :archived WHERE id = :id",
    )
    suspend fun update(id: Long, name: String, parentId: Long?, icon: String?, color: Long?, archived: Boolean)

    @Query("SELECT COUNT(*) FROM categories WHERE parentId = :id")
    suspend fun childCount(id: Long): Int

    @Query("SELECT COUNT(*) FROM items WHERE categoryId = :id")
    suspend fun itemCount(id: Long): Int

    @Query("UPDATE items SET categoryId = :to WHERE categoryId = :from")
    suspend fun moveItems(from: Long, to: Long)

    @Query("UPDATE category_rules SET categoryId = :to WHERE categoryId = :from")
    suspend fun moveRules(from: Long, to: Long)

    @Query("DELETE FROM categories WHERE id = :id AND NOT EXISTS (SELECT 1 FROM categories WHERE parentId = :id)")
    suspend fun deleteRow(id: Long)

    /**
     * Deletes a category without subcategories. Its items and rules move to [moveTo],
     * so no item loses its category.
     */
    @Transaction
    suspend fun delete(id: Long, moveTo: Long) {
        require(id != moveTo)
        check(childCount(id) == 0) { "Category has subcategories" }
        moveItems(id, moveTo)
        moveRules(id, moveTo)
        deleteRow(id)
    }
}

@Dao
interface CurrencyDao {
    @Query("SELECT * FROM currencies ORDER BY position, code")
    fun observeAll(): Flow<List<CurrencyEntity>>

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM currencies")
    suspend fun nextPosition(): Int

    @Insert(onConflict = androidx.room.OnConflictStrategy.IGNORE)
    suspend fun insert(currency: CurrencyEntity)

    @Query("UPDATE currencies SET isDefault = (code = :code)")
    suspend fun setDefault(code: String)

    @Query("SELECT code FROM currencies WHERE isDefault = 1 LIMIT 1")
    suspend fun defaultCode(): String?

    /** The main currency is always shown. */
    @Query("UPDATE currencies SET isMain = (code = :code), isShown = (isShown OR code = :code)")
    suspend fun setMain(code: String)

    @Query("UPDATE currencies SET isShown = :shown WHERE code = :code AND (isMain = 0 OR :shown = 1)")
    suspend fun setShown(code: String, shown: Boolean)

    /** Removing a currency from the list never touches receipts that use it. */
    @Query("DELETE FROM currencies WHERE code = :code AND isDefault = 0 AND isMain = 0")
    suspend fun deleteIfNotDefault(code: String)
}
