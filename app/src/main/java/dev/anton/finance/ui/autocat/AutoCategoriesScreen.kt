package dev.anton.finance.ui.autocat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.anton.finance.R
import dev.anton.finance.autocat.AiCategorizer
import dev.anton.finance.autocat.AiProvider
import dev.anton.finance.autocat.AiSettings
import dev.anton.finance.autocat.aiMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Settings → Automatic categories: how products get a category by themselves, and the optional AI
 * (provider of my choice, my own key).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AutoCategoriesScreen(
    settings: AiSettings,
    ai: AiCategorizer,
    categories: suspend () -> List<Pair<String, String>>,
    runNow: suspend () -> Int,
    onBack: () -> Unit,
    catalog: dev.anton.finance.autocat.SharedCatalog? = null,
) {
    var share by remember { mutableStateOf(catalog?.share ?: false) }
    var provider by remember { mutableStateOf(settings.provider) }
    var model by remember { mutableStateOf(settings.model) }
    var key by remember { mutableStateOf(settings.apiKey.orEmpty()) }
    var baseUrl by remember { mutableStateOf(settings.customBaseUrl) }
    var status by remember { mutableStateOf(settings.lastStatus) }
    var busy by remember { mutableStateOf(false) }
    var models by remember { mutableStateOf<List<String>>(emptyList()) }
    val scope = rememberCoroutineScope()
    val uri = LocalUriHandler.current
    val ctx = androidx.compose.ui.platform.LocalContext.current

    fun save() {
        settings.provider = provider
        settings.model = model
        settings.apiKey = key
        settings.customBaseUrl = baseUrl
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.auto_categories)) },
                navigationIcon = {
                    IconButton(onClick = { save(); onBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        androidx.activity.compose.BackHandler { save(); onBack() }
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.auto_categories_how),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (catalog != null) {
                Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.large) {
                    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.catalog_share))
                            Text(
                                stringResource(R.string.catalog_share_text),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        androidx.compose.material3.Switch(checked = share, onCheckedChange = { share = it; catalog.share = it })
                    }
                }
            }
            Text(stringResource(R.string.ai_title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.ai_privacy),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.large) {
                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    (listOf<AiProvider?>(null) + AiProvider.entries).forEach { p ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                provider = p
                                model = p?.defaultModel.orEmpty()
                            }.padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = provider == p, onClick = { provider = p; model = p?.defaultModel.orEmpty() })
                            Text(p?.title ?: stringResource(R.string.ai_off))
                        }
                    }
                }
            }
            if (provider != null) {
                var sendShops by remember { mutableStateOf(settings.sendShopNames) }
                Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.large) {
                    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.ai_send_shops))
                            Text(
                                stringResource(R.string.ai_send_shops_text),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        androidx.compose.material3.Switch(checked = sendShops, onCheckedChange = { sendShops = it; settings.sendShopNames = it })
                    }
                }
                var readPhotos by remember { mutableStateOf(settings.readPhotos) }
                Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.large) {
                    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.ai_read_photos))
                            Text(
                                stringResource(R.string.ai_read_photos_text),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        androidx.compose.material3.Switch(checked = readPhotos, onCheckedChange = { readPhotos = it; settings.readPhotos = it })
                    }
                }
            }
            provider?.let { p ->
                if (p == AiProvider.CUSTOM) {
                    OutlinedTextField(
                        baseUrl, { baseUrl = it }, Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.ai_base_url)) },
                        placeholder = { Text("http://192.168.1.5:11434/v1") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    )
                }
                OutlinedTextField(
                    key, { key = it }, Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.ai_key)) }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
                if (p.keyUrl.isNotEmpty()) {
                    TextButton(onClick = { uri.openUri(p.keyUrl) }) { Text(stringResource(R.string.ai_get_key)) }
                }
                OutlinedTextField(
                    model, { model = it }, Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.ai_model)) }, singleLine = true,
                    supportingText = if (model == AiProvider.AUTO) {
                        { Text(stringResource(R.string.ai_model_auto_hint)) }
                    } else null,
                )
                TextButton(enabled = !busy, onClick = {
                    save()
                    busy = true
                    scope.launch {
                        withContext(Dispatchers.IO) { runCatching { ai.listModels() } }.fold(
                            { models = listOf(AiProvider.AUTO) + it; if (it.isEmpty()) status = ctx.getString(R.string.ai_no_models) },
                            { status = "✗ " + it.aiMessage() },
                        )
                        busy = false
                    }
                }) { Text(stringResource(R.string.ai_choose_model)) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = !busy, onClick = {
                        save()
                        busy = true
                        scope.launch {
                            status = withContext(Dispatchers.IO) {
                                runCatching { ai.test(categories()) }.fold(
                                    { k ->
                                        val by = ai.lastModel?.let { " ($it)" }.orEmpty()
                                        if (k == "groceries.fish_seafood") ctx.getString(R.string.ai_works, by)
                                        else ctx.getString(R.string.ai_answered_but, by, k.toString())
                                    },
                                    { "✗ " + it.aiMessage() },
                                )
                            }
                            busy = false
                        }
                    }) { Text(stringResource(R.string.ai_test)) }
                    TextButton(enabled = !busy, onClick = {
                        save()
                        busy = true
                        scope.launch {
                            val n = runNow()
                            status = ctx.getString(R.string.ai_categorised_now, n) + " " + settings.lastStatus.orEmpty()
                            busy = false
                        }
                    }) { Text(stringResource(R.string.ai_run_now)) }
                }
            }
            status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
    if (models.isNotEmpty()) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { models = emptyList() },
            title = { Text(stringResource(R.string.ai_choose_model)) },
            text = {
                androidx.compose.foundation.lazy.LazyColumn {
                    items(models.size) { i ->
                        Text(
                            if (models[i] == AiProvider.AUTO) stringResource(R.string.ai_model_auto) else models[i],
                            Modifier.fillMaxWidth().clickable {
                                model = models[i]
                                settings.model = models[i]
                                models = emptyList()
                            }.padding(vertical = 10.dp),
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { models = emptyList() }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
