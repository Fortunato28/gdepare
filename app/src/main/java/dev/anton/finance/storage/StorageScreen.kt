package dev.anton.finance.storage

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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.anton.finance.R
import dev.anton.finance.data.PhotoStore
import dev.anton.finance.data.db.PhotoDao
import dev.anton.finance.data.db.ReceiptStatus
import dev.anton.finance.wallet.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

fun formatBytes(b: Long): String = when {
    b >= 1_000_000_000 -> "%.1f GB".format(b / 1e9)
    b >= 1_000_000 -> "%.1f MB".format(b / 1e6)
    else -> "%d KB".format(b / 1000)
}

/** Settings -> Storage: how much space photos take, how long to keep them, clean up now. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StorageScreen(
    dao: PhotoDao,
    store: PhotoStore,
    cleaner: PhotoCleaner,
    settings: AppSettings,
    onBack: () -> Unit,
    onExport: () -> Unit = {},
) {
    val photos by dao.observeAll().collectAsStateWithLifecycle(emptyList())
    var sizes by remember { mutableStateOf(0L to 0L) } // total, of downloaded receipts
    LaunchedEffect(photos) {
        sizes = withContext(Dispatchers.IO) {
            val total = photos.sumOf { store.file(it.relativePath).length() }
            val fetched = photos.filter { it.status == ReceiptStatus.FETCHED }.sumOf { store.file(it.relativePath).length() }
            total to fetched
        }
    }
    var months by remember { mutableStateOf(settings.photoRetentionMonths) }
    var preview by remember { mutableStateOf<CleanupResult?>(null) }
    var confirm by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf<CleanupResult?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(months, photos) { preview = cleaner.preview(months) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.storage)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.large) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(stringResource(R.string.photos_take), style = MaterialTheme.typography.labelLarge)
                    Text(formatBytes(sizes.first), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.SemiBold)
                    Text(pluralStringResource(R.plurals.photos_n, photos.size, photos.size))
                    Text(
                        stringResource(R.string.photos_of_downloaded, formatBytes(sizes.second)),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.large) {
                Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    Text(
                        stringResource(R.string.keep_photos),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                    listOf(0, 1, 3, 6, 12).forEach { m ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    months = m
                                    settings.photoRetentionMonths = m
                                }
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = months == m, onClick = {
                                months = m
                                settings.photoRetentionMonths = m
                            })
                            Text(
                                if (m == 0) stringResource(R.string.keep_forever)
                                else pluralStringResource(R.plurals.keep_months, m, m),
                            )
                        }
                    }
                    Text(
                        stringResource(R.string.cleanup_rules),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
            val p = preview
            if (months > 0 && p != null) {
                Text(
                    if (p.photos == 0) stringResource(R.string.nothing_to_clean)
                    else stringResource(R.string.can_remove, p.photos, formatBytes(p.bytes)),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(onClick = { confirm = true }, enabled = p.photos > 0, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.clean_up_now))
                }
            }
            done?.let { Text(stringResource(R.string.cleaned, it.photos, formatBytes(it.bytes)), color = MaterialTheme.colorScheme.primary) }
        }
    }

    if (confirm) {
        val p = preview ?: return
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(stringResource(R.string.clean_up_title, p.photos)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.clean_up_text, formatBytes(p.bytes)))
                    Text(stringResource(R.string.clean_up_export_first), color = MaterialTheme.colorScheme.primary)
                    TextButton(onClick = { confirm = false; onExport() }) { Text("📦  " + stringResource(R.string.export_first)) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    scope.launch { done = cleaner.clean(months) }
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
