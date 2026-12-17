package dev.anton.finance.wallet

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import dev.anton.finance.R

/**
 * Apps whose notifications GdePare reads to catch payments. A new source (a bank, another booking
 * site, a delivery app...) is one more entry here: its switch in [AppSettings] and its parser.
 */
enum class PaymentSource(
    val emoji: String,
    val color: Long,
    @StringRes val title: Int,
    @StringRes val text: Int,
    /** Has its own screen with more settings. */
    val hasDetails: Boolean = false,
) {
    GOOGLE_WALLET("💳", 0xFF7E57C2, R.string.source_wallet, R.string.source_wallet_text, hasDetails = true),
    BOOKING_EMAIL("🏨", 0xFF1E88E5, R.string.source_booking, R.string.source_booking_text),
    ANYGO("🚗", 0xFF43A047, R.string.source_anygo, R.string.source_anygo_text),
    WOLT_EMAIL("🛵", 0xFF00A5CF, R.string.source_wolt, R.string.source_wolt_text),
    GRAB_EMAIL("🟢", 0xFF00B14F, R.string.source_grab, R.string.source_grab_text),
    GRAB_APP("🟩", 0xFF00B14F, R.string.source_grab_app, R.string.source_grab_app_text);

    fun isOn(s: AppSettings) = when (this) {
        GOOGLE_WALLET -> s.readWallet
        BOOKING_EMAIL -> s.readBookingEmails
        ANYGO -> s.readAnyGo
        WOLT_EMAIL -> s.readWoltEmails
        GRAB_EMAIL -> s.readGrabEmails
        GRAB_APP -> s.readGrabApp
    }

    fun set(s: AppSettings, on: Boolean) = when (this) {
        GOOGLE_WALLET -> s.readWallet = on
        BOOKING_EMAIL -> s.readBookingEmails = on
        ANYGO -> s.readAnyGo = on
        WOLT_EMAIL -> s.readWoltEmails = on
        GRAB_EMAIL -> s.readGrabEmails = on
        GRAB_APP -> s.readGrabApp = on
    }
}

fun hasNotificationAccess(context: Context) =
    context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)

/** "Allow notification access" card: opens GdePare's page in Android's notification access settings. */
@Composable
fun NotificationAccessCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Card(
        modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.wallet_access_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.sources_access_text), style = MaterialTheme.typography.bodyMedium)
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

/** Settings → Payments from other apps: one place for every app whose notifications GdePare reads. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaymentSourcesScreen(
    settings: AppSettings,
    onBack: () -> Unit,
    onOpenDetails: (PaymentSource) -> Unit,
    onFeedback: () -> Unit,
) {
    val context = LocalContext.current
    var hasAccess by remember { mutableStateOf(hasNotificationAccess(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { hasAccess = hasNotificationAccess(context) }
    var closeApp by remember { mutableStateOf(settings.closeAppNotifications) }
    val on = remember { mutableStateMapOf<PaymentSource, Boolean>().apply { PaymentSource.entries.forEach { put(it, it.isOn(settings)) } } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.payment_sources)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.sources_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            if (!hasAccess) NotificationAccessCard()
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.large) {
                Column {
                    PaymentSource.entries.forEachIndexed { i, source ->
                        if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                        SourceRow(
                            source,
                            checked = on[source] == true,
                            onChange = { source.set(settings, it); on[source] = it },
                            onOpen = if (source.hasDetails) ({ onOpenDetails(source) }) else null,
                        )
                    }
                }
            }
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.large) {
                Row(
                    Modifier.fillMaxWidth().clickable { closeApp = !closeApp; settings.closeAppNotifications = closeApp }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f).padding(end = 14.dp)) {
                        Text(stringResource(R.string.sources_close), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            stringResource(R.string.sources_close_text),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = closeApp, onCheckedChange = { closeApp = it; settings.closeAppNotifications = it })
                }
            }
            Text(
                stringResource(R.string.sources_more),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            OutlinedButton(onClick = onFeedback, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.sources_suggest)) }
        }
    }
}

@Composable
private fun SourceRow(source: PaymentSource, checked: Boolean, onChange: (Boolean) -> Unit, onOpen: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().clickable { if (onOpen != null) onOpen() else onChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        dev.anton.finance.ui.category.CategoryIcon(source.emoji, source.color, size = 40.dp)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(stringResource(source.title), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(source.text), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (onOpen != null) {
                Text(
                    stringResource(R.string.sources_more_settings) + "  ›",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
