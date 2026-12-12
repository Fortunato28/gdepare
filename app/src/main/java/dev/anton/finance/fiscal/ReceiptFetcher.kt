package dev.anton.finance.fiscal

import dev.anton.finance.util.AppLog
import dev.anton.finance.data.db.FetchDao
import dev.anton.finance.data.db.ReceiptStatus
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

enum class FetchOutcome {
    SUCCESS,

    /** The tax office doesn't have the receipt yet or has trouble: try again in a while. */
    RETRY,

    /** The connection broke: worth trying again in seconds. */
    RETRY_SOON,
    FAILED,
}

/**
 * Downloads a fiscal receipt from the tax office and stores it.
 * The raw response is always kept (even when parsing fails), so it can be re-parsed later.
 */
class ReceiptFetcher(
    private val dao: FetchDao,
    private val client: OkHttpClient = defaultClient(),
    private val clock: () -> Long = System::currentTimeMillis,
    /** Called after a receipt was downloaded (account, waiting card payments). */
    private val onFetched: suspend (receiptId: Long) -> Unit = {},
) {
    suspend fun fetch(receiptId: Long, finalAttempt: Boolean): FetchOutcome {
        val receipt = dao.receipt(receiptId) ?: return FetchOutcome.FAILED
        if (receipt.status == ReceiptStatus.FETCHED) return FetchOutcome.SUCCESS
        val raw = dao.firstRaw(receiptId) ?: return FetchOutcome.FAILED

        val request = Request.Builder()
            .url(raw.qrUrl)
            .header("Accept", "application/json")
            .header("User-Agent", "GdePare/1.0 (Android)")
            .build()

        val (code, body) = try {
            withContext(Dispatchers.IO) {
                client.newCall(request).execute().use { it.code to it.body.string() }
            }
        } catch (e: IOException) {
            AppLog.w(TAG, "Receipt $receiptId: network error", e)
            dao.recordAttempt(raw.id, null, null, clock(), "Network: ${e.message ?: e.javaClass.simpleName}")
            return retryOrFail(receiptId, finalAttempt, FetchOutcome.RETRY_SOON)
        }

        if (code !in 200..299) {
            dao.recordAttempt(raw.id, code, body, clock(), "HTTP $code")
            AppLog.w(TAG, "Receipt $receiptId: HTTP $code")
            // Server trouble or rate limit: try again later. Other 4xx: the link itself is bad, unless the
            // receipt is fresh (the tax office may not know it yet).
            val temporary = code >= 500 || code == 429 || code == 408 || isFresh(receipt.createdAt)
            return retryOrFail(receiptId, finalAttempt || !temporary)
        }

        val parsed = try {
            FiscalReceiptParser.parse(body)
        } catch (e: FiscalParseException) {
            AppLog.w(TAG, "Receipt $receiptId: parse error", e)
            dao.recordAttempt(raw.id, code, body, clock(), "Parse: ${e.message}")
            return retryOrFail(receiptId, finalAttempt || !isFresh(receipt.createdAt))
        }

        if (!parsed.isValid) {
            // The receipt may not have reached the tax office yet.
            dao.recordAttempt(raw.id, code, body, clock(), "Receipt not verified by the tax office yet")
            AppLog.i(TAG, "Receipt $receiptId: not verified by the tax office yet")
            return retryOrFail(receiptId, finalAttempt)
        }

        val stored = dao.applyFetched(receiptId, raw.id, code, body, parsed, FiscalReceiptParser.VERSION, clock())
        AppLog.i(TAG, "Receipt $receiptId: downloaded (attempt ${raw.attempts + 1})")
        runCatching { onFetched(stored) }
        return FetchOutcome.SUCCESS
    }

    /**
     * Shops send receipts to the tax office with a delay, so right after printing its answer can be an
     * error or a page without the receipt. For [FRESH_MS] after the scan no such answer is final.
     */
    private fun isFresh(scannedAt: Long) = clock() - scannedAt < FRESH_MS

    private suspend fun retryOrFail(
        receiptId: Long, finalAttempt: Boolean, retry: FetchOutcome = FetchOutcome.RETRY,
    ): FetchOutcome =
        if (finalAttempt) {
            dao.setStatus(receiptId, ReceiptStatus.FAILED)
            FetchOutcome.FAILED
        } else {
            retry
        }

    companion object {
        private const val TAG = "ReceiptFetcher"
        const val FRESH_MS = 3 * 24 * 3_600_000L

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }
}
