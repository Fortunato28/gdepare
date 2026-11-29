package dev.anton.finance.data.db

import androidx.room.Dao
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

data class PhotoFile(val id: Long, val relativePath: String, val takenAt: Long, val status: ReceiptStatus)

@Dao
interface PhotoDao {
    @Query("SELECT p.id, p.relativePath, p.takenAt, r.status FROM receipt_photos p JOIN receipts r ON r.id = p.receiptId")
    fun observeAll(): Flow<List<PhotoFile>>

    /**
     * Photos that may be removed: older than [cutoff], and only of receipts fully downloaded from
     * the tax office (their data is stored). No-QR / failed / pending / manual photos are never returned.
     */
    @Query(
        "SELECT p.id, p.relativePath, p.takenAt, r.status FROM receipt_photos p JOIN receipts r ON r.id = p.receiptId " +
            "WHERE r.status = 'FETCHED' AND p.takenAt < :cutoff",
    )
    suspend fun removable(cutoff: Long): List<PhotoFile>

    @Query("DELETE FROM receipt_photos WHERE id = :id")
    suspend fun deleteRow(id: Long)
}
