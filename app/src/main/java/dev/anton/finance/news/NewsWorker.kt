package dev.anton.finance.news

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.anton.finance.FinanceApp
import java.util.concurrent.TimeUnit

/** Checks the developer's messages once a day, when there is internet. */
class NewsWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        (applicationContext as FinanceApp).container.developerNews.refresh()
        return Result.success()
    }

    companion object {
        fun schedule(workManager: WorkManager) = workManager.enqueueUniquePeriodicWork(
            "developer-news",
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<NewsWorker>(1, TimeUnit.DAYS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build(),
        )
    }
}
