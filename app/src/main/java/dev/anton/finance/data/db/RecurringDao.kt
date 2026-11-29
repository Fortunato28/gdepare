package dev.anton.finance.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface RecurringDao {
    @Query("SELECT * FROM recurring_expenses ORDER BY paused, name")
    fun observeAll(): Flow<List<RecurringEntity>>

    @Query("SELECT * FROM recurring_expenses WHERE paused = 0")
    suspend fun active(): List<RecurringEntity>

    @Query("SELECT * FROM recurring_expenses WHERE id = :id")
    suspend fun get(id: Long): RecurringEntity?

    @Insert
    suspend fun insert(r: RecurringEntity): Long

    @Update
    suspend fun update(r: RecurringEntity)

    /** Created expenses stay; they only lose the link. */
    @Query("UPDATE receipts SET recurringId = NULL WHERE recurringId = :id")
    suspend fun unlinkReceipts(id: Long)

    @Query("DELETE FROM recurring_expenses WHERE id = :id")
    suspend fun deleteRow(id: Long)

    @Transaction
    suspend fun delete(id: Long) {
        unlinkReceipts(id)
        deleteRow(id)
    }

    @Query("SELECT * FROM receipts WHERE id = :id")
    suspend fun receipt(id: Long): ReceiptEntity?

    @Query("SELECT s.name FROM receipts r JOIN stores s ON s.id = r.storeId WHERE r.id = :id")
    suspend fun storeName(id: Long): String?

    @Query("SELECT m.name FROM receipts r JOIN stores s ON s.id = r.storeId JOIN merchants m ON m.id = s.merchantId WHERE r.id = :id")
    suspend fun merchantName(id: Long): String?

    @Query(
        "SELECT categoryId FROM items WHERE receiptId = :id AND categoryId IS NOT NULL " +
            "GROUP BY categoryId ORDER BY SUM(totalAmount) DESC LIMIT 1",
    )
    suspend fun topCategory(id: Long): Long?

    /** By name, or by the stable key of a starter category with that English name (names follow the language). */
    @Query(
        "SELECT id FROM categories WHERE archived = 0 AND (name = :name OR stableKey = :key OR stableKey LIKE '%.' || :key) " +
            "ORDER BY (name = :name) DESC, parentId IS NOT NULL LIMIT 1",
    )
    suspend fun categoryIdByNameOrKey(name: String, key: String): Long?

    suspend fun categoryIdByName(name: String): Long? = categoryIdByNameOrKey(name, Seed.slug(name))

    @Query("UPDATE receipts SET recurringId = :recurringId WHERE id = :receiptId")
    suspend fun linkReceipt(receiptId: Long, recurringId: Long)

    @Query("UPDATE recurring_expenses SET lastCreatedDate = :date WHERE id = :id")
    suspend fun setLastCreated(id: Long, date: String)

    @Query("SELECT id FROM accounts WHERE isDefault = 1 AND archived = 0 LIMIT 1")
    suspend fun defaultAccountId(): Long?

    @Query("SELECT name FROM categories WHERE id = :id")
    suspend fun categoryName(id: Long): String?

    @Insert
    suspend fun insertReceipt(receipt: ReceiptEntity): Long

    @Insert
    suspend fun insertItem(item: ItemEntity): Long

    /** One expense for one due date, and the progress marker, atomically (never twice). */
    @Transaction
    suspend fun createOccurrence(r: RecurringEntity, date: String, at: Long, now: Long): Long {
        val fresh = get(r.id) ?: return -1
        if (fresh.lastCreatedDate != null && fresh.lastCreatedDate >= date) return -1
        val receiptId = insertReceipt(
            ReceiptEntity(
                source = ReceiptSource.RECURRING,
                type = ReceiptType.SALE,
                status = ReceiptStatus.MANUAL,
                issuedAt = at,
                totalAmount = r.amount,
                currency = r.currency,
                note = r.name,
                createdAt = now,
                accountId = r.accountId ?: defaultAccountId(),
                recurringId = r.id,
            ),
        )
        insertItem(
            ItemEntity(
                receiptId = receiptId,
                position = 0,
                name = r.name.ifEmpty { categoryName(r.categoryId).orEmpty() },
                quantity = 1000,
                unitPrice = r.amount,
                totalAmount = r.amount,
                categoryId = r.categoryId,
                categorySource = CategorySource.MANUAL,
            ),
        )
        setLastCreated(r.id, date)
        return receiptId
    }
}
