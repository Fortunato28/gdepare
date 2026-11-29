package dev.anton.finance.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface WalletDao {
    /** Returns -1 if this notification was already saved. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(payment: WalletPaymentEntity): Long

    @Query("SELECT * FROM wallet_payments WHERE id = :id")
    suspend fun payment(id: Long): WalletPaymentEntity?

    @Query("SELECT * FROM wallet_payments ORDER BY postedAt DESC")
    fun observeAll(): Flow<List<WalletPaymentEntity>>

    @Query("SELECT COUNT(*) FROM wallet_payments WHERE status = 'UNMATCHED'")
    fun observeUnmatchedCount(): Flow<Int>

    @Query("UPDATE wallet_payments SET status = :status, receiptId = :receiptId WHERE id = :id")
    suspend fun setStatus(id: Long, status: PaymentStatus, receiptId: Long?)

    /**
     * Receipt for a payment: same amount and currency, a sale, not in trash, not linked to another
     * payment, time within [windowMs]. Closest in time first.
     */
    @Query(
        """
        SELECT r.id FROM receipts r
        WHERE r.deletedAt IS NULL AND r.type = 'SALE' AND r.totalAmount = :amount AND r.currency = :currency
          AND ABS(COALESCE(r.issuedAt, r.createdAt) - :at) <=
              CASE WHEN r.source = 'RECURRING' THEN $RECURRING_WINDOW_MS ELSE :windowMs END
          AND NOT EXISTS (SELECT 1 FROM wallet_payments w WHERE w.receiptId = r.id)
        ORDER BY ABS(COALESCE(r.issuedAt, r.createdAt) - :at)
        LIMIT 1
        """,
    )
    suspend fun findReceipt(amount: Long, currency: String, at: Long, windowMs: Long): Long?

    @Query("SELECT id FROM wallet_payments WHERE status = 'UNMATCHED' AND amount IS NOT NULL ORDER BY postedAt")
    suspend fun unmatchedIds(): List<Long>

    /** Tries to link one unmatched payment to a receipt. Returns the receipt id or null. */
    @Transaction
    suspend fun match(paymentId: Long, windowMs: Long = MATCH_WINDOW_MS): Long? {
        val p = payment(paymentId) ?: return null
        if (p.status != PaymentStatus.UNMATCHED || p.amount == null || p.currency == null) return null
        val receiptId = findReceipt(p.amount, p.currency, p.postedAt, windowMs) ?: return null
        setStatus(paymentId, PaymentStatus.MATCHED, receiptId)
        return receiptId
    }

    /** Runs matching for every unmatched payment (after a receipt is downloaded or added). Returns matched payment ids. */
    @Transaction
    suspend fun matchAll(): List<Long> = unmatchedIds().filter { match(it) != null }

    // ---- guessing a category for a payment without a receipt ----

    @Query("SELECT categoryId FROM category_rules WHERE pattern = :pattern")
    suspend fun ruleFor(pattern: String): Long?

    /** By name, or by the stable key of a starter category with that English name (names follow the language). */
    @Query(
        "SELECT id FROM categories WHERE archived = 0 AND (name = :name OR stableKey = :key OR stableKey LIKE '%.' || :key) " +
            "ORDER BY (name = :name) DESC, parentId IS NOT NULL LIMIT 1",
    )
    suspend fun categoryIdByNameOrKey(name: String, key: String): Long?

    suspend fun categoryIdByName(name: String): Long? = categoryIdByNameOrKey(name, Seed.slug(name))

    @Query("SELECT name FROM categories WHERE id = :id")
    suspend fun categoryName(id: Long): String?

    data class MerchantReceipt(val merchant: String?, val receiptId: Long)

    @Query("SELECT merchant, receiptId FROM wallet_payments WHERE receiptId IS NOT NULL")
    suspend fun linkedReceipts(): List<MerchantReceipt>

    /** Category with the most money among these receipts' items. */
    @Query(
        "SELECT categoryId FROM items WHERE receiptId IN (:receiptIds) AND categoryId IS NOT NULL " +
            "GROUP BY categoryId ORDER BY SUM(totalAmount) DESC LIMIT 1",
    )
    suspend fun topCategory(receiptIds: List<Long>): Long?

    companion object {
        /** Terminal time vs fiscal time differ by 1-2 minutes; manual entries can be a bit later. */
        const val MATCH_WINDOW_MS = 30 * 60 * 1000L

        /** A subscription is created at noon of its due date; the bank may charge any time around it. */
        const val RECURRING_WINDOW_MS = 36 * 60 * 60 * 1000L
    }
}
