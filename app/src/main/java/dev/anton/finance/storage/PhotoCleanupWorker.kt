package dev.anton.finance.storage

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.anton.finance.FinanceApp
import dev.anton.finance.util.Time
import java.time.YearMonth
import java.util.concurrent.TimeUnit

/** Checks daily; cleans once a month (on the first run in a new month), if a period is chosen. */
class PhotoCleanupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val c = (applicationContext as FinanceApp).container
        val months = c.appSettings.photoRetentionMonths
        val thisMonth = YearMonth.from(Time.today()).toString()
        if (months > 0 && c.appSettings.lastPhotoCleanup != thisMonth) {
            c.photoCleaner.clean(months)
            c.appSettings.lastPhotoCleanup = thisMonth
        }
        return Result.success()
    }

    companion object {
        fun schedule(workManager: WorkManager) = workManager.enqueueUniquePeriodicWork(
            "photo-cleanup",
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<PhotoCleanupWorker>(1, TimeUnit.DAYS).build(),
        )
    }
}
