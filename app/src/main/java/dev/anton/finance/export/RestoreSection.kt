package dev.anton.finance.export

import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.anton.finance.R
import dev.anton.finance.storage.formatBytes
import dev.anton.finance.util.Time
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Export screen, lower part: restore everything from an export zip, or bring back what a restore replaced. */
@Composable
fun RestoreSection(restorer: Restorer, background: CoroutineScope) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by restorer.state.collectAsStateWithLifecycle()
    var refresh by remember { mutableIntStateOf(0) }
    var saved by remember { mutableStateOf<List<SavedCopy>>(emptyList()) }
    LaunchedEffect(refresh) { saved = restorer.savedCopies() }
    var confirmRestore by remember { mutableStateOf(false) }
    var confirmBack by remember { mutableStateOf<SavedCopy?>(null) }
    var confirmDelete by remember { mutableStateOf<SavedCopy?>(null) }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) background.launch {
            val size = runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                    if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null
                }
            }.getOrNull()
            restorer.stage(size) { context.contentResolver.openInputStream(uri) ?: error("can't open the file") }
        }
    }
    fun date(ms: Long) = Instant.ofEpochMilli(ms).atZone(Time.ZONE)
        .format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(Time.locale()))

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.restore_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.restore_what), style = MaterialTheme.typography.bodyMedium)
        when (val s = state) {
            RestoreState.Idle -> OutlinedButton(
                onClick = { pick.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.restore_choose)) }
            RestoreState.Checking -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.restore_checking))
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            is RestoreState.Ready -> Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.large) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("✅  " + stringResource(R.string.restore_checked), style = MaterialTheme.typography.titleSmall)
                    s.info.createdAt?.let { Text(stringResource(R.string.restore_made, date(it))) }
                    Text(
                        pluralStringResource(R.plurals.expenses_n, s.info.expenses, s.info.expenses) + " · " +
                            pluralStringResource(R.plurals.photos_n, s.info.photos, s.info.photos),
                    )
                    Text(
                        stringResource(R.string.restore_replaces, pluralStringResource(R.plurals.expenses_n, s.info.currentExpenses, s.info.currentExpenses)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { confirmRestore = true }) { Text(stringResource(R.string.restore_go)) }
                        TextButton(onClick = { restorer.cancel() }) { Text(stringResource(R.string.cancel)) }
                    }
                }
            }
            is RestoreState.Failed -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    when (s.reason) {
                        RestoreState.Reason.NOT_A_BACKUP -> stringResource(R.string.restore_not_backup)
                        RestoreState.Reason.NEWER_APP -> stringResource(R.string.restore_newer)
                        RestoreState.Reason.DAMAGED -> stringResource(R.string.restore_damaged)
                        RestoreState.Reason.NO_SPACE -> stringResource(R.string.restore_no_space)
                        RestoreState.Reason.ERROR -> stringResource(R.string.restore_error, s.detail)
                    },
                    color = MaterialTheme.colorScheme.error,
                )
                OutlinedButton(onClick = { restorer.cancel() }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.ok)) }
            }
        }

        saved.forEach { copy ->
            Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.large) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("🗃️  " + stringResource(R.string.restore_saved_title), style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(R.string.restore_saved_info, date(copy.createdAt), formatBytes(copy.bytes)), style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { confirmBack = copy }) { Text(stringResource(R.string.restore_bring_back)) }
                        TextButton(
                            onClick = { confirmDelete = copy },
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        ) { Text(stringResource(R.string.delete)) }
                    }
                }
            }
        }
    }

    if (confirmRestore) AlertDialog(
        onDismissRequest = { confirmRestore = false },
        title = { Text(stringResource(R.string.restore_confirm_title)) },
        text = { Text(stringResource(R.string.restore_confirm_text)) },
        confirmButton = {
            TextButton(onClick = {
                confirmRestore = false
                if (restorer.confirm()) Restorer.restart(context)
            }) { Text(stringResource(R.string.restore_go)) }
        },
        dismissButton = { TextButton(onClick = { confirmRestore = false }) { Text(stringResource(R.string.cancel)) } },
    )
    confirmBack?.let { copy ->
        AlertDialog(
            onDismissRequest = { confirmBack = null },
            title = { Text(stringResource(R.string.restore_bring_back)) },
            text = { Text(stringResource(R.string.restore_bring_back_text)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmBack = null
                    scope.launch {
                        if (restorer.stageSaved(copy)) Restorer.restart(context)
                        else Toast.makeText(context, R.string.restore_bring_back_failed, Toast.LENGTH_LONG).show()
                    }
                }) { Text(stringResource(R.string.restore_bring_back)) }
            },
            dismissButton = { TextButton(onClick = { confirmBack = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    confirmDelete?.let { copy ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text(stringResource(R.string.restore_delete_title)) },
            text = { Text(stringResource(R.string.restore_delete_text, formatBytes(copy.bytes))) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = null
                    scope.launch { restorer.delete(copy); refresh++ }
                }) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
