package dev.anton.finance.data

import android.graphics.Bitmap
import dev.anton.finance.data.db.CaptureDao
import dev.anton.finance.data.db.ItemWithCategory
import dev.anton.finance.data.db.PhotoOutcome
import dev.anton.finance.data.db.PhotoResult
import dev.anton.finance.data.db.ReceiptSource
import dev.anton.finance.data.db.ReceiptStatus
import dev.anton.finance.data.db.StoreInfo
import dev.anton.finance.fiscal.FetchScheduler
import dev.anton.finance.data.db.RawReceiptEntity
import dev.anton.finance.data.db.ReceiptEntity
import dev.anton.finance.data.db.ReceiptPhotoEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

class CaptureRepository(
    private val dao: CaptureDao,
    val photoStore: PhotoStore,
    private val fetchScheduler: FetchScheduler,
    /** A receipt without QR got a photo: read its text (stage 12), after [delaySeconds]. */
    private val readText: (receiptId: Long, delaySeconds: Long) -> Unit = { _, _ -> },
) {
    /** Saves the photo file first, then records it in the database. */
    suspend fun savePhoto(
        sessionReceiptId: Long?,
        bitmap: Bitmap,
        takenAt: Long,
        fiscalQrUrl: String?,
        source: ReceiptSource = ReceiptSource.CAMERA,
    ): PhotoResult {
        val path = withContext(Dispatchers.IO) { photoStore.saveJpeg(bitmap) }
        val result = dao.attachPhoto(sessionReceiptId, path, takenAt, fiscalQrUrl, source)
        if (result.outcome == PhotoOutcome.NEW_WITH_QR || result.outcome == PhotoOutcome.QR_ADDED) {
            fetchScheduler.enqueue(result.receiptId)
        } else if (dao.receipt(result.receiptId)?.status == ReceiptStatus.NO_QR) {
            // A little later, so further photos of the same long receipt are included; closing the camera starts it at once.
            readText(result.receiptId, 20)
        }
        return result
    }

    /** The camera closed after taking photos: read the receipt now (the worker skips receipts that have a QR). */
    fun readNow(receiptId: Long) = readText(receiptId, 0)

    /** Manual retry of a failed download. */
    suspend fun retryDownload(receiptId: Long) {
        dao.setStatus(receiptId, ReceiptStatus.PENDING)
        fetchScheduler.enqueue(receiptId, replace = true)
    }

    fun observeStoreInfo(receiptId: Long): Flow<StoreInfo?> = dao.observeStoreInfo(receiptId)

    fun observeReceipt(id: Long): Flow<ReceiptEntity?> = dao.observeReceipt(id)
    fun observePhotos(receiptId: Long): Flow<List<ReceiptPhotoEntity>> = dao.observePhotos(receiptId)
    fun observeRaw(receiptId: Long): Flow<List<RawReceiptEntity>> = dao.observeRaw(receiptId)
    fun observeItems(receiptId: Long): Flow<List<ItemWithCategory>> = dao.observeItems(receiptId)
    suspend fun photo(id: Long): ReceiptPhotoEntity? = dao.photo(id)
}
