package dev.anton.finance.ui.settings

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import dev.anton.finance.R
import dev.anton.finance.wallet.AppSettings

/** Every kind of GdePare notification can be switched off here. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationsScreen(settings: AppSettings, onBack: () -> Unit) {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(true) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        allowed = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    var remind by remember { mutableStateOf(settings.remindUnmatched) }
    var noReceipt by remember { mutableStateOf(settings.notifyNoReceiptAdded) }
    var recurring by remember { mutableStateOf(settings.notifyRecurring) }
    var email by remember { mutableStateOf(settings.notifyEmailAdded) }
    var unusual by remember { mutableStateOf(settings.notifyUnusualLink) }
    var news by remember { mutableStateOf(settings.notifyNews) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.notifications)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            if (!allowed) {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.notifications_off),
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { permission.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                        Text(stringResource(R.string.allow))
                    }
                }
            }
            Toggle(stringResource(R.string.notify_remind), remind) { remind = it; settings.remindUnmatched = it }
            Toggle(stringResource(R.string.notify_no_receipt), noReceipt) { noReceipt = it; settings.notifyNoReceiptAdded = it }
            Toggle(stringResource(R.string.notify_recurring), recurring) { recurring = it; settings.notifyRecurring = it }
            Toggle(stringResource(R.string.notify_email_added), email) { email = it; settings.notifyEmailAdded = it }
            Toggle(stringResource(R.string.notify_unusual_link), unusual) { unusual = it; settings.notifyUnusualLink = it }
            Toggle(stringResource(R.string.notify_news), news) { news = it; settings.notifyNews = it }
        }
    }
}

@Composable
private fun Toggle(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
