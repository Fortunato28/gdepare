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
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.anton.finance.R
import dev.anton.finance.data.CategoryRepository
import dev.anton.finance.data.ReceiptRepository
import dev.anton.finance.data.db.PaymentStatus
import dev.anton.finance.data.db.ReceiptListRow
import dev.anton.finance.data.db.ReceiptStatus
import dev.anton.finance.data.db.WalletPaymentEntity
import dev.anton.finance.ui.privateAmount
import dev.anton.finance.util.Money
import dev.anton.finance.util.Time
import dev.anton.finance.wallet.PaymentRow
import dev.anton.finance.wallet.WalletRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class InboxState(
    val payments: List<WalletPaymentEntity> = emptyList(),
    val uncategorized: Int = 0,
    val problems: List<ReceiptListRow> = emptyList(),
    /** Receipt id -> the card payment it is probably for; shown with the receipt, not as one more thing to do. */
    val paidBy: Map<Long, WalletPaymentEntity> = emptyMap(),
    val loaded: Boolean = false,
) {
    val count: Int get() = payments.size + uncategorized + problems.size

    companion object {
        private const val SAME_PURCHASE_MS = 30 * 60_000L

        /**
         * A scanned receipt that hasn't loaded has no amount yet, so its card payment can't be linked and
         * one purchase would count twice. Each such receipt takes the nearest payment within 30 minutes
         * of the scan. A wrong guess is harmless: once the receipt loads, the payment is back by itself.
         */
        fun of(payments: List<WalletPaymentEntity>, uncategorized: Int, problems: List<ReceiptListRow>): InboxState {
            val paidBy = mutableMapOf<Long, WalletPaymentEntity>()
            val taken = mutableSetOf<Long>()
            problems.filter { it.totalAmount == null }
                .flatMap { r -> payments.map { p -> Triple(r, p, kotlin.math.abs(r.occurredAt - p.postedAt)) } }
                .filter { it.third <= SAME_PURCHASE_MS }
                .sortedBy { it.third }
                .forEach { (r, p, _) -> if (r.id !in paidBy && taken.add(p.id)) paidBy[r.id] = p }
            return InboxState(payments.filter { it.id !in taken }, uncategorized, problems, paidBy, loaded = true)
        }
    }
}

