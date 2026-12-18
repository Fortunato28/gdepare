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

    @Query("SELECT * FROM wallet_payments WHERE status != 'DUPLICATE' ORDER BY postedAt DESC")
    fun observeAll(): Flow<List<WalletPaymentEntity>>

    @Query("SELECT COUNT(*) FROM wallet_payments WHERE status = 'UNMATCHED'")
    fun observeUnmatchedCount(): Flow<Int>

    @Query("UPDATE wallet_payments SET status = :status, receiptId = :receiptId WHERE id = :id")
    suspend fun setStatus(id: Long, status: PaymentStatus, receiptId: Long?)

    /**
     * Receipt for a payment: same amount and currency, a sale, not in trash, not linked to another
     * payment, time within [windowMs]. An expense from an email or another app may come hours after the
     * card payment (a Wolt order is charged when placed, its email comes on delivery). Closest in time first.
     */
    @Query(
        """
        SELECT r.id FROM receipts r
        WHERE r.deletedAt IS NULL AND r.type = 'SALE' AND r.totalAmount = :amount AND r.currency = :currency
          AND COALESCE(r.issuedAt, r.createdAt) - :at BETWEEN -(
              CASE WHEN r.source = 'RECURRING' THEN $RECURRING_WINDOW_MS ELSE :windowMs END
          ) AND (
              CASE WHEN r.source = 'RECURRING' THEN $RECURRING_WINDOW_MS
                   WHEN r.source IN ('EMAIL', 'APP') THEN $AFTER_PAYMENT_WINDOW_MS ELSE :windowMs END
          )
          AND NOT EXISTS (SELECT 1 FROM wallet_payments w WHERE w.receiptId = r.id)
        ORDER BY ABS(COALESCE(r.issuedAt, r.createdAt) - :at)
        LIMIT 1
        """,
    )
    suspend fun findReceipt(amount: Long, currency: String, at: Long, windowMs: Long): Long?

    /**
     * Receipts from the tax office that the exact-total match can't find: paid partly by card (the rest in
     * credits or vouchers) or bought for delivery (the receipt is printed when the order is handed over,
     * hours after the card was charged). Same currency, from 30 min before to [afterMs] after the payment.
     */
    @Query(
        """
        SELECT r.id, r.totalAmount, COALESCE(r.issuedAt, r.createdAt) AS at, s.name AS storeName, m.name AS merchantName,
               (SELECT rr.responseBody FROM raw_receipts rr WHERE rr.receiptId = r.id ORDER BY rr.id DESC LIMIT 1) AS body
        FROM receipts r
        LEFT JOIN stores s ON s.id = r.storeId
        LEFT JOIN merchants m ON m.id = s.merchantId
        WHERE r.deletedAt IS NULL AND r.type = 'SALE' AND r.status = 'FETCHED' AND r.currency = :currency
          AND COALESCE(r.issuedAt, r.createdAt) - :at BETWEEN -$MATCH_WINDOW_MS AND :afterMs
          AND NOT EXISTS (SELECT 1 FROM wallet_payments w WHERE w.receiptId = r.id)
        """,
    )
    suspend fun fiscalCandidates(currency: String, at: Long, afterMs: Long = AFTER_PAYMENT_WINDOW_MS): List<FiscalCandidate>

    /** What a linked receipt looks like next to its card payment (to tell an unusual link). */
    @Query(
        """
        SELECT r.totalAmount, COALESCE(r.issuedAt, r.createdAt) AS at, r.currency, s.name AS storeName, r.note
        FROM receipts r LEFT JOIN stores s ON s.id = r.storeId WHERE r.id = :id
        """,
    )
    suspend fun receiptBrief(id: Long): ReceiptBrief?

    @Query("SELECT id FROM wallet_payments WHERE status = 'UNMATCHED' AND amount IS NOT NULL ORDER BY postedAt")
    suspend fun unmatchedIds(): List<Long>

    /** Tries to link one unmatched payment to a receipt. Returns the receipt id or null. */
    @Transaction
    suspend fun match(paymentId: Long, windowMs: Long = MATCH_WINDOW_MS): Long? {
        val p = payment(paymentId) ?: return null
        if (p.status != PaymentStatus.UNMATCHED || p.amount == null || p.currency == null) return null
        val receiptId = findReceipt(p.amount, p.currency, p.postedAt, windowMs)
            ?: fiscalCandidates(p.currency, p.postedAt).filter { c ->
                val card = c.body?.let(dev.anton.finance.fiscal.FiscalReceiptParser::cardPartOfSplit)
                if (card != null) card == p.amount
                else c.totalAmount == p.amount && (isDelivery(c.storeName) || isDelivery(c.merchantName) || isDelivery(p.merchant))
            }.minByOrNull { kotlin.math.abs(it.at - p.postedAt) }?.id
            ?: return null
        setStatus(paymentId, PaymentStatus.MATCHED, receiptId)
        return receiptId
    }

    /** Runs matching for every unmatched payment (after a receipt is downloaded or added). Returns matched payment ids. */
    @Transaction
    suspend fun matchAll(): List<Long> = unmatchedIds().filter { match(it) != null }

    // ---- the same transaction notified again (Google Wallet updates its notification) ----

    /** The payment this notification already belongs to: same Wallet notification, amount and currency, within a day. */
    @Query(
        """
        SELECT * FROM wallet_payments
        WHERE notificationKey = :key AND amount = :amount AND currency = :currency AND status != 'DUPLICATE'
          AND ABS(postedAt - :at) <= $SAME_TRANSACTION_MS
        ORDER BY postedAt LIMIT 1
        """,
    )
    suspend fun sameTransaction(key: String, amount: Long, currency: String, at: Long): WalletPaymentEntity?

    @Query("SELECT EXISTS(SELECT 1 FROM wallet_payments WHERE notificationKey = :key AND postedAt = :at)")
    suspend fun seen(key: String, at: Long): Boolean

    @Query("SELECT * FROM wallet_payments WHERE notificationKey IS NOT NULL AND amount IS NOT NULL AND status != 'DUPLICATE' ORDER BY postedAt, id")
    suspend fun paymentsWithKeys(): List<WalletPaymentEntity>

    @Query("UPDATE wallet_payments SET merchant = :merchant WHERE id = :id")
    suspend fun setMerchant(id: Long, merchant: String)

    /** A "no receipt" expense made from this payment takes the better merchant name. */
    @Query("UPDATE receipts SET note = :name WHERE id = :receiptId AND source = 'WALLET'")
    suspend fun renameWalletReceipt(receiptId: Long, name: String)

    @Query(
        "UPDATE items SET name = :name, normalizedName = :pattern WHERE receiptId = :receiptId " +
            "AND (SELECT source FROM receipts WHERE id = :receiptId) = 'WALLET'",
    )
    suspend fun renameWalletItem(receiptId: Long, name: String, pattern: String)

    /** Only a guessed category (not one I chose) is replaced by a better guess. */
    @Query(
        "UPDATE items SET categoryId = :categoryId WHERE receiptId = :receiptId AND categorySource = 'RULE' " +
            "AND (SELECT source FROM receipts WHERE id = :receiptId) = 'WALLET'",
    )
    suspend fun setWalletCategory(receiptId: Long, categoryId: Long)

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

    /** An expense already made from this payment email (trashed ones count too: never made twice). */
    @Query(
        "SELECT r.id FROM raw_receipts w JOIN receipts r ON r.id = w.receiptId " +
            "WHERE w.qrUrl = :key AND r.totalAmount = :amount AND r.currency = :currency LIMIT 1",
    )
    suspend fun emailExpense(key: String, amount: Long, currency: String): Long?

    @Query("SELECT id FROM categories WHERE stableKey = :key AND archived = 0")
    suspend fun categoryIdByKey(key: String): Long?

    @Query("SELECT id FROM accounts WHERE isDefault = 1 AND archived = 0 LIMIT 1")
    suspend fun defaultAccountId(): Long?

    @Insert
    suspend fun insertReceipt(receipt: ReceiptEntity): Long

    @Insert
    suspend fun insertItem(item: ItemEntity): Long

    @Insert
    suspend fun insertRaw(raw: RawReceiptEntity): Long

    /** Expenses made from an app's charge whose email also became an expense (same booking and amount). */
    @Query(
        "SELECT ra.id FROM raw_receipts a JOIN receipts ra ON ra.id = a.receiptId " +
            "JOIN raw_receipts e ON e.qrUrl = a.qrUrl AND e.receiptId <> a.receiptId JOIN receipts re ON re.id = e.receiptId " +
            "WHERE ra.source = 'APP' AND re.source = 'EMAIL' AND ra.deletedAt IS NULL AND re.deletedAt IS NULL " +
            "AND ra.totalAmount = re.totalAmount AND ra.currency = re.currency",
    )
    suspend fun appEmailTwins(): List<Long>

    @Query(
        "SELECT r.id AS id, w.qrUrl AS `key`, r.note AS name, w.responseBody AS raw FROM raw_receipts w " +
            "JOIN receipts r ON r.id = w.receiptId WHERE w.qrUrl LIKE 'grab:%' AND r.source = 'EMAIL' AND r.deletedAt IS NULL",
    )
    suspend fun grabEmailExpenses(): List<StoredAppExpense>

    @Query("UPDATE raw_receipts SET qrUrl = :key WHERE receiptId = :id")
    suspend fun setRawKey(id: Long, key: String)

    @Query("UPDATE receipts SET note = :name WHERE id = :id")
    suspend fun renameEmailExpense(id: Long, name: String)

    @Query("UPDATE receipts SET deletedAt = :at WHERE id = :id AND deletedAt IS NULL")
    suspend fun trashReceipt(id: Long, at: Long)

    @Query("SELECT source FROM receipts WHERE id = :id")
    suspend fun receiptSource(id: Long): String?

    @Query("UPDATE receipts SET note = :name, source = :source WHERE id = :id AND source = 'APP'")
    suspend fun renameAppExpense(id: Long, source: String, name: String)

    /** The name always; the category only if I didn't choose it. */
    @Query(
        "UPDATE items SET name = :name, normalizedName = :normalized, " +
            "categoryId = CASE WHEN categorySource IS NULL OR categorySource = 'AUTO' THEN COALESCE(:categoryId, categoryId) ELSE categoryId END, " +
            "categorySource = CASE WHEN categorySource IS NULL OR categorySource = 'AUTO' THEN CASE WHEN :categoryId IS NULL THEN categorySource ELSE :categorySource END ELSE categorySource END " +
            "WHERE receiptId = :id",
    )
    suspend fun renameAppItem(id: Long, name: String, normalized: String, categoryId: Long?, categorySource: String)

    @Query("UPDATE raw_receipts SET responseBody = responseBody || :more WHERE receiptId = :id")
    suspend fun appendRaw(id: Long, more: String)

    /** An expense made from an app's charge notification takes the name and category its email gives. */
    @Transaction
    suspend fun completeAppExpense(
        id: Long, source: String, name: String, normalized: String, categoryId: Long?, categorySource: String, raw: String,
    ) {
        renameAppItem(id, name, normalized, categoryId, categorySource)
        renameAppExpense(id, source, name)
        appendRaw(id, "\n\n" + raw)
    }

    /** The expense, its one item and the email text it came from, together. */
    @Transaction
    suspend fun insertEmailExpense(receipt: ReceiptEntity, item: ItemEntity, raw: RawReceiptEntity): Long {
        val id = insertReceipt(receipt)
        insertItem(item.copy(receiptId = id))
        insertRaw(raw.copy(receiptId = id))
        return id
    }

    companion object {
        private val delivery = Regex("""(?iu)\b(wolt|glovo|foodpanda|donesi|mr\.? ?d\b)""")
        fun isDelivery(name: String?) = name != null && delivery.containsMatchIn(name)

        /** Terminal time vs fiscal time differ by 1-2 minutes; manual entries can be a bit later. */
        const val MATCH_WINDOW_MS = 30 * 60 * 1000L

        /** Wallet updates its notification within minutes to hours; a day is a safe bound. */
        const val SAME_TRANSACTION_MS = 24 * 60 * 60 * 1000L

        /** Email or app expense after its card payment: delivery, end of a rental. */
        const val AFTER_PAYMENT_WINDOW_MS = 6 * 60 * 60 * 1000L

        /** A subscription is created at noon of its due date; the bank may charge any time around it. */
        const val RECURRING_WINDOW_MS = 36 * 60 * 60 * 1000L
    }
}

data class FiscalCandidate(
    val id: Long,
    val totalAmount: Long?,
    val at: Long,
    val storeName: String?,
    val merchantName: String?,
    val body: String?,
)

data class ReceiptBrief(val totalAmount: Long?, val at: Long, val currency: String, val storeName: String?, val note: String?)

/** An expense made from an app's email, with the key and text it was read from. */
data class StoredAppExpense(val id: Long, val key: String, val name: String?, val raw: String?)
