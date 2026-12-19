package dev.anton.finance.ui.home

import androidx.compose.foundation.background
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import dev.anton.finance.ui.camera.ScanResult
import dev.anton.finance.ui.LocalPrivacy
import dev.anton.finance.ui.privateAmount
import dev.anton.finance.rates.CurrencyConverter
import dev.anton.finance.ui.category.CategoryIcon
import dev.anton.finance.accounts.AccountWithBalance
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFloatingActionButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.anton.finance.R
import kotlinx.coroutines.launch
import dev.anton.finance.data.db.ReceiptListRow
import dev.anton.finance.data.db.ReceiptSource
import dev.anton.finance.data.db.ReceiptStatus
import dev.anton.finance.data.db.ReceiptType
import dev.anton.finance.util.Money
import dev.anton.finance.util.ShopNames
import dev.anton.finance.util.Time

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onAddManual: () -> Unit,
    onImportGallery: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenCamera: () -> Unit,
    onOpenReceipt: (Long) -> Unit,
    onOpenTrash: () -> Unit,
    onOpenRecurring: () -> Unit,
    onTogglePrivacy: (Boolean) -> Unit,
    onEdit: (Long) -> Unit,
    /** null = previous month (from "Earlier months"); a month = open that one. */
    onOpenHistory: (java.time.YearMonth?) -> Unit,
    scanResult: ScanResult?,
    onScanResultShown: () -> Unit,
    /** Settings → "Add buttons on Expenses": off = only the Scan button. */
    showAddButtons: Boolean = true,
    showGalleryButton: Boolean = true,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var selected by rememberSaveable { mutableStateOf(setOf<Long>()) }
    var confirmDelete by remember { mutableStateOf(false) }
    val selecting = selected.isNotEmpty()
    val snackbar = remember { SnackbarHostState() }

    BackHandler(enabled = selecting) { selected = emptySet() }

    val scanMessage = scanResult?.let { stringResource(scanResultText(it)) }
    LaunchedEffect(scanResult) {
        if (scanMessage != null) {
            onScanResultShown()
            snackbar.showSnackbar(scanMessage)
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            if (selecting) {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = { selected = emptySet() }) {
                            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.cancel))
                        }
                    },
                    title = { Text(pluralStringResource(R.plurals.selected_count, selected.size, selected.size)) },
                    actions = {
                        if (selected.size == 1) {
                            IconButton(onClick = {
                                val id = selected.first()
                                selected = emptySet()
                                onEdit(id)
                            }) {
                                Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.edit))
                            }
                        }
                        IconButton(onClick = { confirmDelete = true }) {
                            Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.delete))
                        }
                    },
                )
            } else {
                TopAppBar(
                    title = { dev.anton.finance.ui.AppBrand() },
                    actions = {
                        dev.anton.finance.ui.PrivacyButton()
                        var menu by remember { mutableStateOf(false) }
                        IconButton(onClick = onOpenSettings) {
                            Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.settings))
                        }
                        Box {
                            IconButton(onClick = { menu = true }) {
                                Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.more))
                            }
                            androidx.compose.material3.DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { Text(stringResource(R.string.recurring)) },
                                    leadingIcon = { Text("🔁") },
                                    onClick = {
                                        menu = false
                                        onOpenRecurring()
                                    },
                                )
                                androidx.compose.material3.DropdownMenuItem(
                                    text = { Text(stringResource(R.string.trash)) },
                                    leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null) },
                                    onClick = {
                                        menu = false
                                        onOpenTrash()
                                    },
                                )
                            }
                        }
                    },
                )
            }
        },
        floatingActionButton = {
            // Scanning lives in the bottom bar. Here: "+" = a manual expense in one tap, and a small
            // gallery button above it for a receipt photo already on the phone.
            if (!selecting && (showAddButtons || showGalleryButton)) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (showGalleryButton) androidx.compose.material3.FloatingActionButton(
                        onClick = onImportGallery,
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Icon(
                            androidx.compose.ui.res.painterResource(R.drawable.ic_gallery),
                            contentDescription = stringResource(R.string.import_from_gallery),
                        )
                    }
                    if (showAddButtons) androidx.compose.material3.FloatingActionButton(
                        onClick = onAddManual,
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.add_expense))
                    }
                }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            MonthSummary(state, onClick = { onOpenHistory(state.currentMonth) })
            if (!state.loading && state.sections.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        stringResource(R.string.no_receipts),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                val shownSections = state.sections.filter { it.month == state.currentMonth }
                // Always open at the newest expense: when the app comes to the front, and when a newer
                // expense (or a new day) appears above the ones on screen.
                val listState = androidx.compose.foundation.lazy.rememberLazyListState()
                val newest = shownSections.firstOrNull()?.days?.firstOrNull()?.rows?.firstOrNull()?.id
                val activity = androidx.activity.compose.LocalActivity.current as androidx.activity.ComponentActivity
                val scope = androidx.compose.runtime.rememberCoroutineScope()
                androidx.lifecycle.compose.LifecycleEventEffect(
                    androidx.lifecycle.Lifecycle.Event.ON_START, lifecycleOwner = activity,
                ) { scope.launch { listState.scrollToItem(0) } }
                androidx.compose.runtime.LaunchedEffect(newest) { if (newest != null) listState.scrollToItem(0) }
                ReceiptList(
                    sections = shownSections,
                    listState = listState,
                    hasEarlier = state.sections.any { it.month < state.currentMonth },
                    onOpenHistory = { onOpenHistory(null) },
                    selected = selected,
                    mainCurrency = state.mainCurrency,
                    converter = state.converter,
                    secondaryCurrencies = state.secondaryCurrencies,
                    hideMonthHeader = state.currentMonth,
                    onClick = { id ->
                        if (selecting) {
                            selected = if (id in selected) selected - id else selected + id
                        } else {
                            onOpenReceipt(id)
                        }
                    },
                    onLongClick = { id -> selected = selected + id },
                )
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(pluralStringResource(R.plurals.delete_selected_title, selected.size, selected.size)) },
            text = { Text(stringResource(R.string.delete_selected_text)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.moveToTrash(selected)
                    selected = emptySet()
                    confirmDelete = false
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

private fun scanResultText(result: ScanResult): Int = when (result) {
    ScanResult.SAVED -> R.string.scan_saved
    ScanResult.DUPLICATE -> R.string.scan_duplicate
    ScanResult.NO_QR -> R.string.scan_no_qr
    ScanResult.IMPORTED -> R.string.scan_imported
    ScanResult.IMPORTED_SEVERAL -> R.string.scan_imported_several
}

@Composable
private fun MonthSummary(state: HomeUiState, onClick: () -> Unit = {}) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shape = MaterialTheme.shapes.large,
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                Time.formatMonth(state.currentMonth),
                style = MaterialTheme.typography.labelLarge,
                color = androidx.compose.material3.LocalContentColor.current.copy(alpha = 0.75f),
            )
            val converted = state.currentMonthConverted?.takeIf { it.complete }
            Text(
                converted?.let { formatConverted(it) }
                    ?: formatTotals(state.currentMonthTotals, state.mainCurrency),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.privateAmount(),
            )
            // Only the currencies chosen in Settings → Currencies ("Show expenses in"): an expense in
            // another currency (USD once) must not add that currency to the summary.
            state.currentMonthSecondary.filter { it.complete }.forEach { c ->
                Text(
                    "≈ " + Money.format(c.amount, c.currency),
                    style = MaterialTheme.typography.titleMedium,
                    color = androidx.compose.material3.LocalContentColor.current.copy(alpha = 0.75f),
                    modifier = Modifier.privateAmount(),
                )
            }
            // Rates missing for some amounts: the total above lists them by currency; say why.
            val showOriginal = state.currentMonthTotals.keys.any { it != state.mainCurrency }
            if (showOriginal && converted == null) {
                Text(
                    stringResource(R.string.rates_missing),
                    style = MaterialTheme.typography.bodySmall,
                    color = androidx.compose.material3.LocalContentColor.current.copy(alpha = 0.75f),
                )
            }
        }
    }
}

