package dev.anton.finance.fiscal

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dev.anton.finance.FinanceApp
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay

/**
 * Downloads one receipt. Waits for network. A broken connection is tried again at once; when the tax
 * office doesn't have the receipt yet (usual right after printing), the next tries are about 20 minutes,
 * 1 hour and 2 hours after the scan, then further and further apart for a few days.
 */
class FetchReceiptWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val receiptId = inputData.getLong(KEY_RECEIPT_ID, -1)
        if (receiptId <= 0) return Result.failure()
        val fetcher = (applicationContext as FinanceApp).container.receiptFetcher
        val last = runAttemptCount >= MAX_ATTEMPTS
        var outcome = fetcher.fetch(receiptId, last)
        repeat(2) {
            if (outcome == FetchOutcome.RETRY_SOON) {
                delay(20_000)
                outcome = fetcher.fetch(receiptId, last)
            }
        }
        return when (outcome) {
            FetchOutcome.SUCCESS -> Result.success()
            FetchOutcome.RETRY, FetchOutcome.RETRY_SOON -> Result.retry()
            FetchOutcome.FAILED -> Result.failure()
        }
    }

    companion object {
        private const val KEY_RECEIPT_ID = "receiptId"

        /** Pauses of 20, 40, 60... minutes (capped at 5 h by WorkManager): about 4 days in all. */
        const val MAX_ATTEMPTS = 25
        const val RETRY_MINUTES = 20L

        fun request(receiptId: Long): OneTimeWorkRequest = OneTimeWorkRequestBuilder<FetchReceiptWorker>()
            .setInputData(workDataOf(KEY_RECEIPT_ID to receiptId))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.LINEAR, RETRY_MINUTES, TimeUnit.MINUTES)
            .addTag(TAG)
            .build()

        private const val TAG = "fetch-receipt"
    }
}

class FetchScheduler(private val workManager: WorkManager) {
    fun enqueue(receiptId: Long, replace: Boolean = false) {
        workManager.enqueueUniqueWork(
            "fetch-receipt-$receiptId",
            if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            FetchReceiptWorker.request(receiptId),
        )
    }
}
