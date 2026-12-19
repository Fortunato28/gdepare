package dev.anton.finance.ocr

import dev.anton.finance.data.PhotoStore
import dev.anton.finance.data.db.OcrDao
import dev.anton.finance.data.db.OcrResultEntity
import dev.anton.finance.data.db.ReceiptStatus
import dev.anton.finance.data.db.SameReceiptCandidate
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
    /**
     * Reads the photos with the AI, if the user allowed it (null otherwise, or when it failed: then the
     * phone's own recognition is used). [force]: asked by hand, so a pause after an AI error is ignored.
     */
    private val readWithAi: suspend (photos: List<java.io.File>, force: Boolean) -> dev.anton.finance.autocat.ReceiptReading? = { _, _ -> null },
) {
    fun observeLatest(receiptId: Long): Flow<OcrResultEntity?> = dao.observeLatest(receiptId)
    suspend fun latest(receiptId: Long): OcrResultEntity? = dao.latest(receiptId)

    enum class Outcome { DONE, NEEDS_DOWNLOAD, SKIPPED }

    /**
     * Reads all photos of a no-QR receipt and stores the text and the draft values. The phone's own
     * recognition first; the AI (if the user allowed it) only when that reading is poor. If the
     * receipt turns out to be one already saved (the same receipt photographed again), its photos join
     * that one and this one goes to the trash.
     */
    suspend fun process(receiptId: Long, force: Boolean = false): Outcome = withContext(Dispatchers.Default) {
        val status = dao.status(receiptId)
        if (status != ReceiptStatus.NO_QR && status != ReceiptStatus.RECOGNIZED) return@withContext Outcome.SKIPPED
        val files = dao.photos(receiptId).map { photos.file(it) }
        if (!engine.modelsReady() && !withContext(Dispatchers.IO) { engine.ensureModels() }) {
            return@withContext Outcome.NEEDS_DOWNLOAD
        }
        val read = files.map { engine.recognizeWith(it) }
        val texts = read.flatMap { it.texts }
        var draft = if (texts.isEmpty()) null else ReceiptTextParser.parse(texts, Time.today())
        if (draft != null) {
            dao.insert(
                OcrResultEntity(
                    receiptId = receiptId,
                    text = texts.joinToString("\n\n----\n\n"),
                    engine = OcrEngine.ENGINE,
                    languages = read.flatMap { it.languages }.distinct().joinToString("+"),
                    total = draft.total,
                    currency = draft.currency,
                    date = draft.date?.let { Time.toEpochMillis(it, LocalTime.NOON) },
                    shop = draft.shop,
                    createdAt = clock(),
                ),
            )
        }
        var invoice: String? = null
        // The AI is the last step: only when the phone's reading is poor, or when its product names are
        // in a script the user may not read (Thai…): then the AI gives them in English.
        val offline = draft
        val foreign = offline != null && goodEnough(offline) && foreignNames(offline)
        if (offline == null || !goodEnough(offline) || foreign) {
            readWithAi(files, force)?.let { ai ->
                val d = if (foreign) withNamesFrom(offline!!, ai.draft) else ai.draft
                dao.insert(
                    OcrResultEntity(
                        receiptId = receiptId,
                        text = ai.answer,
                        engine = AI_ENGINE_PREFIX + (ai.model ?: "?"),
                        languages = "",
                        total = d.total,
                        currency = d.currency,
                        date = d.date?.let { Time.toEpochMillis(it, d.time ?: LocalTime.NOON) },
                        shop = d.shop,
                        createdAt = clock(),
                    ),
                )
                draft = d
                invoice = d.invoiceNumber
            }
        }
        val d = draft ?: return@withContext Outcome.SKIPPED
        // No question asked: the receipt is filled in right away and marked "read from photo" to check later.
        if (d.total == null) return@withContext Outcome.DONE
        val target = sameReceipt(receiptId, d, invoice)
        if (target != null) {
            dao.mergeInto(receiptId, target, clock())
            apply(target, d)
        } else {
            apply(receiptId, d)
        }
        Outcome.DONE
    }

    /**
     * Receipts already read from photos whose product names are in a script the user may not read and
     * that the AI has not read since: the AI reads them once, and only the names change (amounts, the
     * user's categories and rules stay). Returns how many receipts got new names.
     */
    suspend fun translateNames(): Int = withContext(Dispatchers.Default) {
        var renamed = 0
        for (id in dao.photoReceipts()) {
            val items = dao.itemNames(id)
            val foreign = items.any { foreignName(it.name) }
            if (!foreign || dao.latest(id)?.engine?.startsWith(AI_ENGINE_PREFIX) != false) continue
            val files = dao.photos(id).map { photos.file(it) }
            val ai = readWithAi(files, false) ?: break // no AI, paused or offline: try next time
            dao.insert(
                OcrResultEntity(
                    receiptId = id, text = ai.answer, engine = AI_ENGINE_PREFIX + (ai.model ?: "?"), languages = "",
                    total = ai.draft.total, currency = ai.draft.currency, date = null, shop = ai.draft.shop, createdAt = clock(),
                ),
            )
            val names = namesByAmount(items.map { it.totalAmount }, ai.draft.items) ?: continue
            items.zip(names).forEach { (item, name) ->
                if (name != item.name) dao.renameItem(item.id, name, dev.anton.finance.fiscal.ItemNames.normalize(name))
            }
            renamed++
        }
        renamed
    }

    /**
     * An expense already saved for the same receipt: same amount and day, and the same receipt number,
     * or the same time, or (for receipts read from photos) the same shop.
     */
    private suspend fun sameReceipt(receiptId: Long, d: ReceiptDraft, invoice: String?): Long? {
        val total = d.total ?: return null
        val date = d.date ?: return null
        val from = Time.toEpochMillis(date, LocalTime.MIDNIGHT)
        val to = Time.toEpochMillis(date.plusDays(1), LocalTime.MIDNIGHT)
        val candidates = dao.sameAmountSameDay(receiptId, total, d.currency ?: "RSD", from, to)
        return candidates.firstOrNull { c -> isSame(c, d, invoice, otherInvoice(c)) }?.id
    }

    private suspend fun otherInvoice(c: SameReceiptCandidate): String? =
        c.pfrNumber ?: dao.latest(c.id)?.takeIf { it.engine.startsWith(AI_ENGINE_PREFIX) }
            ?.let { dev.anton.finance.autocat.AiCategorizer.parseReading(it.text)?.draft?.invoiceNumber }

    companion object {
        const val AI_ENGINE_PREFIX = "ai "

        /** The phone's own reading is trusted when it found the products and they add up to the total. */
        fun goodEnough(d: ReceiptDraft): Boolean {
            val total = d.total ?: return false
            return d.date != null && d.items.isNotEmpty() && kotlin.math.abs(d.items.sumOf { it.total } - total) <= total / 100
        }

        /** Some product name has letters that are neither Latin nor Cyrillic (Thai, Chinese…). */
        fun foreignNames(d: ReceiptDraft): Boolean = d.items.any { foreignName(it.name) }

        /** Letters other than Latin and Cyrillic, and not already followed by an English name. */
        fun foreignName(name: String): Boolean {
            val firstLetter = name.firstOrNull { it.isLetter() } ?: return false
            return Character.UnicodeScript.of(firstLetter.code).let {
                it != Character.UnicodeScript.LATIN && it != Character.UnicodeScript.CYRILLIC
            }
        }

        /**
         * The phone's reading added up, but its names are foreign: take the AI's reading if it adds up to
         * the same total; else keep the phone's amounts and take the AI's names when its items carry the
         * same amounts in the same order.
         */
        fun withNamesFrom(offline: ReceiptDraft, ai: ReceiptDraft): ReceiptDraft {
            if (goodEnough(ai) && ai.total == offline.total) return ai
            val names = namesByAmount(offline.items.map { it.total }, ai.items) ?: return offline
            return offline.copy(items = offline.items.zip(names).map { (o, n) -> o.copy(name = n) })
        }

        /**
         * The AI's name for each of the phone's products, matched by amount in order (each AI line used
         * once); null unless every product found one.
         */
        fun namesByAmount(totals: List<Long>, ai: List<DraftItem>): List<String>? {
            val used = BooleanArray(ai.size)
            return totals.map { t ->
                val i = ai.indices.firstOrNull { !used[it] && ai[it].total == t } ?: return null
                used[i] = true
                ai[i].name
            }
        }

        private fun norm(s: String?) = s?.lowercase()?.filter { it.isLetterOrDigit() }?.takeIf { it.length >= 3 }

        fun isSame(c: SameReceiptCandidate, d: ReceiptDraft, invoice: String?, otherInvoice: String?): Boolean {
            val a = norm(invoice)
            val b = norm(otherInvoice)
            if (a != null && b != null) return a == b
            val time = d.time
            val otherTime = c.issuedAt?.let { java.time.Instant.ofEpochMilli(it).atZone(Time.ZONE).toLocalTime() }
                ?.takeIf { it != LocalTime.NOON }
            if (time != null && otherTime != null) {
                return kotlin.math.abs(java.time.Duration.between(time, otherTime).toMinutes()) <= 2
            }
            // A tax-office receipt needs a number or a time to match; one read from a photo, the same shop.
            if (c.status == ReceiptStatus.FETCHED) return false
            val shop = norm(d.shop)
            return shop != null && shop == norm(c.note)
        }
    }
}
