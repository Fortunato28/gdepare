package dev.anton.finance

import kotlinx.coroutines.launch

import android.app.Application

class FinanceApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        dev.anton.finance.util.AppLog.init(this)
        // A restore from an export, confirmed before the restart: swap the data in before the database opens.
        dev.anton.finance.export.Restorer.applyPending(this)
        container = AppContainer(this)
        container.enqueuePendingDownloads()
        // Started a few seconds later: right at process start Android may be binding the listener itself.
        android.os.Handler(mainLooper).postDelayed({ dev.anton.finance.wallet.WalletListenerService.ensureConnected(this) }, 5_000)
        container.ratesScheduler.schedule()
        // Products without a category (also the old ones) get a guess; cheap, runs on every start.
        container.appScope.launch {
            // Starter categories added in updates (e.g. Cafes › Drinks) before categorising.
            runCatching { dev.anton.finance.data.db.Seed.ensureLaterStarters(container.database.openHelper.writableDatabase) }
            container.startersReady.complete(Unit)
            runCatching { container.autoCategorizer.run() }
            runCatching { container.sharedCatalog.sharePhotoReceiptsOnce(container.autoCategorizer::placeOf); container.sharedCatalog.sendQueued() }
        }
        dev.anton.finance.news.NewsWorker.schedule(androidx.work.WorkManager.getInstance(this))
        container.appScope.launch { runCatching { container.developerNews.refreshIfOld() } }
    }
}
