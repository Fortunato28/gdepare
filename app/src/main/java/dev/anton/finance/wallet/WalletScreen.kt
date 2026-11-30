package dev.anton.finance.wallet

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.anton.finance.R
import dev.anton.finance.ui.privateAmount
import dev.anton.finance.data.db.PaymentStatus
import dev.anton.finance.data.db.WalletPaymentEntity
import dev.anton.finance.util.Money
import dev.anton.finance.util.Time
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class WalletViewModel(private val repository: WalletRepository, val settings: AppSettings) : ViewModel() {
    val payments: StateFlow<List<WalletPaymentEntity>?> = repository.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun ignore(id: Long) = viewModelScope.launch { repository.ignore(id) }
    fun noReceipt(id: Long) = viewModelScope.launch { repository.addWithoutReceipt(id) }
    fun unignore(id: Long) = viewModelScope.launch { repository.unignore(id) }
    fun matchNow() = viewModelScope.launch { repository.matchAll() }
}

/** Card payments caught from Google Wallet: the ones without a receipt come first. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WalletScreen(
    viewModel: WalletViewModel,
    onBack: () -> Unit,
    onAddExpense: (paymentId: Long) -> Unit,
    onOpenReceipt: (Long) -> Unit,
    onScan: () -> Unit,
    /** true: only access + switches (Settings -> Google Wallet); false: also the payments list. */
    settingsOnly: Boolean = false,
) {
    val context = LocalContext.current
    val payments by viewModel.payments.collectAsStateWithLifecycle()
    // Checked before the first frame: no flash of the "allow access" card when it is already allowed.
    var hasAccess by remember {
        mutableStateOf(context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context))
    }
    var canNotify by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
        )
    }
    var closeMatched by remember { mutableStateOf(viewModel.settings.closeWalletWhenMatched) }
    var closeAlways by remember { mutableStateOf(viewModel.settings.closeWalletAlways) }
    var remind by remember { mutableStateOf(viewModel.settings.remindUnmatched) }
    var booking by remember { mutableStateOf(viewModel.settings.readBookingEmails) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        hasAccess = context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)
        canNotify = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        viewModel.matchNow()
    }
    val notifyPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        canNotify = it
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(if (settingsOnly) R.string.google_wallet else R.string.card_payments)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = { dev.anton.finance.ui.PrivacyButton() },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(bottom = 32.dp)) {
            item {
                if (!hasAccess) {
                    Card(
                        Modifier.fillMaxWidth().padding(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(stringResource(R.string.wallet_access_title), style = MaterialTheme.typography.titleMedium)
                            Text(stringResource(R.string.wallet_access_text), style = MaterialTheme.typography.bodyMedium)
                            Button(onClick = {
                                val component = ComponentName(context, WalletListenerService::class.java)
                                val detail = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                                    .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component.flattenToString())
                                runCatching { context.startActivity(detail) }
                                    .onFailure { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
                            }) { Text(stringResource(R.string.wallet_access_button)) }
                        }
                    }
                }
                SwitchRow(stringResource(R.string.wallet_close_matched), closeMatched || closeAlways, enabled = !closeAlways) {
                    closeMatched = it
                    viewModel.settings.closeWalletWhenMatched = it
                }
                SwitchRow(stringResource(R.string.wallet_close_always), closeAlways) {
                    closeAlways = it
                    viewModel.settings.closeWalletAlways = it
                }
                SwitchRow(stringResource(R.string.wallet_remind), remind && canNotify) {
                    if (it && !canNotify) notifyPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    remind = it
                    viewModel.settings.remindUnmatched = it
                }
                SwitchRow(stringResource(R.string.booking_read), booking) {
                    booking = it
                    viewModel.settings.readBookingEmails = it
                }
                Text(
                    stringResource(R.string.booking_read_text),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                HorizontalDivider(Modifier.padding(top = 8.dp))
            }
            val list = if (settingsOnly) emptyList() else payments.orEmpty()
            if (!settingsOnly && payments != null && list.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.wallet_empty),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
            val ordered = list.sortedWith(compareBy<WalletPaymentEntity> { it.status != PaymentStatus.UNMATCHED }.thenByDescending { it.postedAt })
            items(ordered, key = { it.id }) { p ->
                PaymentRow(
                    p,
                    onAddExpense = { onAddExpense(p.id) },
                    onNoReceipt = { viewModel.noReceipt(p.id) },
                    onScan = onScan,
                    onIgnore = { viewModel.ignore(p.id) },
                    onUnignore = { viewModel.unignore(p.id) },
                    onOpenReceipt = { p.receiptId?.let(onOpenReceipt) },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
            }
        }
    }
}

@Composable
private fun SwitchRow(text: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
internal fun PaymentRow(
    p: WalletPaymentEntity,
    onAddExpense: () -> Unit,
    onNoReceipt: () -> Unit,
    onScan: () -> Unit,
    onIgnore: () -> Unit,
    onUnignore: () -> Unit,
    onOpenReceipt: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(p.merchant ?: p.title.orEmpty(), style = MaterialTheme.typography.bodyLarge)
                Text(
                    listOfNotNull(
                        "${Time.formatDay(Time.localDate(p.postedAt))}, ${Time.formatTime(p.postedAt)}",
                        p.card?.let { dev.anton.finance.ui.privateCard(it) },
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                if (p.amount != null && p.currency != null) Money.format(p.amount, p.currency) else "—",
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.privateAmount(),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            when (p.status) {
                PaymentStatus.UNMATCHED -> {
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.payment_no_receipt),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.labelMedium,
                        )
                        Row {
                            TextButton(onClick = onScan) { Text(stringResource(R.string.scan)) }
                            TextButton(onClick = onNoReceipt) { Text(stringResource(R.string.no_receipt_action)) }
                        }
                        Row {
                            TextButton(onClick = onAddExpense) { Text(stringResource(R.string.edit_and_add)) }
                            TextButton(onClick = onIgnore) { Text(stringResource(R.string.ignore)) }
                        }
                    }
                }
                PaymentStatus.MATCHED -> {
                    Text(
                        stringResource(R.string.payment_matched),
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onOpenReceipt) { Text(stringResource(R.string.open_receipt)) }
                }
                PaymentStatus.DUPLICATE -> {}
                PaymentStatus.IGNORED -> {
                    Text(
                        stringResource(R.string.payment_ignored),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onUnignore) { Text(stringResource(R.string.undo)) }
                }
            }
        }
    }
}
