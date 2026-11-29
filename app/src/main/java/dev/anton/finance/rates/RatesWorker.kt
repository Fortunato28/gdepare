package dev.anton.finance.rates

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.anton.finance.FinanceApp
import java.util.concurrent.TimeUnit

class RatesWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val updater = (applicationContext as FinanceApp).container.ratesUpdater
        return if (updater.update()) Result.success() else if (runAttemptCount < 5) Result.retry() else Result.failure()
    }
}

class RatesScheduler(private val workManager: WorkManager) {
    private val network = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /** Once a day, plus once now (KEEP: does nothing if already queued). */
    fun schedule() {
        workManager.enqueueUniquePeriodicWork(
            "rates-daily",
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<RatesWorker>(1, TimeUnit.DAYS).setConstraints(network).build(),
        )
        updateNow(replace = false)
    }

    fun updateNow(replace: Boolean = true) {
        workManager.enqueueUniqueWork(
            "rates-now",
            if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<RatesWorker>().setConstraints(network).build(),
        )
    }
}
