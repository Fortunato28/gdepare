package dev.anton.finance

import android.content.Context
import dev.anton.finance.accounts.AccountRepository
import dev.anton.finance.data.CaptureRepository
import dev.anton.finance.recurring.RecurringRepository
import dev.anton.finance.recurring.RecurringWorker
import dev.anton.finance.data.CategoryRepository
import dev.anton.finance.data.PhotoStore
import dev.anton.finance.data.ReceiptRepository
import dev.anton.finance.data.db.FinanceDatabase
import dev.anton.finance.fiscal.FetchScheduler
import dev.anton.finance.fiscal.ReceiptFetcher
import dev.anton.finance.rates.RatesRepository
import dev.anton.finance.rates.RatesScheduler
import dev.anton.finance.rates.RatesUpdater
import dev.anton.finance.wallet.AppSettings
import dev.anton.finance.wallet.PaymentReminders
import dev.anton.finance.wallet.WalletListenerService
import dev.anton.finance.wallet.WalletRepository
import androidx.work.WorkManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Manual dependency injection. One instance per process, owned by [FinanceApp]. */
class AppContainer(private val context: Context) {
    val database: FinanceDatabase = FinanceDatabase.create(context)
    val receiptRepository = ReceiptRepository(
        database.receiptDao(),
        database.categoryDao(),
        database.currencyDao(),
    )
    val categoryRepository = CategoryRepository(
        database.categoryDao(), database.categorizeDao(),
        resetToAuto = { autoCategorizer.reset(it) },
        // My correction teaches the shared catalog too (if sharing is on); sent in the background.
        onManual = { itemId, name, categoryId ->
            val p = database.productDao()
            if (itemId != null) {
                p.shareableItem(itemId)?.let {
                    sharedCatalog.queue(it.normalizedName, it.gtin, it.categoryKey, "manual", autoCategorizer.placeOf(it.receiptId))
                }
            } else if (name != null && !name.startsWith("wallet:")) {
                // A rule by name (not a card-payment merchant).
                sharedCatalog.queue(name, null, p.keyOf(categoryId), "manual")
            }
            appScope.launch { runCatching { sharedCatalog.sendQueued() } }
        },
    )
    val photoStore = PhotoStore(context)
    val ocrRepository by lazy {
        dev.anton.finance.ocr.OcrRepository(
            database.ocrDao(), dev.anton.finance.ocr.OcrEngine(context), photoStore,
            apply = { id, draft -> applyRecognized(id, draft) },
            readWithAi = { files, force -> readWithAi(files, force) },
        )
    }

