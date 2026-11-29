package dev.anton.finance

import kotlinx.coroutines.launch

import android.app.Application

class FinanceApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.enqueuePendingDownloads()
        container.ratesScheduler.schedule()
        // Products without a category (also the old ones) get a guess; cheap, runs on every start.
        container.appScope.launch { runCatching { container.autoCategorizer.run() } }
        dev.anton.finance.news.NewsWorker.schedule(androidx.work.WorkManager.getInstance(this))
        container.appScope.launch { runCatching { container.developerNews.refreshIfOld() } }
    }
}
