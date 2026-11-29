package dev.anton.finance.ocr

import dev.anton.finance.data.PhotoStore
import dev.anton.finance.data.db.OcrDao
import dev.anton.finance.data.db.OcrResultEntity
import dev.anton.finance.data.db.ReceiptStatus
import dev.anton.finance.util.Time
import java.time.LocalTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

class OcrRepository(
    private val dao: OcrDao,
    private val engine: OcrEngine,
    private val photos: PhotoStore,
    private val clock: () -> Long = System::currentTimeMillis,
    /** Applies a draft to the receipt (amount, date, shop, products, category, default account). */
    private val apply: suspend (receiptId: Long, draft: ReceiptDraft) -> Unit = { _, _ -> },
) {
    fun observeLatest(receiptId: Long): Flow<OcrResultEntity?> = dao.observeLatest(receiptId)
    suspend fun latest(receiptId: Long): OcrResultEntity? = dao.latest(receiptId)

    enum class Outcome { DONE, NEEDS_DOWNLOAD, SKIPPED }

    /** Reads all photos of a no-QR receipt and stores the text and the draft values. */
    suspend fun process(receiptId: Long): Outcome = withContext(Dispatchers.Default) {
        val status = dao.status(receiptId)
        if (status != ReceiptStatus.NO_QR && status != ReceiptStatus.RECOGNIZED) return@withContext Outcome.SKIPPED
        if (!engine.modelsReady() && !withContext(Dispatchers.IO) { engine.ensureModels() }) {
            return@withContext Outcome.NEEDS_DOWNLOAD
        }
        val texts = dao.photos(receiptId).flatMap { engine.recognize(photos.file(it)) }
        if (texts.isEmpty()) return@withContext Outcome.SKIPPED
        val draft = ReceiptTextParser.parse(texts, Time.today())
        dao.insert(
            OcrResultEntity(
                receiptId = receiptId,
                text = texts.joinToString("\n\n----\n\n"),
                engine = OcrEngine.ENGINE,
                languages = OcrEngine.LANGUAGES.joinToString("+"),
                total = draft.total,
                currency = draft.currency,
                date = draft.date?.let { Time.toEpochMillis(it, LocalTime.NOON) },
                shop = draft.shop,
                createdAt = clock(),
            ),
        )
        // No question asked: the receipt is filled in right away and marked "read from photo" to check later.
        if (draft.total != null) apply(receiptId, draft)
        Outcome.DONE
    }
}
