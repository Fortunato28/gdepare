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

enum class FetchOutcome { SUCCESS, RETRY, FAILED }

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
            return retryOrFail(receiptId, finalAttempt)
        }

        if (code !in 200..299) {
            dao.recordAttempt(raw.id, code, body, clock(), "HTTP $code")
            AppLog.w(TAG, "Receipt $receiptId: HTTP $code")
            // Server trouble or rate limit: try again later. Other 4xx: the link itself is bad.
            return if (code >= 500 || code == 429 || code == 408) {
                retryOrFail(receiptId, finalAttempt)
            } else {
                dao.setStatus(receiptId, ReceiptStatus.FAILED)
                FetchOutcome.FAILED
            }
        }

        val parsed = try {
            FiscalReceiptParser.parse(body)
        } catch (e: FiscalParseException) {
            AppLog.w(TAG, "Receipt $receiptId: parse error", e)
            dao.recordAttempt(raw.id, code, body, clock(), "Parse: ${e.message}")
            dao.setStatus(receiptId, ReceiptStatus.FAILED)
            return FetchOutcome.FAILED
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

    private suspend fun retryOrFail(receiptId: Long, finalAttempt: Boolean): FetchOutcome =
        if (finalAttempt) {
            dao.setStatus(receiptId, ReceiptStatus.FAILED)
            FetchOutcome.FAILED
        } else {
            FetchOutcome.RETRY
        }

    companion object {
        private const val TAG = "ReceiptFetcher"

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }
}