@Composable
internal fun ReceiptList(
    sections: List<MonthSection>,
    selected: Set<Long>,
    onClick: (Long) -> Unit,
    onLongClick: (Long) -> Unit,
    mainCurrency: String? = null,
    converter: CurrencyConverter = CurrencyConverter.EMPTY,
    secondaryCurrencies: List<String> = emptyList(),
    /** Month whose header is not repeated (the main screen already shows it in the summary card). */
    hideMonthHeader: java.time.YearMonth? = null,
    /** Main screen: older months live in History; show a link to it at the end. */
    hasEarlier: Boolean = false,
    onOpenHistory: () -> Unit = {},
    listState: androidx.compose.foundation.lazy.LazyListState = androidx.compose.foundation.lazy.rememberLazyListState(),
) {
    val shown = listOfNotNull(mainCurrency) + secondaryCurrencies
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 88.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        sections.forEach { month ->
            if (month.month != hideMonthHeader) {
                item(key = "m-${month.month}") {
                    SectionHeader(
                        title = Time.formatMonth(month.month),
                        totals = month.totals,
                        converted = month.converted,
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.padding(top = 20.dp, bottom = 4.dp),
                    )
                }
            }
            month.days.forEach { day ->
                // Each day: a clear header, then its expenses grouped in one rounded card.
                // The day's header sticks to the top while its expenses scroll under it.
                @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
                stickyHeader(key = "d-${day.date}") {
                    DayHeader(day, Modifier.background(MaterialTheme.colorScheme.background))
                }
                item(key = "c-${day.date}") {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = MaterialTheme.shapes.large,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column {
                            day.rows.forEachIndexed { i, row ->
                                if (i > 0) {
                                    HorizontalDivider(
                                        Modifier.padding(start = 68.dp),
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                    )
                                }
                                ReceiptRow(
                                    row,
                                    isSelected = row.id in selected,
                                    converted = shown.filter { it != row.currency }.map { row.convertedTo(it, converter) },
                                    onClick = { onClick(row.id) },
                                    onLongClick = { onLongClick(row.id) },
                                )
                            }
                        }
                    }
                }
            }
        }
        if (hasEarlier) {
            item(key = "earlier") {
                androidx.compose.material3.OutlinedButton(
                    onClick = onOpenHistory,
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                ) { Text(stringResource(R.string.earlier_months)) }
            }
        }
    }
}

