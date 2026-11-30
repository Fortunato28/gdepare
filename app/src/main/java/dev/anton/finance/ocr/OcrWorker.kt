package dev.anton.finance.ocr

import android.content.Context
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

/** Reads the text of a no-QR receipt in the background. */
class OcrWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val id = inputData.getLong("receiptId", -1)
        if (id <= 0) return Result.failure()
        val repo = (applicationContext as FinanceApp).container.ocrRepository
        return try {
            when (repo.process(id, force = inputData.getBoolean("force", false))) {
                OcrRepository.Outcome.NEEDS_DOWNLOAD -> if (runAttemptCount < 10) Result.retry() else Result.failure()
                else -> Result.success()
            }
        } catch (e: Throwable) {
            // Recognition must never take the app down: log and give up on this receipt.
            android.util.Log.e("OcrWorker", "Text recognition failed for receipt $id", e)
            Result.failure()
        }
    }

    companion object {
        fun workName(receiptId: Long) = "ocr-$receiptId"

        /** [delaySeconds]: wait a little after the first photo, so further photos of the same receipt are included. */
        fun enqueue(workManager: WorkManager, receiptId: Long, delaySeconds: Long = 0, force: Boolean = false) {
            workManager.enqueueUniqueWork(
                workName(receiptId),
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<OcrWorker>()
                    .setInputData(workDataOf("receiptId" to receiptId, "force" to force))
                    .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
                    // The language models are downloaded on the first use; afterwards no network is needed.
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.NOT_REQUIRED).build())
                    .build(),
            )
        }
    }
}
