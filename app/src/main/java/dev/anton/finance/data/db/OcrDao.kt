package dev.anton.finance.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface OcrDao {
    @Insert
    suspend fun insert(r: OcrResultEntity): Long

    @Query("SELECT * FROM ocr_results WHERE receiptId = :receiptId ORDER BY id DESC LIMIT 1")
    fun observeLatest(receiptId: Long): Flow<OcrResultEntity?>

    @Query("SELECT * FROM ocr_results WHERE receiptId = :receiptId ORDER BY id DESC LIMIT 1")
    suspend fun latest(receiptId: Long): OcrResultEntity?

    @Query("SELECT relativePath FROM receipt_photos WHERE receiptId = :receiptId ORDER BY position")
    suspend fun photos(receiptId: Long): List<String>

    @Query("SELECT status FROM receipts WHERE id = :receiptId")
    suspend fun status(receiptId: Long): ReceiptStatus?

    /** Photographed receipts (not this one) with the same amount on the same day: maybe the same receipt. */
    @Query(
        "SELECT id, status, issuedAt, note, pfrNumber FROM receipts WHERE id != :receiptId AND deletedAt IS NULL " +
            "AND totalAmount = :total AND currency = :currency AND issuedAt >= :from AND issuedAt < :to " +
            "AND source IN ('CAMERA', 'GALLERY') AND status IN ('RECOGNIZED', 'MANUAL', 'FETCHED') ORDER BY id",
    )
    suspend fun sameAmountSameDay(receiptId: Long, total: Long, currency: String, from: Long, to: Long): List<SameReceiptCandidate>

    @Query("SELECT COALESCE(MAX(position) + 1, 0) FROM receipt_photos WHERE receiptId = :receiptId")
    suspend fun nextPhotoPosition(receiptId: Long): Int

    @Query("UPDATE receipt_photos SET receiptId = :into, position = position + :shift WHERE receiptId = :from")
    suspend fun movePhotos(from: Long, into: Long, shift: Int)

    @Query("UPDATE ocr_results SET receiptId = :into WHERE receiptId = :from")
    suspend fun moveOcr(from: Long, into: Long)

    @Query("UPDATE receipts SET deletedAt = :now WHERE id = :id")
    suspend fun trash(id: Long, now: Long)

    /** Confirmed or applied receipts read from photos, newest first: candidates for English names. */
    @Query(
        "SELECT id FROM receipts WHERE deletedAt IS NULL AND source IN ('CAMERA', 'GALLERY') " +
            "AND status IN ('RECOGNIZED', 'MANUAL') ORDER BY id DESC",
    )
    suspend fun photoReceipts(): List<Long>

    @Query("SELECT id, name, totalAmount FROM items WHERE receiptId = :receiptId ORDER BY position")
    suspend fun itemNames(receiptId: Long): List<NamedItem>

    /** New name for a product; a category GdePare chose is dropped so it is decided again by the new name. */
    @Query(
        "UPDATE items SET name = :name, normalizedName = :normalized, " +
            "categoryId = CASE WHEN categorySource = 'AUTO' THEN NULL ELSE categoryId END, " +
            "categorySource = CASE WHEN categorySource = 'AUTO' THEN NULL ELSE categorySource END WHERE id = :id",
    )
    suspend fun renameItem(id: Long, name: String, normalized: String)

    /** The same receipt photographed again: its photos and readings join [into]; the copy goes to the trash. */
    @Transaction
    suspend fun mergeInto(from: Long, into: Long, now: Long) {
        movePhotos(from, into, nextPhotoPosition(into))
        moveOcr(from, into)
        trash(from, now)
    }
}

data class NamedItem(val id: Long, val name: String, val totalAmount: Long)

data class SameReceiptCandidate(
    val id: Long,
    val status: ReceiptStatus,
    val issuedAt: Long?,
    val note: String?,
    val pfrNumber: String?,
)
