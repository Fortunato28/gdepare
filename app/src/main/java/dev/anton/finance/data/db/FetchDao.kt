package dev.anton.finance.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import dev.anton.finance.fiscal.ItemNames
import dev.anton.finance.fiscal.ParsedReceipt

@Dao
interface FetchDao {
    @Query("SELECT * FROM receipts WHERE id = :id")
    suspend fun receipt(id: Long): ReceiptEntity?

    @Query("SELECT * FROM raw_receipts WHERE receiptId = :receiptId ORDER BY id LIMIT 1")
    suspend fun firstRaw(receiptId: Long): RawReceiptEntity?

    @Query("SELECT id FROM receipts WHERE status = 'PENDING' AND deletedAt IS NULL")
    suspend fun pendingIds(): List<Long>

    /** Receipts whose download was given up, scanned after [since]. */
    @Query("SELECT id FROM receipts WHERE status = 'FAILED' AND deletedAt IS NULL AND createdAt > :since")
    suspend fun failedIds(since: Long): List<Long>

    @Query("UPDATE receipts SET status = :status WHERE id = :id")
    suspend fun setStatus(id: Long, status: ReceiptStatus)

    @Query(
        "UPDATE raw_receipts SET httpStatus = :httpStatus, responseBody = COALESCE(:body, responseBody), " +
            "fetchedAt = :at, errorMessage = :error, attempts = attempts + 1 WHERE id = :rawId",
    )
    suspend fun recordAttempt(rawId: Long, httpStatus: Int?, body: String?, at: Long, error: String?)

    @Query(
        "UPDATE raw_receipts SET httpStatus = :httpStatus, responseBody = :body, fetchedAt = :at, " +
            "parserVersion = :parserVersion, errorMessage = NULL, attempts = attempts + 1 WHERE id = :rawId",
    )
    suspend fun recordSuccess(rawId: Long, httpStatus: Int, body: String, at: Long, parserVersion: Int)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMerchant(merchant: MerchantEntity): Long

    @Query("SELECT id FROM merchants WHERE pib = :pib")
    suspend fun merchantId(pib: String): Long

    @Query("UPDATE merchants SET name = :name WHERE id = :id AND :name != ''")
    suspend fun renameMerchant(id: Long, name: String)

    @Query(
        "SELECT id FROM stores WHERE merchantId = :merchantId " +
            "AND ((:code IS NOT NULL AND locationCode = :code) OR (:code IS NULL AND locationCode IS NULL AND name = :name)) LIMIT 1",
    )
    suspend fun findStore(merchantId: Long, code: String?, name: String): Long?

    @Insert
    suspend fun insertStore(store: StoreEntity): Long

    @Query("UPDATE stores SET name = :name, address = :address WHERE id = :id")
    suspend fun updateStore(id: Long, name: String, address: String?)

    @Query("SELECT id FROM receipts WHERE pfrNumber = :pfr AND id != :exceptId LIMIT 1")
    suspend fun receiptIdByPfr(pfr: String, exceptId: Long): Long?

    @Query("UPDATE receipt_photos SET receiptId = :to WHERE receiptId = :from")
    suspend fun movePhotos(from: Long, to: Long)

    @Query("UPDATE receipts SET deletedAt = NULL WHERE id = :id")
    suspend fun restore(id: Long)

    @Query("UPDATE raw_receipts SET receiptId = :to WHERE receiptId = :from")
    suspend fun moveRaw(from: Long, to: Long)

    @Query("SELECT COUNT(*) FROM items WHERE receiptId = :receiptId")
    suspend fun itemCount(receiptId: Long): Int

    @Query(
        "DELETE FROM receipts WHERE id = :id AND source != 'MANUAL' " +
            "AND NOT EXISTS (SELECT 1 FROM receipt_photos WHERE receiptId = :id) " +
            "AND NOT EXISTS (SELECT 1 FROM items WHERE receiptId = :id) " +
            "AND NOT EXISTS (SELECT 1 FROM raw_receipts WHERE receiptId = :id)",
    )
    suspend fun deleteEmptyReceipt(id: Long)

    @Query(
        "UPDATE receipts SET pfrNumber = :pfr, issuedAt = :issuedAt, totalAmount = :total, currency = 'RSD', " +
            "paymentMethod = :payment, storeId = :storeId, type = :type, invoiceType = :invoiceType, " +
            "status = 'FETCHED' WHERE id = :id",
    )
    suspend fun fillReceipt(
        id: Long,
        pfr: String,
        issuedAt: Long,
        total: Long,
        payment: String?,
        storeId: Long,
        type: ReceiptType,
        invoiceType: Int,
    )

    @Insert
    suspend fun insertItems(items: List<ItemEntity>)

    @Query("SELECT categoryId FROM category_rules WHERE pattern = :pattern")
    suspend fun ruleFor(pattern: String): Long?

    /**
     * Stores a successful download. If another receipt already has this fiscal number
     * (same receipt scanned twice), photos and raw data move there and this one is removed.
     * Returns the id of the receipt that now holds the data.
     */
    @Transaction
    suspend fun applyFetched(
        receiptId: Long,
        rawId: Long,
        httpStatus: Int,
        body: String,
        parsed: ParsedReceipt,
        parserVersion: Int,
        now: Long,
    ): Long {
        recordSuccess(rawId, httpStatus, body, now, parserVersion)

        val duplicateOf = receiptIdByPfr(parsed.pfrNumber, receiptId)
        if (duplicateOf != null) {
            restore(duplicateOf)
            movePhotos(receiptId, duplicateOf)
            moveRaw(receiptId, duplicateOf)
            deleteEmptyReceipt(receiptId)
            return duplicateOf
        }

        insertMerchant(MerchantEntity(pib = parsed.merchantPib, name = parsed.merchantName))
        val merchantId = merchantId(parsed.merchantPib)
        renameMerchant(merchantId, parsed.merchantName)

        val storeId = findStore(merchantId, parsed.locationCode, parsed.storeName)
            ?.also { updateStore(it, parsed.storeName, parsed.address) }
            ?: insertStore(
                StoreEntity(
                    merchantId = merchantId,
                    name = parsed.storeName,
                    address = parsed.address,
                    locationCode = parsed.locationCode,
                ),
            )

        fillReceipt(
            id = receiptId,
            pfr = parsed.pfrNumber,
            issuedAt = parsed.issuedAt,
            total = parsed.totalAmount,
            payment = parsed.paymentMethod,
            storeId = storeId,
            type = if (parsed.isRefund) ReceiptType.REFUND else ReceiptType.SALE,
            invoiceType = parsed.invoiceType,
        )

        // Never touch items that already exist (they may carry manual categories).
        if (itemCount(receiptId) == 0) {
            insertItems(
                parsed.items.mapIndexed { index, item ->
                    val normalized = ItemNames.normalize(item.name)
                    val ruleCategory = ruleFor(normalized)
                    ItemEntity(
                        receiptId = receiptId,
                        position = index,
                        name = item.name,
                        normalizedName = normalized,
                        quantity = item.quantity,
                        unitPrice = item.unitPrice,
                        totalAmount = item.totalAmount,
                        gtin = item.gtin,
                        vatLabel = item.vatLabel,
                        vatRateBp = item.vatRateBp,
                        categoryId = ruleCategory,
                        categorySource = ruleCategory?.let { CategorySource.RULE },
                    )
                },
            )
        }
        return receiptId
    }
}
