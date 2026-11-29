package dev.anton.finance.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.anton.finance.R
import dev.anton.finance.util.Time

/** Everything about currencies: the list, the currency of new expenses, totals and conversion, rates. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CurrenciesScreen(viewModel: CurrenciesViewModel, onBack: () -> Unit) {
    val currencies by viewModel.currencies.collectAsStateWithLifecycle()
    val ratesDate by viewModel.ratesDate.collectAsStateWithLifecycle()
    var showAdd by remember { mutableStateOf(false) }
    fun nameOf(code: String) = viewModel.allCurrencies.firstOrNull { it.first == code }?.second

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.currencies)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(bottom = 32.dp)) {
            // 1. Totals and conversion.
            item { Section(stringResource(R.string.totals_currency), stringResource(R.string.totals_currency_hint)) }
            items(currencies, key = { "show-" + it.code }) { c ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !c.isMain) { viewModel.setShown(c.code, !c.isShown) }
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = c.isMain || c.isShown,
                        enabled = !c.isMain,
                        onCheckedChange = { viewModel.setShown(c.code, it) },
                    )
                    Text(c.code, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    if (c.isMain) {
                        Text(
                            stringResource(R.string.main_currency),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(end = 16.dp),
                        )
                    } else if (c.isShown) {
                        TextButton(onClick = { viewModel.setMain(c.code) }) { Text(stringResource(R.string.make_main)) }
                    }
                }
            }
            item {
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        ratesDate?.let { stringResource(R.string.rates_updated, Time.formatDay(java.time.LocalDate.parse(it))) }
                            ?: stringResource(R.string.rates_never),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = viewModel::updateRates) { Text(stringResource(R.string.update_now)) }
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
            }

            // 2. Currency of new expenses.
            item { Section(stringResource(R.string.new_expense_currency), null) }
            items(currencies, key = { "def-" + it.code }) { c ->
                Row(
                    Modifier.fillMaxWidth().clickable { viewModel.setDefault(c.code) }.padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = c.isDefault, onClick = { viewModel.setDefault(c.code) })
                    Text(c.code, style = MaterialTheme.typography.bodyLarge)
                }
            }
            item { HorizontalDivider(Modifier.padding(vertical = 8.dp)) }

            // 3. The list itself.
            item { Section(stringResource(R.string.your_currencies), null) }
            items(currencies, key = { "list-" + it.code }) { c ->
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                        Text(c.code, style = MaterialTheme.typography.bodyLarge)
                        nameOf(c.code)?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (!c.isDefault && !c.isMain) {
                        IconButton(onClick = { viewModel.remove(c.code) }) {
                            Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.remove))
                        }
                    }
                }
            }
            item {
                TextButton(onClick = { showAdd = true }, modifier = Modifier.padding(horizontal = 8.dp)) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Text(stringResource(R.string.add_currency), Modifier.padding(start = 8.dp))
                }
            }
        }
    }

    if (showAdd) {
        AddCurrencyDialog(
            options = viewModel.allCurrencies.filter { (code, _) -> currencies.none { it.code == code } },
            onPick = {
                viewModel.add(it)
                showAdd = false
            },
            onDismiss = { showAdd = false },
        )
    }
}

@Composable
private fun Section(title: String, hint: String?) {
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        hint?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun AddCurrencyDialog(
    options: List<Pair<String, String>>,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val filtered = options.filter { (code, name) ->
        query.isBlank() || code.contains(query.trim(), ignoreCase = true) || name.contains(query.trim(), ignoreCase = true)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.add_currency)) },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text(stringResource(R.string.search)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(Modifier.heightIn(max = 360.dp).padding(top = 8.dp)) {
                    items(filtered, key = { it.first }) { (code, name) ->
                        Text(
                            "$code — $name",
                            modifier = Modifier.fillMaxWidth().clickable { onPick(code) }.padding(vertical = 12.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
