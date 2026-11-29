package dev.anton.finance.export

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.anton.finance.R
import dev.anton.finance.storage.formatBytes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Settings -> Export: build the zip (database + photos), then share it or save it to a file. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportScreen(exporter: Exporter, restorer: Restorer, background: CoroutineScope, onBack: () -> Unit) {
    val context = LocalContext.current
    val state by exporter.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var estimate by remember { mutableStateOf<Pair<Int, Long>?>(null) }
    LaunchedEffect(Unit) { estimate = exporter.estimate() }
    val saved = stringResource(R.string.export_saved)
    val saveFailed = stringResource(R.string.export_save_failed)
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) scope.launch {
            Toast.makeText(context, if (exporter.saveTo(uri)) saved else saveFailed, Toast.LENGTH_LONG).show()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.export)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(stringResource(R.string.export_what), style = MaterialTheme.typography.bodyMedium)
            estimate?.let { (photos, bytes) ->
                Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.large) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("🗄️  " + stringResource(R.string.export_database))
                        Text("📷  " + pluralStringResource(R.plurals.photos_n, photos, photos))
                        Text(
                            stringResource(R.string.export_about_size, formatBytes(bytes)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            when (val s = state) {
                ExportState.Idle -> Button(
                    onClick = { background.launch { exporter.create() } },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.export_create)) }
                is ExportState.Working -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (s.total == 0) {
                        Text(stringResource(R.string.export_copying_db))
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    } else {
                        Text(stringResource(R.string.export_progress, s.done, s.total))
                        LinearProgressIndicator(progress = { s.done.toFloat() / s.total }, modifier = Modifier.fillMaxWidth())
                    }
                }
                is ExportState.Ready -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.large) {
                        Column(Modifier.fillMaxWidth().padding(16.dp)) {
                            Text("✅  " + stringResource(R.string.export_ready), style = MaterialTheme.typography.titleMedium)
                            Text("${s.file.name} · ${formatBytes(s.file.length())}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Button(onClick = {
                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", s.file)
                        val send = Intent(Intent.ACTION_SEND)
                            .setType("application/zip")
                            .putExtra(Intent.EXTRA_STREAM, uri)
                            .putExtra(Intent.EXTRA_SUBJECT, s.file.name)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        context.startActivity(Intent.createChooser(send, null))
                    }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.export_share)) }
                    OutlinedButton(onClick = { save.launch(s.file.name) }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.export_save))
                    }
                    TextButton(onClick = { exporter.reset() }) { Text(stringResource(R.string.export_again)) }
                }
                is ExportState.Failed -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (s.reason == "not enough space") stringResource(R.string.export_no_space)
                        else stringResource(R.string.export_failed, s.reason),
                        color = MaterialTheme.colorScheme.error,
                    )
                    Button(onClick = { background.launch { exporter.create() } }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.export_create))
                    }
                }
            }
            Text(
                stringResource(R.string.export_privacy),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            RestoreSection(restorer, background)
        }
    }
}
