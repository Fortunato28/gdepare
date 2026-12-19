package dev.anton.finance.data.db

import androidx.room.Dao
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** One bought item with what statistics need about its receipt. */
data class StatItemRow(
    val receiptId: Long,
    val at: Long,
    val name: String,
    val normalizedName: String?,
    val quantity: Long,
    val unitPrice: Long,
    val totalAmount: Long,
    val vatRateBp: Int?,
    val categoryId: Long?,
    val currency: String,
    val type: ReceiptType,
    val source: ReceiptSource,
    val storeName: String?,
    val merchantName: String?,
    val note: String?,
    val accountId: Long?,
    val paymentMethod: String?,
)

@Dao
interface StatsDao {
    /** Every item (except those paid for someone else) of every receipt not in the trash (statistics filter periods in memory). */
    @Query(
        """
        SELECT i.receiptId, COALESCE(r.issuedAt, r.createdAt) AS at, i.name, i.normalizedName, i.quantity,
               i.unitPrice, i.totalAmount, i.vatRateBp, i.categoryId, r.currency, r.type, r.source,
               s.name AS storeName, m.name AS merchantName, r.note, r.accountId, r.paymentMethod
        FROM items i
        JOIN receipts r ON r.id = i.receiptId
        LEFT JOIN stores s ON s.id = r.storeId
        LEFT JOIN merchants m ON m.id = s.merchantId
        WHERE r.deletedAt IS NULL AND i.notMine = 0
        """,
    )
    fun observeItems(): Flow<List<StatItemRow>>
}