/** "Today · 35.36 EUR", "Yesterday", "Fri, 27 Nov". */
@Composable
private fun DayHeader(day: DaySection, modifier: Modifier = Modifier) {
    val today = Time.today()
    val name = when (day.date) {
        today -> stringResource(R.string.today)
        today.minusDays(1) -> stringResource(R.string.yesterday)
        else -> Time.formatDayShort(day.date)
    }
    Row(
        modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 14.dp, bottom = 6.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Text(name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        Text(
            day.converted?.takeIf { it.complete }?.let { formatConverted(it) } ?: formatTotals(day.totals),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.privateAmount(),
        )
    }
}

@Composable
private fun SectionHeader(
    title: String,
    totals: Totals,
    converted: Converted?,
    style: androidx.compose.ui.text.TextStyle,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(title, style = style, color = MaterialTheme.colorScheme.primary)
        Text(
            converted?.takeIf { it.complete }?.let { formatConverted(it) } ?: formatTotals(totals),
            style = style,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.privateAmount(),
        )
    }
}

@Composable
private fun ReceiptRow(
    row: ReceiptListRow,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    converted: List<Converted> = emptyList(),
) {
    val title = ShopNames.clean(row.storeName) ?: row.note ?: row.categoryName
        ?: row.merchantName ?: stringResource(R.string.receipt)
    val secondLine = listOfNotNull(row.categoryName?.takeIf { it != title }, Time.formatTime(row.occurredAt))
        .joinToString(" · ")
    val problem = statusLabel(row.status)

    Row(
        Modifier
            .fillMaxWidth()
            .background(if (isSelected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CategoryIcon(row.categoryIcon, row.categoryColor, size = 40.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                secondLine,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            // Small coloured labels: account, recurring, no receipt, problems.
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                row.accountName?.let { Pill("${row.accountIcon.orEmpty()} $it", row.accountColor) }
                if (row.source == ReceiptSource.RECURRING) Pill(stringResource(R.string.label_recurring), null)
                if (row.source == ReceiptSource.WALLET) Pill(stringResource(R.string.label_no_receipt), null)
                if (row.source == ReceiptSource.EMAIL) Pill(stringResource(R.string.label_email), null)
                if (row.source == ReceiptSource.APP) Pill(stringResource(R.string.label_app), null)
                if (row.fromPhoto) Pill(stringResource(R.string.label_recognized), 0xFFFFA726)
                problem?.let { Pill(it, 0xFFEF5350) }
            }
        }
        Spacer(Modifier.width(8.dp))
        val amount = row.totalAmount
        Column(horizontalAlignment = Alignment.End) {
            Text(
                when {
                    amount == null -> "—"
                    row.type == ReceiptType.REFUND -> "+" + Money.format(amount, row.currency)
                    else -> Money.format(amount, row.currency)
                },
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                color = if (row.type == ReceiptType.REFUND) Color(0xFF66BB6A) else Color.Unspecified,
                modifier = Modifier.privateAmount(),
            )
            val conv = converted.filter { it.complete }
            if (amount != null && conv.isNotEmpty()) {
                Text(
                    conv.joinToString(" · ") { "≈ " + Money.format(kotlin.math.abs(it.amount), it.currency) },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.privateAmount(),
                )
            }
        }
    }
}

/** Small rounded label tinted with [color] (account colour, red for problems). */
@Composable
private fun Pill(text: String, color: Long?) {
    val tint = color?.let { Color(it.toInt()) } ?: MaterialTheme.colorScheme.outline
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        maxLines = 1,
        modifier = Modifier
            .background(tint.copy(alpha = 0.22f), androidx.compose.foundation.shape.RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 1.dp),
    )
}

@Composable
private fun statusLabel(status: ReceiptStatus): String? = when (status) {
    ReceiptStatus.MANUAL -> null
    ReceiptStatus.FETCHED -> null
    ReceiptStatus.PENDING -> stringResource(R.string.status_pending)
    ReceiptStatus.NO_QR -> stringResource(R.string.status_no_qr)
    ReceiptStatus.FAILED -> stringResource(R.string.status_failed)
    ReceiptStatus.RECOGNIZED -> null
}

/** "1,200 RSD · 15 EUR". Empty totals show as zero in [emptyCurrency]. */
/** "≈ 35.46 EUR" when converted at daily rates, "35.46 EUR" when everything was in that currency. */
private fun formatConverted(c: Converted): String =
    (if (c.approximate) "≈ " else "") + Money.format(c.amount, c.currency)

private fun formatTotals(totals: Totals, emptyCurrency: String = "RSD"): String =
    if (totals.isEmpty()) {
        Money.format(0, emptyCurrency)
    } else {
        totals.entries.joinToString(" · ") { (code, amount) -> Money.format(amount, code) }
    }
