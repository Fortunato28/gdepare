package dev.anton.finance.ui

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlinx.coroutines.flow.map
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.navArgument
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.sp
import dev.anton.finance.R
import kotlinx.coroutines.launch
import dev.anton.finance.ui.inbox.InboxScreen
import dev.anton.finance.stats.StatsScreen
import dev.anton.finance.stats.StatsViewModel
import dev.anton.finance.ui.history.HistoryScreen
import dev.anton.finance.ui.history.HistoryViewModel
import dev.anton.finance.ui.inbox.InboxViewModel
import dev.anton.finance.FinanceApp
import dev.anton.finance.MainActivity
import dev.anton.finance.recurring.RecurringEditScreen
import dev.anton.finance.recurring.RecurringEditViewModel
import dev.anton.finance.recurring.RecurringListScreen
import dev.anton.finance.recurring.RecurringListViewModel
import dev.anton.finance.accounts.AccountScreen
import dev.anton.finance.accounts.AccountViewModel
import dev.anton.finance.accounts.AccountsScreen
import dev.anton.finance.accounts.AccountsViewModel
import dev.anton.finance.wallet.WalletScreen
import dev.anton.finance.wallet.WalletViewModel
import dev.anton.finance.ui.camera.CameraScreen
import dev.anton.finance.ui.camera.CameraViewModel
import dev.anton.finance.ui.camera.ScanResult
import dev.anton.finance.ui.home.HomeScreen
import dev.anton.finance.ui.category.CategoriesScreen
import dev.anton.finance.ui.category.CategoriesViewModel
import dev.anton.finance.ui.category.CategoryReceiptsScreen
import dev.anton.finance.ui.category.CategoryReceiptsViewModel
import dev.anton.finance.ui.category.RulesScreen
import dev.anton.finance.ui.category.UncategorizedScreen
import dev.anton.finance.ui.category.UncategorizedViewModel
import dev.anton.finance.ui.home.HomeViewModel
import dev.anton.finance.ui.manual.ManualEntryScreen
import dev.anton.finance.ui.manual.ManualEntryViewModel
import dev.anton.finance.ui.receipt.ReceiptScreen
import dev.anton.finance.ui.receipt.ReceiptViewModel
import dev.anton.finance.ui.settings.AboutScreen
import dev.anton.finance.ui.settings.NotificationsScreen
import dev.anton.finance.ui.settings.SettingsScreen
import dev.anton.finance.ui.settings.CurrenciesScreen
import dev.anton.finance.ui.settings.CurrenciesViewModel
import dev.anton.finance.ui.settings.TrashScreen
import dev.anton.finance.ui.settings.TrashViewModel

private const val SCAN_RESULT_KEY = "scanResult"

private object Routes {
    const val HOME = "home"
    const val MANUAL = "manual?paymentId={paymentId}&receiptId={receiptId}"
    const val PAYMENTS = "payments"

    fun manual(paymentId: Long? = null) = "manual?paymentId=${paymentId ?: -1}&receiptId=-1"
    fun editExpense(receiptId: Long) = "manual?paymentId=-1&receiptId=$receiptId"
    const val SETTINGS = "settings"
    const val CAMERA = "camera?receiptId={receiptId}&gallery={gallery}"
    const val RECEIPT = "receipt/{id}"
    const val TRASH = "trash"
    const val CATEGORIES = "categories"
    const val ABOUT = "about"
    const val CURRENCIES = "currencies"
    const val ACCOUNTS = "accounts"
    const val ACCOUNTS_ADD = "accounts/add"
    const val RECURRING = "recurring"
    const val RECURRING_EDIT = "recurring/edit?id={id}&fromReceipt={fromReceipt}"
    const val NOTIFICATIONS = "notifications"
    const val INBOX = "inbox"
    const val INBOX_HISTORY = "inbox-history"
    const val STORAGE = "storage"
    const val HISTORY = "history?month={month}"

    fun history(month: String? = null) = "history?month=${month.orEmpty()}"
    const val WALLET_SETTINGS = "wallet-settings"
    const val PAYMENT_SOURCES = "payment-sources"
    const val AUTO_CATEGORIES = "auto-categories"
    const val FEEDBACK = "feedback"
    const val NEWS = "news"
    const val EXPORT = "export"

    /** Main screens with the bottom bar. */
    val TABS = listOf(HOME, ACCOUNTS, STATS, INBOX)
    const val STATS = "stats"

