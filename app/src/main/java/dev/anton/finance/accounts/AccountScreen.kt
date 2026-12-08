package dev.anton.finance.accounts

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.anton.finance.R
import dev.anton.finance.data.ReceiptRepository
import dev.anton.finance.data.db.AccountAdjustmentEntity
import dev.anton.finance.ui.category.CategoryIcon
import dev.anton.finance.ui.home.MonthSection
import dev.anton.finance.ui.home.ReceiptList
import dev.anton.finance.ui.home.buildSections
import dev.anton.finance.ui.privateAmount
import dev.anton.finance.util.Money
import dev.anton.finance.util.Time
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class AccountState(
    val account: AccountWithBalance? = null,
    val adjustments: List<AccountAdjustmentEntity> = emptyList(),
    val sections: List<MonthSection> = emptyList(),
)

class AccountViewModel(
    private val repo: AccountRepository,
    receipts: ReceiptRepository,
    savedState: SavedStateHandle,
) : ViewModel() {
    private val id: Long = checkNotNull(savedState.get<Long>("id"))

    val state: StateFlow<AccountState> = combine(
        repo.observeAccounts(),
        repo.observeAdjustments(),
        receipts.observeAccountReceipts(id),
    ) { accounts, adj, rows ->
        AccountState(accounts.firstOrNull { it.account.id == id }, adj.filter { it.accountId == id }, buildSections(rows))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AccountState())

    fun setBalance(target: Long) = viewModelScope.launch { repo.setBalance(id, target) }
}

/** One account: balance, "set balance", corrections and the expenses paid from it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountScreen(viewModel: AccountViewModel, onBack: () -> Unit, onOpenReceipt: (Long) -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var setting by remember { mutableStateOf(false) }
    val a = state.account

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    a?.let {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CategoryIcon(it.account.icon, it.account.color, size = 32.dp)
                            Text(it.account.name, Modifier.padding(start = 12.dp))
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = { dev.anton.finance.ui.PrivacyButton() },
            )
        },
    ) { padding ->
        if (a == null) return@Scaffold
        Column(Modifier.padding(padding).fillMaxSize()) {
            val tint = a.account.color?.let { androidx.compose.ui.graphics.Color(it.toInt()) } ?: MaterialTheme.colorScheme.outline
            androidx.compose.material3.Surface(
                color = androidx.compose.ui.graphics.lerp(MaterialTheme.colorScheme.surfaceContainer, tint, 0.25f),
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
            Column(Modifier.padding(16.dp)) {
                Text(
                    (if (a.approximate) "≈ " else "") + Money.format(a.balance, a.account.currency),
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.privateAmount(),
                )
                if (!a.complete) {
                    Text(
                        stringResource(R.string.rates_missing),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedButton(onClick = { setting = true }, modifier = Modifier.padding(top = 8.dp)) {
                    Text(stringResource(R.string.set_balance))
                }
                state.adjustments.take(3).forEach { adj ->
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                        Text(
                            "${Time.formatDay(Time.localDate(adj.at))} · ${adj.note.orEmpty()}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            (if (adj.amount > 0) "+" else "") + Money.format(adj.amount, a.account.currency),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.privateAmount(),
                        )
                    }
                }
            }
            }
            ReceiptList(state.sections, emptySet(), onClick = onOpenReceipt, onLongClick = {})
        }
    }

    if (setting && a != null) {
        // Sign kept apart: Samsung's number keyboard has no minus key; an overdraft or a debt is negative.
        var negative by remember { mutableStateOf(a.balance < 0) }
        var text by remember { mutableStateOf(Money.toInput(kotlin.math.abs(a.balance))) }
        var showError by remember { mutableStateOf(false) }
        val parsed = Money.parseLenient(text)?.let { (minus, v) -> if (minus != negative) -v else v }
        AlertDialog(
            onDismissRequest = { setting = false },
            title = { Text(stringResource(R.string.set_balance)) },
            text = {
                Column {
                    Text(stringResource(R.string.set_balance_hint), style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it; showError = false },
                        prefix = { if (negative) Text("−") },
                        suffix = { Text(a.account.currency) },
                        singleLine = true,
                        isError = showError,
                        supportingText = { if (showError) Text(stringResource(R.string.set_balance_invalid)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                        androidx.compose.material3.FilterChip(
                            selected = negative,
                            onClick = { negative = !negative },
                            label = { Text(stringResource(R.string.set_balance_negative)) },
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (parsed == null) { showError = true; return@TextButton }
                    viewModel.setBalance(parsed)
                    setting = false
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = { setting = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
