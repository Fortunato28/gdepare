package dev.anton.finance.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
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
}
