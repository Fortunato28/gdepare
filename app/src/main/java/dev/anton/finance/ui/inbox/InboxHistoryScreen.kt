package dev.anton.finance.ui.inbox

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.anton.finance.R
import dev.anton.finance.data.ReceiptRepository
import dev.anton.finance.news.DeveloperNews
import dev.anton.finance.ui.privateAmount
import dev.anton.finance.util.Money
import dev.anton.finance.util.Time
import dev.anton.finance.wallet.WalletRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

class InboxHistoryViewModel(wallet: WalletRepository, receipts: ReceiptRepository, news: DeveloperNews) : ViewModel() {
    val entries: StateFlow<List<HistoryEntry>?> = combine(
        wallet.observeAll(), receipts.observeReceiptList(), news.messages, news.unread,
    ) { p, r, m, _ -> InboxHistory.build(p, r, m, news.unreadIds()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

private enum class Filter { ALL, PAYMENTS, ADDED, NEWS }

private fun HistoryEntry.Kind.filter() = when (this) {
    HistoryEntry.Kind.PAYMENT_LINKED, HistoryEntry.Kind.PAYMENT_NO_RECEIPT, HistoryEntry.Kind.PAYMENT_IGNORED -> Filter.PAYMENTS
    HistoryEntry.Kind.ADDED_EMAIL, HistoryEntry.Kind.ADDED_APP, HistoryEntry.Kind.ADDED_RECURRING -> Filter.ADDED
    HistoryEntry.Kind.NEWS -> Filter.NEWS
}

/** Inbox → 🕘: everything that was in the Inbox or was added by itself, newest first, grouped by day. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InboxHistoryScreen(
    viewModel: InboxHistoryViewModel,
    onBack: () -> Unit,
    onOpenReceipt: (Long) -> Unit,
    onOpenPayments: () -> Unit,
    onOpenNews: () -> Unit,
) {
    val all by viewModel.entries.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf(Filter.ALL) }
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(stringResource(R.string.inbox_history)) },
            navigationIcon = {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back)) }
            },
            actions = { dev.anton.finance.ui.PrivacyButton() },
        )
    }) { padding ->
        val list = all?.filter { filter == Filter.ALL || it.kind.filter() == filter }
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 4.dp)) {
                    Filter.entries.forEach { f ->
                        FilterChip(
                            selected = filter == f,
                            onClick = { filter = f },
                            label = {
                                Text(stringResource(when (f) {
                                    Filter.ALL -> R.string.all
                                    Filter.PAYMENTS -> R.string.history_payments
                                    Filter.ADDED -> R.string.history_added
                                    Filter.NEWS -> R.string.history_news
                                }))
                            },
                        )
                    }
                }
            }
            if (list != null && list.isEmpty()) {
                item {
                    Box(Modifier.fillMaxWidth().padding(top = 48.dp), contentAlignment = Alignment.Center) {
                        Text(stringResource(R.string.history_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            list.orEmpty().groupBy { Time.localDate(it.at) }.forEach { (day, entries) ->
                item(key = "d$day") {
                    Text(
                        Time.formatDay(day),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp, start = 4.dp),
                    )
                }
                item(key = "e$day") {
                    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.large) {
                        Column {
                            entries.forEachIndexed { i, e ->
                                if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                                EntryRow(e) {
                                    when {
                                        e.kind == HistoryEntry.Kind.NEWS -> onOpenNews()
                                        e.receiptId != null -> onOpenReceipt(e.receiptId)
                                        else -> onOpenPayments()
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EntryRow(e: HistoryEntry, onClick: () -> Unit) {
    val (emoji, what) = when (e.kind) {
        HistoryEntry.Kind.PAYMENT_LINKED -> "💳" to stringResource(R.string.history_linked)
        HistoryEntry.Kind.PAYMENT_NO_RECEIPT -> "💳" to stringResource(R.string.history_no_receipt)
        HistoryEntry.Kind.PAYMENT_IGNORED -> "🙈" to stringResource(R.string.history_ignored)
        HistoryEntry.Kind.ADDED_EMAIL -> "✉️" to stringResource(R.string.history_added_email)
        HistoryEntry.Kind.ADDED_APP -> "📲" to stringResource(R.string.history_added_app)
        HistoryEntry.Kind.ADDED_RECURRING -> "🔁" to stringResource(R.string.history_added_recurring)
        HistoryEntry.Kind.NEWS -> "📣" to stringResource(if (e.unread) R.string.history_news_new else R.string.history_news_item)
    }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(emoji, Modifier.padding(end = 12.dp))
        Column(Modifier.weight(1f)) {
            Text(e.title.ifEmpty { "—" }, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val time = if (e.kind == HistoryEntry.Kind.NEWS) null else Time.formatTime(e.at)
            Text(
                listOfNotNull(time, what, e.detail?.takeIf { e.kind != HistoryEntry.Kind.NEWS }).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = if (e.unread) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (e.kind == HistoryEntry.Kind.NEWS && !e.detail.isNullOrBlank()) {
                Text(
                    e.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (e.amount != null && e.currency != null) {
            Text(Money.format(e.amount, e.currency), Modifier.padding(start = 8.dp).privateAmount())
        }
    }
}
