package dev.anton.finance.recurring

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.anton.finance.FinanceApp
import java.util.concurrent.TimeUnit

/** Daily: creates due recurring expenses (missed days are caught up, never duplicated). */
class RecurringWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        (applicationContext as FinanceApp).container.recurringRepository.createDue()
        return Result.success()
    }

    companion object {
        fun schedule(workManager: WorkManager) {
            workManager.enqueueUniquePeriodicWork(
                "recurring-daily",
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<RecurringWorker>(6, TimeUnit.HOURS).build(),
            )
        }
    }
}
