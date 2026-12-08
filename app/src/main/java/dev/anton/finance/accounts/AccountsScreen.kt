package dev.anton.finance.accounts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.anton.finance.R
import dev.anton.finance.data.ReceiptRepository
import dev.anton.finance.data.db.AccountKind
import dev.anton.finance.ui.category.CategoryColors
import dev.anton.finance.ui.category.CategoryIcon
import dev.anton.finance.ui.privateAmount
import dev.anton.finance.util.Money
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

val AccountEmoji = listOf(
    "💵", "💶", "💷", "💴", "💳", "🏦", "🪙", "👛", "💰", "🐷", "💼", "📱",
    "🇷🇸", "🇬🇪", "🇹🇭", "🇪🇺", "🇷🇺", "🇺🇸", "🇬🇧", "🇹🇷", "🌍", "⭐", "❤️", "🔒",
)

class AccountsViewModel(private val repo: AccountRepository, receipts: ReceiptRepository) : ViewModel() {
    val accounts: StateFlow<List<AccountWithBalance>> = repo.observeAccounts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val currencies: StateFlow<List<String>> = receipts.observeCurrencies().map { l -> l.map { it.code } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun save(t: AccountEdit) = viewModelScope.launch {
        val balance = t.balance()
        if (t.id == null) {
            repo.add(t.name, t.icon, t.color, t.currency, t.kind, t.cardMatch, balance ?: 0)
        } else {
            repo.update(t.id, t.name, t.icon, t.color, t.currency, t.kind, t.cardMatch, t.archived)
            // A changed balance is saved as a correction, like "Set balance" (expenses stay as they are).
            if (balance != null && balance != t.originalBalance) repo.setBalance(t.id, balance)
        }
        if (t.id != null && t.isDefault) repo.setDefault(t.id)
    }

    fun delete(id: Long, moveTo: Long) = viewModelScope.launch { repo.delete(id, moveTo) }
}

data class AccountEdit(
    val id: Long?,
    val name: String,
    val icon: String?,
    val color: Long?,
    val currency: String,
    val kind: AccountKind,
    val cardMatch: String?,
    val archived: Boolean,
    val isDefault: Boolean,
    /** Typed without the sign (Samsung's number keyboard has no minus); [negative] gives it. */
    val startBalance: String = "",
    val negative: Boolean = false,
    /** Balance when the dialog opened (existing account): unchanged -> no correction. */
    val originalBalance: Long? = null,
) {
    /** The typed balance; null if the field holds no amount (empty: 0 for a new account). */
    fun balance(): Long? {
        if (startBalance.isBlank()) return if (id == null) 0 else null
        return Money.parseLenient(startBalance)?.let { (minus, v) -> if (minus != negative) -v else v }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountsScreen(
    viewModel: AccountsViewModel,
    onBack: (() -> Unit)?,
    onOpenAccount: (Long) -> Unit,
    /** Open the "new account" form right away (from the + on the main screen). */
    startAdding: Boolean = false,
) {
    val accounts by viewModel.accounts.collectAsStateWithLifecycle()
    val currencies by viewModel.currencies.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<AccountEdit?>(null) }
    var deleting by remember { mutableStateOf<AccountWithBalance?>(null) }
    var startedAdding by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(currencies) {
        if (startAdding && !startedAdding && currencies.isNotEmpty()) {
            startedAdding = true
            editing = AccountEdit(
                null, "", AccountEmoji[4], CategoryColors[4], currencies.first(),
                AccountKind.BANK, null, archived = false, isDefault = false,
            )
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.accounts)) },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                        }
                    }
                },
                actions = {
                    dev.anton.finance.ui.PrivacyButton()
                    dev.anton.finance.ui.SettingsButton()
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = {
                    editing = AccountEdit(
                        null, "", AccountEmoji[4], CategoryColors[4], currencies.firstOrNull() ?: "RSD",
                        AccountKind.BANK, null, archived = false, isDefault = false,
                    )
                },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text(stringResource(R.string.add_account)) },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(bottom = 96.dp)) {
            item {
                Text(
                    stringResource(R.string.accounts_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            items(accounts, key = { it.account.id }) { a ->
                AccountCard(a, onClick = { onOpenAccount(a.account.id) }, onEdit = {
                    editing = AccountEdit(
                        a.account.id, a.account.name, a.account.icon, a.account.color, a.account.currency,
                        a.account.kind, a.account.cardMatch, a.account.archived, a.account.isDefault,
                        startBalance = Money.toInput(kotlin.math.abs(a.balance)), negative = a.balance < 0,
                        originalBalance = a.balance,
                    )
                })
            }
        }
    }

    editing?.let { t ->
        AccountEditDialog(
            initial = t,
            currencies = currencies,
            onSave = {
                viewModel.save(it)
                editing = null
            },
            onDelete = {
                deleting = accounts.firstOrNull { it.account.id == t.id }
                editing = null
            },
            onDismiss = { editing = null },
        )
    }
    deleting?.let { d ->
        val others = accounts.filter { it.account.id != d.account.id && !it.account.archived }
        var moveTo by remember { mutableStateOf(others.firstOrNull { it.account.isDefault }?.account?.id ?: others.firstOrNull()?.account?.id) }
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.delete_account_title, d.account.name)) },
            text = {
                if (others.isEmpty()) {
                    Text(stringResource(R.string.delete_account_last))
                } else {
                    Column {
                        Text(stringResource(R.string.delete_account_move))
                        others.forEach { o ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (o.account.id == moveTo) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                                    .clickable { moveTo = o.account.id }
                                    .padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                CategoryIcon(o.account.icon, o.account.color, size = 28.dp)
                                Text(o.account.name, Modifier.padding(start = 10.dp))
                            }
                        }
                    }
                }
            },
            confirmButton = {
                if (others.isNotEmpty()) {
                    TextButton(onClick = {
                        moveTo?.let { viewModel.delete(d.account.id, it) }
                        deleting = null
                    }) { Text(stringResource(R.string.delete)) }
                }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** Account as a card tinted with its own colour (accounts screen). */
@Composable
private fun AccountCard(a: AccountWithBalance, onClick: () -> Unit, onEdit: () -> Unit) {
    val tint = a.account.color?.let { Color(it.toInt()) } ?: MaterialTheme.colorScheme.outline
    androidx.compose.material3.Surface(
        onClick = onClick,
        color = androidx.compose.ui.graphics.lerp(MaterialTheme.colorScheme.surfaceContainer, tint, 0.18f),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp),
    ) {
        Row(Modifier.padding(start = 16.dp, top = 14.dp, bottom = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            CategoryIcon(a.account.icon, a.account.color, size = 48.dp)
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Text(a.account.name, style = MaterialTheme.typography.titleMedium)
                val sub = listOfNotNull(
                    a.account.currency,
                    if (a.account.isDefault) stringResource(R.string.default_label) else null,
                    a.account.cardMatch?.let { stringResource(R.string.card_short, dev.anton.finance.ui.privateCard(it)) },
                    if (a.account.archived) stringResource(R.string.archived) else null,
                ).joinToString(" · ")
                Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                (if (a.approximate) "≈ " else "") + Money.format(a.balance, a.account.currency),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                color = if (a.balance < 0) MaterialTheme.colorScheme.error else Color.Unspecified,
                modifier = Modifier.privateAmount(),
            )
            IconButton(onClick = onEdit) {
                Icon(
                    Icons.Filled.Edit,
                    contentDescription = stringResource(R.string.edit),
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
fun AccountRow(a: AccountWithBalance, onClick: () -> Unit, onEdit: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CategoryIcon(a.account.icon, a.account.color, size = 40.dp)
        Column(Modifier.weight(1f).padding(start = 16.dp)) {
            Text(a.account.name, color = if (a.account.archived) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified)
            val sub = listOfNotNull(
                a.account.currency,
                if (a.account.isDefault) stringResource(R.string.default_label) else null,
                a.account.cardMatch?.let { stringResource(R.string.card_short, dev.anton.finance.ui.privateCard(it)) },
                if (a.account.archived) stringResource(R.string.archived) else null,
            ).joinToString(" · ")
            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(
            (if (a.approximate) "≈ " else "") + Money.format(a.balance, a.account.currency),
            style = MaterialTheme.typography.bodyLarge,
            color = if (a.balance < 0) MaterialTheme.colorScheme.error else Color.Unspecified,
            modifier = Modifier.privateAmount(),
        )
        if (onEdit != null) {
            IconButton(onClick = onEdit) {
                Icon(
                    Icons.Filled.Edit,
                    contentDescription = stringResource(R.string.edit),
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun AccountEditDialog(
    initial: AccountEdit,
    currencies: List<String>,
    onSave: (AccountEdit) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    var t by remember { mutableStateOf(initial) }
    var balanceError by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (initial.id == null) R.string.add_account else R.string.edit_account)) },
        text = {
            LazyColumn(Modifier.heightIn(max = 520.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CategoryIcon(t.icon, t.color, size = 48.dp)
                        OutlinedTextField(
                            value = t.name,
                            onValueChange = { t = t.copy(name = it) },
                            label = { Text(stringResource(R.string.name)) },
                            singleLine = true,
                            modifier = Modifier.padding(start = 12.dp),
                        )
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(t.kind == AccountKind.BANK, { t = t.copy(kind = AccountKind.BANK) }, { Text(stringResource(R.string.kind_bank)) })
                        FilterChip(t.kind == AccountKind.CASH, { t = t.copy(kind = AccountKind.CASH) }, { Text(stringResource(R.string.kind_cash)) })
                    }
                }
                item {
                    Text(stringResource(R.string.currency), style = MaterialTheme.typography.labelLarge)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(currencies) { c ->
                            FilterChip(t.currency == c, { t = t.copy(currency = c) }, { Text(c) })
                        }
                    }
                }
                item {
                    OutlinedTextField(
                        value = t.startBalance,
                        onValueChange = { t = t.copy(startBalance = it); balanceError = false },
                        label = { Text(stringResource(if (initial.id == null) R.string.start_balance else R.string.balance_now)) },
                        prefix = { if (t.negative) Text("−") },
                        suffix = { Text(t.currency) },
                        singleLine = true,
                        isError = balanceError,
                        supportingText = {
                            Text(stringResource(if (balanceError) R.string.set_balance_invalid else if (initial.id == null) R.string.start_balance_hint else R.string.balance_now_hint))
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth().privateAmount(),
                    )
                    FilterChip(t.negative, { t = t.copy(negative = !t.negative) }, { Text(stringResource(R.string.set_balance_negative)) })
                }
                if (t.kind == AccountKind.BANK) {
                    item {
                        OutlinedTextField(
                            value = t.cardMatch.orEmpty(),
                            onValueChange = { t = t.copy(cardMatch = it) },
                            label = { Text(stringResource(R.string.card_match)) },
                            supportingText = { Text(stringResource(R.string.card_match_hint)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                item {
                    Text(stringResource(R.string.icon), style = MaterialTheme.typography.labelLarge)
                    LazyVerticalGrid(columns = GridCells.Adaptive(44.dp), modifier = Modifier.heightIn(max = 150.dp)) {
                        items(AccountEmoji) { e ->
                            Box(
                                Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (e == t.icon) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                                    .clickable { t = t.copy(icon = e) },
                                contentAlignment = Alignment.Center,
                            ) { Text(e, fontSize = 22.sp) }
                        }
                    }
                }
                item {
                    Text(stringResource(R.string.color), style = MaterialTheme.typography.labelLarge)
                    LazyRow {
                        items(CategoryColors) { c ->
                            Box(
                                Modifier
                                    .padding(4.dp)
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(Color(c.toInt()))
                                    .then(if (c == t.color) Modifier.border(3.dp, Color.White, CircleShape) else Modifier)
                                    .clickable { t = t.copy(color = c) },
                            )
                        }
                    }
                }
                if (initial.id != null) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.default_account), Modifier.weight(1f))
                            Switch(checked = t.isDefault, onCheckedChange = { t = t.copy(isDefault = it) }, enabled = !initial.isDefault)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.archive_account), Modifier.weight(1f))
                            Switch(checked = t.archived, onCheckedChange = { t = t.copy(archived = it) })
                        }
                        TextButton(onClick = onDelete) {
                            Text(stringResource(R.string.delete_account), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (t.balance() == null) balanceError = true else onSave(t)
            }, enabled = t.name.isNotBlank()) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