/** Everything that needs my attention, in one place. */
class InboxViewModel(
    private val wallet: WalletRepository,
    categories: CategoryRepository,
    receipts: ReceiptRepository,
) : ViewModel() {
    val state: StateFlow<InboxState> = combine(
        wallet.observeAll().map { l -> l.filter { it.status == PaymentStatus.UNMATCHED } },
        categories.observeUncategorizedCount(),
        receipts.observeReceiptList().map { l ->
            l.filter {
                it.status == ReceiptStatus.FAILED || it.status == ReceiptStatus.NO_QR ||
                    it.status == ReceiptStatus.PENDING || it.status == ReceiptStatus.RECOGNIZED
            }
        },
    ) { p, u, r -> InboxState.of(p, u, r) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), InboxState())

    fun ignore(id: Long) = viewModelScope.launch { wallet.ignore(id) }
    fun noReceipt(id: Long) = viewModelScope.launch { wallet.addWithoutReceipt(id) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InboxScreen(
    viewModel: InboxViewModel,
    onScan: () -> Unit,
    onAddExpense: (paymentId: Long) -> Unit,
    onOpenReceipt: (Long) -> Unit,
    onOpenUncategorized: () -> Unit,
    onOpenAllPayments: () -> Unit,
    newsUnread: Int = 0,
    onOpenNews: () -> Unit = {},
    onOpenHistory: () -> Unit = {},
) {
    val s by viewModel.state.collectAsStateWithLifecycle()
    Scaffold(topBar = { TopAppBar(title = { Text(stringResource(R.string.inbox)) }, actions = {
        // Developer messages archive: read ones leave the Inbox list but are always here.
        IconButton(onClick = onOpenNews) { Text("📣", style = MaterialTheme.typography.titleLarge) }
        // Everything handled before: card payments, expenses added by themselves, all developer messages.
        IconButton(onClick = onOpenHistory) { Text("🕘", style = MaterialTheme.typography.titleLarge) }
        dev.anton.finance.ui.PrivacyButton(); dev.anton.finance.ui.SettingsButton()
    }) }) { padding ->
        if (s.loaded && s.count == 0 && newsUnread == 0) {
            Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("✅", style = MaterialTheme.typography.displaySmall)
                    Text(stringResource(R.string.inbox_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = onOpenHistory) { Text(stringResource(R.string.inbox_history)) }
                }
            }
            return@Scaffold
        }
        LazyColumn(
            Modifier.padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (newsUnread > 0) {
                item {
                    Block {
                        Row(
                            Modifier.fillMaxWidth().clickable(onClick = onOpenNews).padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("📣", Modifier.padding(end = 12.dp))
                            Text(pluralStringResource(R.plurals.news_unread, newsUnread, newsUnread), Modifier.weight(1f))
                            Text("›", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            if (s.payments.isNotEmpty()) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Section(pluralStringResource(R.plurals.inbox_payments, s.payments.size, s.payments.size), Modifier.weight(1f))
                        TextButton(onClick = onOpenAllPayments) { Text(stringResource(R.string.all)) }
                    }
                }
                item {
                    Block {
                        s.payments.forEachIndexed { i, p ->
                            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                            PaymentRow(
                                p,
                                onAddExpense = { onAddExpense(p.id) },
                                onNoReceipt = { viewModel.noReceipt(p.id) },
                                onScan = onScan,
                                onIgnore = { viewModel.ignore(p.id) },
                                onUnignore = {},
                                onOpenReceipt = {},
                            )
                        }
                    }
                }
            }
            if (s.uncategorized > 0) {
                item {
                    Block {
                        Row(
                            Modifier.fillMaxWidth().clickable(onClick = onOpenUncategorized).padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("🏷️", Modifier.padding(end = 12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(pluralStringResource(R.plurals.inbox_uncategorized, s.uncategorized, s.uncategorized))
                                Text(
                                    stringResource(R.string.inbox_uncategorized_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text("›", color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
            if (s.problems.isNotEmpty()) {
                item { Section(pluralStringResource(R.plurals.inbox_problems, s.problems.size, s.problems.size)) }
                item {
                    Block {
                        s.problems.forEachIndexed { i, r ->
                            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                            Row(
                                Modifier.fillMaxWidth().clickable { onOpenReceipt(r.id) }.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(r.storeName ?: r.note ?: stringResource(R.string.receipt))
                                    Text(
                                        "${Time.formatDay(Time.localDate(r.occurredAt))} · " + stringResource(
                                            when (r.status) {
                                                ReceiptStatus.FAILED -> R.string.status_failed
                                                ReceiptStatus.NO_QR -> R.string.status_no_qr
                                                ReceiptStatus.RECOGNIZED -> R.string.label_recognized
                                                else -> R.string.status_pending
                                            },
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (r.status == ReceiptStatus.FAILED) MaterialTheme.colorScheme.error
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    s.paidBy[r.id]?.let { p ->
                                        val amount = p.amount?.let { a -> p.currency?.let { c -> Money.format(a, c) } }
                                        Row {
                                            Text(
                                                "💳 " + (p.merchant ?: p.title.orEmpty()) + if (amount != null) " · " else "",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false),
                                            )
                                            if (amount != null) Text(
                                                amount,
                                                Modifier.privateAmount(),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                                r.totalAmount?.let {
                                    Text(Money.format(it, r.currency), Modifier.privateAmount())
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
private fun Section(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = modifier)
}

@Composable
private fun Block(content: @Composable () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
        Column { content() }
    }
}
