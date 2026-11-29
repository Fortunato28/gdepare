package dev.anton.finance.fiscal

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dev.anton.finance.FinanceApp
import java.util.concurrent.TimeUnit

/** Downloads one receipt. Waits for network; retries with backoff when the server is unavailable. */
class FetchReceiptWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val receiptId = inputData.getLong(KEY_RECEIPT_ID, -1)
        if (receiptId <= 0) return Result.failure()
        val fetcher = (applicationContext as FinanceApp).container.receiptFetcher
        return when (fetcher.fetch(receiptId, finalAttempt = runAttemptCount >= MAX_ATTEMPTS)) {
            FetchOutcome.SUCCESS -> Result.success()
            FetchOutcome.RETRY -> Result.retry()
            FetchOutcome.FAILED -> Result.failure()
        }
    }

    companion object {
        private const val KEY_RECEIPT_ID = "receiptId"

        /** ~ a few days of exponential backoff (capped at 5 h by WorkManager). */
        const val MAX_ATTEMPTS = 25
    }
}

class FetchScheduler(private val workManager: WorkManager) {
    fun enqueue(receiptId: Long, replace: Boolean = false) {
        val request = OneTimeWorkRequestBuilder<FetchReceiptWorker>()
            .setInputData(workDataOf("receiptId" to receiptId))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .addTag(TAG)
            .build()
        workManager.enqueueUniqueWork(
            "fetch-receipt-$receiptId",
            if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            request,
        )
    }

    private companion object {
        const val TAG = "fetch-receipt"
    }
}