    fun recurringEdit(id: Long?, fromReceipt: Long? = null) = "recurring/edit?id=${id ?: -1}&fromReceipt=${fromReceipt ?: -1}"
    const val ACCOUNT = "account/{id}"

    fun account(id: Long) = "account/$id"
    const val CATEGORY_RECEIPTS = "category/{id}/receipts"

    fun categoryReceipts(id: Long) = "category/$id/receipts"
    const val RULES = "rules"
    const val UNCATEGORIZED = "uncategorized"

    fun camera(receiptId: Long? = null, gallery: Boolean = false) = "camera?receiptId=${receiptId ?: -1}&gallery=$gallery"
    fun receipt(id: Long) = "receipt/$id"
}

@Composable
fun FinanceNavHost(
    destination: kotlinx.coroutines.flow.StateFlow<String?>,
    onDestinationHandled: () -> Unit,
) {
    val navController = rememberNavController()
    val container = (LocalContext.current.applicationContext as FinanceApp).container
    val requested by destination.collectAsStateWithLifecycle()

    // Opened from our payment reminder notification.
    androidx.compose.runtime.LaunchedEffect(requested) {
        when (requested) {
            MainActivity.DEST_CAMERA -> navController.navigate(Routes.camera()) { launchSingleTop = true }
            MainActivity.DEST_PAYMENTS -> navController.navigate(Routes.PAYMENTS) { launchSingleTop = true }
            MainActivity.DEST_NEWS -> navController.navigate(Routes.NEWS) { launchSingleTop = true }
            null -> return@LaunchedEffect
            else -> {
                val id = requested?.removePrefix(MainActivity.DEST_RECEIPT_PREFIX)?.toLongOrNull()
                    ?: return@LaunchedEffect
                navController.navigate(Routes.receipt(id))
            }
        }
        onDestinationHandled()
    }

    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route
    val inboxVm: InboxViewModel = viewModel(
        key = "inbox-badge",
        factory = viewModelFactory {
            initializer { InboxViewModel(container.walletRepository, container.categoryRepository, container.receiptRepository) }
        },
    )
    val inbox by inboxVm.state.collectAsStateWithLifecycle()
    val newsUnread by container.developerNews.unread.collectAsStateWithLifecycle()
    fun openTab(route: String) = navController.navigate(route) {
        popUpTo(Routes.HOME) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }

    androidx.compose.runtime.CompositionLocalProvider(
        dev.anton.finance.ui.LocalOpenSettings provides { navController.navigate(Routes.SETTINGS) },
    ) {
    androidx.compose.material3.Scaffold(
        bottomBar = {
            if (currentRoute in Routes.TABS) {
                androidx.compose.material3.NavigationBar {
                    TabItem(currentRoute == Routes.HOME, "🧾", stringResource(R.string.tab_expenses), 0) { openTab(Routes.HOME) }
                    TabItem(currentRoute == Routes.ACCOUNTS, "🏦", stringResource(R.string.accounts), 0) { openTab(Routes.ACCOUNTS) }
                    // The most used action: a big round camera button in the middle, one tap from any main screen.
                    NavigationBarItem(
                        selected = false,
                        onClick = { navController.navigate(Routes.camera()) },
                        icon = {
                            androidx.compose.foundation.layout.Box(
                                Modifier
                                    .size(56.dp)
                                    .background(MaterialTheme.colorScheme.primary, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    painterResource(R.drawable.ic_camera),
                                    contentDescription = stringResource(R.string.scan_receipt),
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(28.dp),
                                )
                            }
                        },
                        colors = androidx.compose.material3.NavigationBarItemDefaults.colors(
                            indicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                        ),
                    )
                    TabItem(currentRoute == Routes.STATS, "📊", stringResource(R.string.tab_stats), 0) { openTab(Routes.STATS) }
                    TabItem(currentRoute == Routes.INBOX, "📥", stringResource(R.string.inbox), inbox.count + newsUnread) { openTab(Routes.INBOX) }
                }
            }
        },
    ) { outer ->
    val bottom = outer.calculateBottomPadding()
    NavHost(
        navController = navController,
        startDestination = Routes.HOME,
        modifier = Modifier
            .padding(bottom = bottom)
            .consumeWindowInsets(androidx.compose.foundation.layout.PaddingValues(bottom = bottom)),
    ) {
        composable(Routes.HOME) { entry ->
            val scanResult by entry.savedStateHandle.getStateFlow<String?>(SCAN_RESULT_KEY, null)
                .collectAsStateWithLifecycle()
            val vm: HomeViewModel = viewModel(
                factory = viewModelFactory { initializer { HomeViewModel(
                            container.receiptRepository,
                            container.categoryRepository,
                            container.ratesRepository,
                            container.walletRepository,
                            container.accountRepository,
                        ) } },
            )
            val galleryPicker = androidx.activity.compose.rememberLauncherForActivityResult(
                androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia(),
            ) { uris ->
                if (uris.isNotEmpty()) container.appScope.launch {
                    val scanner = dev.anton.finance.ui.camera.QrScanner()
                    val result = try {
                        dev.anton.finance.ui.camera.importGalleryImages(container.captureRepository, scanner, uris)
                    } finally { scanner.close() }
                    result.scanResult()?.let { shown ->
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                            entry.savedStateHandle[SCAN_RESULT_KEY] = shown.name
                        }
                    }
                }
            }
            HomeScreen(
                viewModel = vm,
                onAddManual = { navController.navigate(Routes.manual()) },
                // Straight to the system photo picker; the camera is not opened in between.
                onImportGallery = { galleryPicker.launch(
                    androidx.activity.result.PickVisualMediaRequest(
                        androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly,
                    ),
                ) },
                showAddButtons = container.showAddButtons.collectAsStateWithLifecycle().value,
                showGalleryButton = container.showGalleryButton.collectAsStateWithLifecycle().value,
                onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                onOpenTrash = { navController.navigate(Routes.TRASH) },
                onOpenRecurring = { navController.navigate(Routes.RECURRING) },
                onOpenCamera = { navController.navigate(Routes.camera()) },
                onOpenReceipt = { navController.navigate(Routes.receipt(it)) },
                onTogglePrivacy = container::setPrivacy,
                onEdit = { navController.navigate(Routes.editExpense(it)) },
                onOpenHistory = { m -> navController.navigate(Routes.history(m?.toString())) },
                scanResult = scanResult?.let { runCatching { ScanResult.valueOf(it) }.getOrNull() },
                onScanResultShown = { entry.savedStateHandle[SCAN_RESULT_KEY] = null },
            )
        }
        composable(
            Routes.MANUAL,
            arguments = listOf(
                navArgument("paymentId") { type = NavType.LongType; defaultValue = -1L },
                navArgument("receiptId") { type = NavType.LongType; defaultValue = -1L },
            ),
        ) { entry ->
            val paymentId = entry.arguments?.getLong("paymentId")?.takeIf { it > 0 }
            val editId = entry.arguments?.getLong("receiptId")?.takeIf { it > 0 }
            val vm: ManualEntryViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        ManualEntryViewModel(
                            container.receiptRepository,
                            container.categoryRepository,
                            container.walletRepository,
                            container.accountRepository,
                            paymentId,
                            container.drafts,
                            editId,
                            container.ocrRepository,
                            categorizeLater = { container.appScope.launch { runCatching { container.autoCategorizer.run() } } },
                        )
                    }
                },
            )
            ManualEntryScreen(viewModel = vm, onDone = { navController.popBackStack() })
        }
        composable(Routes.SETTINGS) {
            val uiScale by container.uiScale.collectAsStateWithLifecycle()
            val themeMode by container.themeMode.collectAsStateWithLifecycle()
            val context = androidx.compose.ui.platform.LocalContext.current
            var startOnCamera by androidx.compose.runtime.remember {
                androidx.compose.runtime.mutableStateOf(container.appSettings.startOnCamera)
            }
            SettingsScreen(
                onBack = { navController.popBackStack() },
                onOpenCategories = { navController.navigate(Routes.CATEGORIES) },
                onOpenRules = { navController.navigate(Routes.RULES) },
                onOpenAbout = { navController.navigate(Routes.ABOUT) },
                onOpenWallet = { navController.navigate(Routes.PAYMENT_SOURCES) },
                onOpenAutoCategories = { navController.navigate(Routes.AUTO_CATEGORIES) },
                onOpenFeedback = { navController.navigate(Routes.FEEDBACK) },
                onOpenNews = { navController.navigate(Routes.NEWS) },
                onOpenExport = { navController.navigate(Routes.EXPORT) },
                onOpenCurrencies = { navController.navigate(Routes.CURRENCIES) },
                onOpenNotifications = { navController.navigate(Routes.NOTIFICATIONS) },
                onOpenStorage = { navController.navigate(Routes.STORAGE) },
                startOnCamera = startOnCamera,
                onStartOnCamera = {
                    container.appSettings.startOnCamera = it
                    startOnCamera = it
                },
                uiScale = uiScale,
                onUiScale = container::setUiScale,
                themeMode = themeMode,
                onThemeMode = container::setThemeMode,
                showAddButtons = container.showAddButtons.collectAsStateWithLifecycle().value,
                onShowAddButtons = container::setShowAddButtons,
                showGalleryButton = container.showGalleryButton.collectAsStateWithLifecycle().value,
                onShowGalleryButton = container::setShowGalleryButton,
                language = dev.anton.finance.util.AppLanguage.current(context),
                onLanguage = { dev.anton.finance.util.AppLanguage.set(context, it) },
            )
        }
        composable(Routes.STORAGE) {
            dev.anton.finance.storage.StorageScreen(
                dao = container.database.photoDao(),
                store = container.photoStore,
                cleaner = container.photoCleaner,
                settings = container.appSettings,
                onBack = { navController.popBackStack() },
                onExport = { navController.navigate(Routes.EXPORT) },
            )
        }
        composable(Routes.AUTO_CATEGORIES) {
            dev.anton.finance.ui.autocat.AutoCategoriesScreen(
                settings = container.aiSettings,
                ai = container.aiCategorizer,
                categories = { container.database.categorizeDao().keyedCategories().map { it.categoryKey to it.label } },
                runNow = { container.autoCategorizer.run(forceAi = true) },
                catalog = container.sharedCatalog,
                onBack = { navController.popBackStack() },
            )
        }
        composable(Routes.PAYMENT_SOURCES) {
            dev.anton.finance.wallet.PaymentSourcesScreen(
                settings = container.appSettings,
                onBack = { navController.popBackStack() },
                onOpenDetails = { source ->
                    when (source) {
                        dev.anton.finance.wallet.PaymentSource.GOOGLE_WALLET -> navController.navigate(Routes.WALLET_SETTINGS)
                        else -> Unit
                    }
                },
                onFeedback = { navController.navigate(Routes.FEEDBACK) },
            )
        }
        composable(Routes.WALLET_SETTINGS) {
            val vm: WalletViewModel = viewModel(
                factory = viewModelFactory { initializer { WalletViewModel(container.walletRepository, container.appSettings) } },
            )
            WalletScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() },
                onAddExpense = {},
                onOpenReceipt = {},
                onScan = {},
                settingsOnly = true,
            )
        }
        composable(
            Routes.HISTORY,
            arguments = listOf(navArgument("month") { type = NavType.StringType; defaultValue = "" }),
        ) {
            val vm: HistoryViewModel = viewModel(
                factory = viewModelFactory {
                    initializer { HistoryViewModel(container.receiptRepository, container.ratesRepository, createSavedStateHandle()) }
                },
            )
            HistoryScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() },
                onOpenReceipt = { navController.navigate(Routes.receipt(it)) },
            )
        }
        composable(Routes.STATS) {
            val vm: StatsViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        StatsViewModel(
                            container.database.statsDao(),
                            container.categoryRepository,
                            container.accountRepository,
                            container.receiptRepository,
                            container.ratesRepository,
                            container.recurringRepository,
                        )
                    }
                },
            )
            StatsScreen(
                viewModel = vm,
                onOpenReceipt = { navController.navigate(Routes.receipt(it)) },
                onOpenCategory = { navController.navigate(Routes.categoryReceipts(it)) },
                onOpenMonth = { navController.navigate(Routes.history(it)) },
                onOpenUncategorized = { navController.navigate(Routes.UNCATEGORIZED) },
                onOpenRecurring = { navController.navigate(Routes.RECURRING) },
            )
        }
        composable(Routes.INBOX) {
            val vm: InboxViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        InboxViewModel(container.walletRepository, container.categoryRepository, container.receiptRepository)
                    }
                },
            )
            InboxScreen(
                viewModel = vm,
                onScan = { navController.navigate(Routes.camera()) },
                onAddExpense = { navController.navigate(Routes.manual(it)) },
                onOpenReceipt = { navController.navigate(Routes.receipt(it)) },
                onOpenUncategorized = { navController.navigate(Routes.UNCATEGORIZED) },
                onOpenAllPayments = { navController.navigate(Routes.PAYMENTS) },
                newsUnread = newsUnread,
                onOpenNews = { navController.navigate(Routes.NEWS) },
                onOpenHistory = { navController.navigate(Routes.INBOX_HISTORY) },
            )
        }
        composable(Routes.INBOX_HISTORY) {
            val vm: dev.anton.finance.ui.inbox.InboxHistoryViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        dev.anton.finance.ui.inbox.InboxHistoryViewModel(container.walletRepository, container.receiptRepository, container.developerNews)
                    }
                },
            )
            dev.anton.finance.ui.inbox.InboxHistoryScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() },
                onOpenReceipt = { navController.navigate(Routes.receipt(it)) },
                onOpenPayments = { navController.navigate(Routes.PAYMENTS) },
                onOpenNews = { navController.navigate(Routes.NEWS) },
            )
        }
        composable(Routes.NOTIFICATIONS) {
            NotificationsScreen(settings = container.appSettings, onBack = { navController.popBackStack() })
        }
        composable(Routes.RECURRING) {
            val vm: RecurringListViewModel = viewModel(
                factory = viewModelFactory {
                    initializer { RecurringListViewModel(container.recurringRepository, container.categoryRepository) }
                },
            )
            RecurringListScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() },
                onEdit = { navController.navigate(Routes.recurringEdit(it)) },
            )
        }
        composable(
            Routes.RECURRING_EDIT,
            arguments = listOf(
                navArgument("id") { type = NavType.LongType; defaultValue = -1L },
                navArgument("fromReceipt") { type = NavType.LongType; defaultValue = -1L },
            ),
        ) {
            val vm: RecurringEditViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        RecurringEditViewModel(
                            container.recurringRepository,
                            container.categoryRepository,
                            container.accountRepository,
                            container.receiptRepository,
                            container.drafts,
                            createSavedStateHandle(),
                        )
                    }
                },
            )
            RecurringEditScreen(viewModel = vm, onBack = { navController.popBackStack() })
        }
        composable(Routes.ACCOUNTS_ADD) {
            val vm: AccountsViewModel = viewModel(
                factory = viewModelFactory {
                    initializer { AccountsViewModel(container.accountRepository, container.receiptRepository) }
                },
            )
            AccountsScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() },
                onOpenAccount = { navController.navigate(Routes.account(it)) },
                startAdding = true,
            )
        }
        composable(Routes.ACCOUNTS) {
            val vm: AccountsViewModel = viewModel(
                factory = viewModelFactory {
                    initializer { AccountsViewModel(container.accountRepository, container.receiptRepository) }
                },
            )
            AccountsScreen(
                viewModel = vm,
                onBack = null,
                onOpenAccount = { navController.navigate(Routes.account(it)) },
            )
        }
        composable(Routes.ACCOUNT, arguments = listOf(navArgument("id") { type = NavType.LongType })) {
            val vm: AccountViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        AccountViewModel(container.accountRepository, container.receiptRepository, createSavedStateHandle())
                    }
                },
            )
            AccountScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() },
                onOpenReceipt = { navController.navigate(Routes.receipt(it)) },
            )
        }
        composable(Routes.CURRENCIES) {
            val vm: CurrenciesViewModel = viewModel(
                factory = viewModelFactory {
                    initializer { CurrenciesViewModel(container.receiptRepository, container.ratesRepository) }
                },
            )
            CurrenciesScreen(viewModel = vm, onBack = { navController.popBackStack() })
        }
        composable(Routes.PAYMENTS) {
            val vm: WalletViewModel = viewModel(
                factory = viewModelFactory { initializer { WalletViewModel(container.walletRepository, container.appSettings) } },
            )
            WalletScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() },
                onAddExpense = { navController.navigate(Routes.manual(it)) },
                onOpenReceipt = { navController.navigate(Routes.receipt(it)) },
                onScan = { navController.navigate(Routes.camera()) },
            )
        }
        composable(Routes.EXPORT) {
            dev.anton.finance.export.ExportScreen(
                exporter = container.exporter,
                restorer = container.restorer,
                background = container.appScope,
                onBack = { navController.popBackStack() },
            )
        }
        composable(Routes.NEWS) {
            dev.anton.finance.news.NewsScreen(news = container.developerNews, onBack = { navController.popBackStack() })
        }
        composable(Routes.FEEDBACK) {
            val context = LocalContext.current
            dev.anton.finance.feedback.FeedbackScreen(
                settings = container.appSettings,
                language = dev.anton.finance.util.AppLanguage.current(context),
                onBack = { navController.popBackStack() },
            )
        }
        composable(Routes.ABOUT) {
            AboutScreen(onBack = { navController.popBackStack() }, onShowTips = { container.setIntroShown(false) })
        }
        composable(Routes.CATEGORIES) {
            val vm: CategoriesViewModel = viewModel(
                factory = viewModelFactory { initializer { CategoriesViewModel(container.categoryRepository) } },
            )
            CategoriesScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() },
                onOpenReceipts = { navController.navigate(Routes.categoryReceipts(it)) },
            )
        }
        composable(
            Routes.CATEGORY_RECEIPTS,
            arguments = listOf(navArgument("id") { type = NavType.LongType }),
        ) {
            val vm: CategoryReceiptsViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        CategoryReceiptsViewModel(
                            container.receiptRepository,
                            container.categoryRepository,
                            createSavedStateHandle(),
                        )
                    }
                },
            )
            CategoryReceiptsScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() },
                onOpenReceipt = { navController.navigate(Routes.receipt(it)) },
            )
        }
        composable(Routes.RULES) {
            val vm: CategoriesViewModel = viewModel(
                factory = viewModelFactory { initializer { CategoriesViewModel(container.categoryRepository) } },
            )
            RulesScreen(viewModel = vm, onBack = { navController.popBackStack() })
        }
        composable(Routes.UNCATEGORIZED) {
            val vm: UncategorizedViewModel = viewModel(
                factory = viewModelFactory { initializer { UncategorizedViewModel(container.categoryRepository) } },
            )
            UncategorizedScreen(viewModel = vm, onBack = { navController.popBackStack() })
        }
        composable(Routes.TRASH) {
            val vm: TrashViewModel = viewModel(
                factory = viewModelFactory { initializer { TrashViewModel(container.receiptRepository) } },
            )
            TrashScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() },
                onOpenReceipt = { navController.navigate(Routes.receipt(it)) },
            )
        }
        composable(
            Routes.CAMERA,
            arguments = listOf(
                navArgument("receiptId") { type = NavType.LongType; defaultValue = -1L },
                navArgument("gallery") { type = NavType.BoolType; defaultValue = false },
            ),
        ) {
            val vm: CameraViewModel = viewModel(
                factory = viewModelFactory {
                    initializer { CameraViewModel(container.captureRepository, createSavedStateHandle()) }
                },
            )
            CameraScreen(viewModel = vm, onDone = { result ->
                if (result != null) {
                    navController.previousBackStackEntry?.savedStateHandle?.set(SCAN_RESULT_KEY, result.name)
                }
                navController.popBackStack()
            })
        }
        composable(
            Routes.RECEIPT,
            arguments = listOf(navArgument("id") { type = NavType.LongType }),
        ) { entry ->
            val receiptId = entry.arguments?.getLong("id") ?: 0L
            val readingFlow = remember(receiptId) {
                androidx.work.WorkManager.getInstance(navController.context)
                    .getWorkInfosForUniqueWorkFlow(dev.anton.finance.ocr.OcrWorker.workName(receiptId))
                    .map { infos -> infos.any { !it.state.isFinished } }
            }
            val vm: ReceiptViewModel = viewModel(
                factory = viewModelFactory {
                    initializer { ReceiptViewModel(
                            container.captureRepository,
                            container.receiptRepository,
                            container.categoryRepository,
                            container.ratesRepository,
                            container.accountRepository,
                            createSavedStateHandle(),
                            container.ocrRepository,
                        ) }
                },
            )
            ReceiptScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() },
                onAddPhoto = { navController.navigate(Routes.camera(it)) },
                onMakeRecurring = { navController.navigate(Routes.recurringEdit(null, fromReceipt = it)) },
                onEdit = { navController.navigate(Routes.editExpense(it)) },
                onOpenRecurring = { navController.navigate(Routes.recurringEdit(it)) },
                onReadText = {
                    dev.anton.finance.ocr.OcrWorker.enqueue(androidx.work.WorkManager.getInstance(navController.context), it, force = true)
                },
                reading = readingFlow.collectAsStateWithLifecycle(false).value,
            )
        }
    }
    }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.TabItem(
    selected: Boolean,
    emoji: String,
    label: String,
    badge: Int,
    onClick: () -> Unit,
) {
    NavigationBarItem(
        selected = selected,
        onClick = onClick,
        icon = {
            androidx.compose.material3.BadgedBox(badge = {
                if (badge > 0) androidx.compose.material3.Badge { Text(badge.toString()) }
            }) { Text(emoji, fontSize = 20.sp) }
        },
        label = { Text(label) },
    )
}