    /** "Read receipts without a QR code" with the AI (opt-in): photos -> draft; null to use the phone's own recognition. */
    private suspend fun readWithAi(files: List<java.io.File>, force: Boolean): dev.anton.finance.autocat.ReceiptReading? {
        val ai = aiSettings
        if (!ai.readPhotos || !ai.enabled || files.isEmpty()) return null
        if (!force && System.currentTimeMillis() < ai.pausedUntil) return null
        return try {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val jpegs = files.take(dev.anton.finance.autocat.AiImages.MAX_PHOTOS).mapNotNull { dev.anton.finance.autocat.AiImages.jpeg(it) }
                if (jpegs.isEmpty()) null else aiCategorizer.readReceipt(jpegs)
            }.also { if (it != null) ai.pausedUntil = 0 }
        } catch (e: dev.anton.finance.autocat.AiCategorizer.AiException) {
            ai.pausedUntil = System.currentTimeMillis() + dev.anton.finance.autocat.AiCategorizer.pauseAfter(e)
            ai.lastStatus = "Error reading a receipt photo: " + e.message
            android.util.Log.w("OcrAi", "AI could not read the receipt: ${e.message?.take(200)}")
            null
        } catch (e: Exception) {
            // No connection or a strange answer: the phone's own recognition does it.
            android.util.Log.w("OcrAi", "AI reading failed: ${e.javaClass.simpleName}")
            null
        }
    }

    /** Recognised text -> receipt: products if they add up, category by my rules or the shop, default account. */
    private suspend fun applyRecognized(id: Long, d: dev.anton.finance.ocr.ReceiptDraft) {
        val total = d.total ?: return
        val wallet = database.walletDao()
        val shopGuess = d.shop?.let { dev.anton.finance.wallet.MerchantCategories.guessName(it) }
            ?.let { wallet.categoryIdByName(it) }
        // Products: my rule, else the dictionary (run below); unknown ones stay without a category.
        // A receipt read without products is one item named after the shop: guess by the shop.
        // Not "Other": unknown stays without a category, so it shows up to be sorted (or the AI sorts it).
        val fallback = shopGuess
        suspend fun categoryFor(name: String) = wallet.ruleFor(dev.anton.finance.fiscal.ItemNames.normalize(name))
        val useItems = d.items.isNotEmpty() && kotlin.math.abs(d.items.sumOf { it.total } - total) <= total / 100
        val items = if (useItems) {
            d.items.mapIndexed { i, it ->
                val cat = categoryFor(it.name)
                dev.anton.finance.data.db.ItemEntity(
                    receiptId = id, position = i, name = it.name,
                    normalizedName = dev.anton.finance.fiscal.ItemNames.normalize(it.name),
                    quantity = it.quantity, unitPrice = it.unitPrice, totalAmount = it.total,
                    categoryId = cat, categorySource = cat?.let { dev.anton.finance.data.db.CategorySource.RULE },
                )
            }
        } else {
            listOf(
                dev.anton.finance.data.db.ItemEntity(
                    receiptId = id, position = 0, name = d.shop ?: "Receipt", quantity = 1000,
                    unitPrice = total, totalAmount = total, categoryId = fallback,
                    categorySource = fallback?.let { dev.anton.finance.data.db.CategorySource.AUTO },
                ),
            )
        }
        val currency = d.currency ?: database.currencyDao().defaultCode() ?: "RSD"
        database.receiptDao().applyRecognized(
            id, total, currency,
            d.date?.let { dev.anton.finance.util.Time.toEpochMillis(it, d.time ?: java.time.LocalTime.NOON) },
            d.shop, database.accountDao().defaultId(), items,
        )
        appScope.launch { runCatching { autoCategorizer.run() } }
    }
    val photoCleaner by lazy { dev.anton.finance.storage.PhotoCleaner(database.photoDao(), photoStore) }
    val fetchScheduler by lazy { FetchScheduler(WorkManager.getInstance(context)) }
    val captureRepository by lazy {
        CaptureRepository(database.captureDao(), photoStore, fetchScheduler) { receiptId, delaySeconds ->
            dev.anton.finance.ocr.OcrWorker.enqueue(WorkManager.getInstance(context), receiptId, delaySeconds)
        }
    }

    val ratesUpdater = RatesUpdater(database.ratesDao())
    val ratesScheduler by lazy { RatesScheduler(WorkManager.getInstance(context)) }
    val ratesRepository = RatesRepository(database.ratesDao()) { ratesScheduler }

    val appSettings = AppSettings(context)
    val drafts = dev.anton.finance.util.DraftStore(context)
    val accountRepository by lazy { AccountRepository(database.accountDao(), { ratesRepository.observeConverter() }) }
    val paymentReminders = PaymentReminders(context, appSettings)

    /** Privacy mode, remembered between launches. */
    val themeMode = kotlinx.coroutines.flow.MutableStateFlow(appSettings.themeMode)

    fun setThemeMode(mode: dev.anton.finance.ui.theme.ThemeMode) {
        appSettings.themeMode = mode
        themeMode.value = mode
    }

    /** Show the first-run tips (Settings → About can show them again). */
    val showIntro = kotlinx.coroutines.flow.MutableStateFlow(!appSettings.introShown)

    fun setIntroShown(shown: Boolean) {
        appSettings.introShown = shown
        showIntro.value = !shown
    }

    val showAddButtons = kotlinx.coroutines.flow.MutableStateFlow(appSettings.showAddButtons)

    fun setShowAddButtons(show: Boolean) {
        appSettings.showAddButtons = show
        showAddButtons.value = show
    }

    val showGalleryButton = kotlinx.coroutines.flow.MutableStateFlow(appSettings.showGalleryButton)

    fun setShowGalleryButton(show: Boolean) {
        appSettings.showGalleryButton = show
        showGalleryButton.value = show
    }

    val uiScale = kotlinx.coroutines.flow.MutableStateFlow(appSettings.uiScale)

    fun setUiScale(scale: Float) {
        appSettings.uiScale = scale
        uiScale.value = scale
    }

    val privacy = kotlinx.coroutines.flow.MutableStateFlow(appSettings.privacyMode)

    fun setPrivacy(on: Boolean) {
        appSettings.privacyMode = on
        privacy.value = on
    }
    /** Starter categories added in updates exist (set by FinanceApp at start); expenses made by themselves wait for it. */
    val startersReady = kotlinx.coroutines.CompletableDeferred<Unit>()

    val walletRepository = WalletRepository(
        database.walletDao(),
        database.receiptDao(),
        paymentReminders,
        appSettings,
        closeNotification = { WalletListenerService.close(it) },
        onLinked = { receiptId, card -> accountRepository.assignFromCard(receiptId, card) },
        startersReady = { startersReady.await() },
    )
    val receiptFetcher = ReceiptFetcher(
        database.fetchDao(),
        onFetched = { receiptId ->
            accountRepository.assignAfterDownload(receiptId)
            walletRepository.matchAll()
            // Not in the download job: Android may stop it while the AI is still answering.
            appScope.launch { runCatching { autoCategorizer.run() } }
        },
    )

    val exporter by lazy {
        dev.anton.finance.export.Exporter(context, { database.openHelper }, database.openHelper.readableDatabase.version)
    }

    val restorer by lazy {
        dev.anton.finance.export.Restorer(context, database.openHelper.readableDatabase.version) {
            kotlinx.coroutines.withContext(Dispatchers.IO) {
                database.openHelper.readableDatabase.query("SELECT COUNT(*) FROM receipts WHERE deletedAt IS NULL")
                    .use { it.moveToFirst(); it.getInt(0) }
            }
        }
    }

    val developerNews by lazy { dev.anton.finance.news.DeveloperNews(context, notifyEnabled = { appSettings.notifyNews }) }

    val aiSettings by lazy { dev.anton.finance.autocat.AiSettings(context) }
    val sharedCatalog by lazy { dev.anton.finance.autocat.SharedCatalog(context, database.productDao()) }
    val aiCategorizer by lazy { dev.anton.finance.autocat.AiCategorizer(aiSettings) }
    val autoCategorizer by lazy {
        dev.anton.finance.autocat.AutoCategorizer(
            database.categorizeDao(), database.productDao(), dev.anton.finance.autocat.OpenFoodFacts(), aiCategorizer, aiSettings,
            sharedCatalog,
        )
    }

    /** App-wide scope for short background jobs that must outlive a screen. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val recurringRepository by lazy {
        RecurringRepository(database.recurringDao(), onCreated = { created ->
            created.forEach { paymentReminders.showRecurringAdded(it.name, it.amount, it.currency, it.receiptId) }
            walletRepository.matchAll()
        })
    }

    /**
     * Opening the app: a receipt that failed to download a while ago is tried again right away instead of
     * waiting for its backoff (Android may hold background work of a rarely used app for hours).
     */
    fun retryStaleDownloads() {
        appScope.launch {
            val dao = database.fetchDao()
            val now = System.currentTimeMillis()
            // Also the ones given up on, for two weeks after the scan.
            val failed = dao.failedIds(now - 14 * 24 * 3_600_000L).toSet()
            (dao.pendingIds() + failed).forEach { id ->
                val raw = dao.firstRaw(id) ?: return@forEach
                if (raw.attempts > 0 && now - (raw.fetchedAt ?: 0) > 60_000) {
                    if (id in failed) dao.setStatus(id, dev.anton.finance.data.db.ReceiptStatus.PENDING)
                    dev.anton.finance.util.AppLog.i("ReceiptFetcher", "Receipt $id: trying again on app open")
                    fetchScheduler.enqueue(id, replace = true)
                }
            }
        }
    }

    /** Safety net: make sure every pending receipt has a download queued; link waiting card payments. */
    fun enqueuePendingDownloads() {
        appScope.launch {
            database.fetchDao().pendingIds().forEach { fetchScheduler.enqueue(it) }
            walletRepository.mergeDuplicates()
            walletRepository.mergeAppDuplicates()
            walletRepository.matchAll()
            recurringRepository.createDue()
            if (runCatching { ocrRepository.translateNames() }.getOrDefault(0) > 0) runCatching { autoCategorizer.run() }
        }
        RecurringWorker.schedule(WorkManager.getInstance(context))
        dev.anton.finance.storage.PhotoCleanupWorker.schedule(WorkManager.getInstance(context))
    }
}
