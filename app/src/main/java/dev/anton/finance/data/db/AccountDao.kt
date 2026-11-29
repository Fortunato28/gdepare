package dev.anton.finance.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/** One spending for balance calculation. */
data class AccountSpend(
    val accountId: Long,
    val currency: String,
    val totalAmount: Long,
    val type: ReceiptType,
    val occurredAt: Long,
)

@Dao
interface AccountDao {
    @Query("SELECT * FROM accounts ORDER BY archived, position, name")
    fun observeAll(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts WHERE archived = 0 ORDER BY position, name")
    suspend fun active(): List<AccountEntity>

    @Query("SELECT * FROM account_adjustments ORDER BY at DESC")
    fun observeAdjustments(): Flow<List<AccountAdjustmentEntity>>

    @Query(
        "SELECT accountId, currency, totalAmount, type, COALESCE(issuedAt, createdAt) AS occurredAt FROM receipts " +
            "WHERE accountId IS NOT NULL AND deletedAt IS NULL AND totalAmount IS NOT NULL",
    )
    fun observeSpends(): Flow<List<AccountSpend>>

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM accounts")
    suspend fun nextPosition(): Int

    @Insert
    suspend fun insert(account: AccountEntity): Long

    @Query(
        "UPDATE accounts SET name = :name, icon = :icon, color = :color, currency = :currency, kind = :kind, " +
            "cardMatch = :cardMatch, archived = :archived WHERE id = :id",
    )
    suspend fun update(
        id: Long, name: String, icon: String?, color: Long?, currency: String, kind: AccountKind,
        cardMatch: String?, archived: Boolean,
    )

    @Query("UPDATE accounts SET isDefault = (id = :id)")
    suspend fun setDefault(id: Long)

    @Insert
    suspend fun insertAdjustment(adjustment: AccountAdjustmentEntity): Long

    @Query("SELECT id FROM accounts WHERE isDefault = 1 AND archived = 0 LIMIT 1")
    suspend fun defaultId(): Long?

    @Query("SELECT id FROM accounts WHERE kind = 'CASH' AND archived = 0 ORDER BY isDefault DESC, position LIMIT 1")
    suspend fun cashId(): Long?

    @Query("SELECT accountId FROM receipts WHERE id = :receiptId")
    suspend fun accountOf(receiptId: Long): Long?

    @Query("SELECT paymentMethod FROM receipts WHERE id = :receiptId")
    suspend fun paymentMethodOf(receiptId: Long): String?

    @Query("UPDATE receipts SET accountId = :accountId WHERE id = :receiptId")
    suspend fun setReceiptAccount(receiptId: Long, accountId: Long?)

    @Query("UPDATE receipts SET accountId = :to WHERE accountId = :from")
    suspend fun moveReceipts(from: Long, to: Long)

    @Query("UPDATE account_adjustments SET accountId = :to WHERE accountId = :from")
    suspend fun moveAdjustments(from: Long, to: Long)

    @Query("DELETE FROM accounts WHERE id = :id")
    suspend fun deleteRow(id: Long)

    /**
     * Deletes an account; its expenses and balance corrections move to [moveTo], so no spending is lost.
     * If it was the default, [moveTo] becomes the default.
     */
    @Transaction
    suspend fun delete(id: Long, moveTo: Long) {
        require(id != moveTo)
        val wasDefault = defaultId() == id
        moveReceipts(id, moveTo)
        moveAdjustments(id, moveTo)
        deleteRow(id)
        if (wasDefault) setDefault(moveTo)
    }
}
