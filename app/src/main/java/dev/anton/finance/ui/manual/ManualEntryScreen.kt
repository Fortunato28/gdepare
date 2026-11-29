package dev.anton.finance.ui.manual

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.anton.finance.R
import dev.anton.finance.ui.privateAmount
import dev.anton.finance.ui.category.CategoryPicker
import dev.anton.finance.util.Time

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManualEntryScreen(viewModel: ManualEntryViewModel, onDone: () -> Unit) {
    // Close the keyboard at once when leaving (otherwise it lingers while the screen animates out).
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val leave = {
        focus.clearFocus(force = true)
        keyboard?.hide()
        onDone()
    }
    androidx.activity.compose.BackHandler { leave() }
    val form by viewModel.form.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val currencies by viewModel.currencies.collectAsStateWithLifecycle()
    val accounts by viewModel.accounts.collectAsStateWithLifecycle()
    val amountLocked by viewModel.amountLocked.collectAsStateWithLifecycle()
    val currency = form.currency ?: currencies.firstOrNull { it.isDefault }?.code ?: "RSD"
    var showDatePicker by remember { mutableStateOf(false) }
    val amountFocus = remember { FocusRequester() }

    LaunchedEffect(form.saved) { if (form.saved) leave() }
    // New expense: straight to typing the amount. Editing: no focus, no keyboard; look first.
    val nameFocus = remember { FocusRequester() }
    // New expense: start with the name (Next goes to the amount).
    LaunchedEffect(Unit) { if (!viewModel.isEdit) nameFocus.requestFocus() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(if (viewModel.isEdit) R.string.edit_expense else R.string.add_expense)) },
                navigationIcon = {
                    IconButton(onClick = leave) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    TextButton(onClick = viewModel::save, enabled = !form.saving) {
                        Icon(Icons.Filled.Check, contentDescription = null)
                        Text(stringResource(R.string.save), Modifier.padding(start = 4.dp))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val draftRestored by viewModel.draftRestored.collectAsStateWithLifecycle()
            if (draftRestored) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.draft_restored),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = viewModel::discardDraft) { Text(stringResource(R.string.discard)) }
                }
            }
            // Name first: it says what the expense is, and "✨ Auto" picks the category from it.
            val nameError = form.showErrors && form.auto && form.categoryId == null && form.note.isBlank()
            OutlinedTextField(
                value = form.note,
                onValueChange = viewModel::setNote,
                label = { Text(stringResource(R.string.name_field)) },
                isError = nameError,
                supportingText = if (nameError) { { Text(stringResource(R.string.error_name_for_auto)) } } else null,
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onNext = { runCatching { amountFocus.requestFocus() } }),
                modifier = Modifier.fillMaxWidth().focusRequester(nameFocus),
            )
            val amountError = form.showErrors && form.amount == null
            if (amountLocked) {
                // Fiscal receipt: amount and items come from the tax office.
                Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.medium) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text(
                            form.amount?.let { dev.anton.finance.util.Money.format(it, currency) } ?: "—",
                            style = MaterialTheme.typography.headlineSmall,
                            modifier = Modifier.privateAmount(),
                        )
                        Text(
                            stringResource(R.string.amount_locked_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = form.amountText,
                    onValueChange = viewModel::setAmount,
                    label = { Text(stringResource(R.string.amount)) },
                    isError = amountError,
                    supportingText = if (amountError) {
                        { Text(stringResource(R.string.error_amount)) }
                    } else {
                        null
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                    textStyle = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.weight(1f).focusRequester(amountFocus),
                )
                SimpleDropdown(
                    label = stringResource(R.string.currency),
                    options = currencies.map { it.code to it.code },
                    selected = currency,
                    isError = false,
                    errorText = null,
                    onSelect = viewModel::setCurrency,
                    modifier = Modifier.width(120.dp),
                )
            }

            Column {
                Text(
                    stringResource(R.string.category),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (form.showErrors && form.categoryId == null && !form.auto) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                CategoryPicker(
                    categories = categories,
                    selectedId = form.categoryId,
                    onSelect = { viewModel.setCategory(it.id) },
                    onCreate = viewModel::createCategory,
                    onAuto = if (viewModel.isEdit) null else viewModel::setAuto,
                    autoSelected = form.auto,
                )
                if (form.auto) {
                    val guess by viewModel.autoGuess.collectAsStateWithLifecycle()
                    val guessed = guess?.let { id -> categories.firstOrNull { it.id == id } }
                    val parentOfGuess = guessed?.parentId?.let { pid -> categories.firstOrNull { it.id == pid } }
                    Text(
                        when {
                            guessed != null -> "✨ " + listOfNotNull(parentOfGuess?.name, guessed.name).joinToString(" › ")
                            form.note.isBlank() -> stringResource(R.string.auto_type_name)
                            else -> stringResource(R.string.auto_after_saving)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                categories.firstOrNull { it.id == form.categoryId }?.let { picked ->
                    val parent = picked.parentId?.let { pid -> categories.firstOrNull { it.id == pid } }
                    Text(
                        listOfNotNull(parent?.name, picked.name).joinToString(" › "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                if (form.showErrors && form.categoryId == null && !form.auto) {
                    Text(
                        stringResource(R.string.error_category),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            }

            if (accounts.isNotEmpty()) {
                val selectedAccount = form.accountId ?: accounts.firstOrNull { it.account.isDefault }?.account?.id
                Column {
                    Text(
                        stringResource(R.string.account),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(accounts.size) { i ->
                            val a = accounts[i].account
                            androidx.compose.material3.FilterChip(
                                selected = a.id == selectedAccount,
                                onClick = { viewModel.setAccount(a.id) },
                                label = { Text("${a.icon.orEmpty()} ${a.name}") },
                            )
                        }
                    }
                }
            }

            // The whole field opens the calendar, not only the icon.
            androidx.compose.foundation.layout.Box {
                OutlinedTextField(
                    value = Time.formatDay(form.date),
                    onValueChange = {},
                    readOnly = true,
                    label = { Text(stringResource(R.string.date)) },
                    trailingIcon = { Icon(Icons.Filled.DateRange, contentDescription = stringResource(R.string.pick_date)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                androidx.compose.foundation.layout.Box(
                    Modifier
                        .matchParentSize()
                        .padding(top = 8.dp)
                        .clip(MaterialTheme.shapes.extraSmall)
                        .clickable { showDatePicker = true },
                )
            }



        }
    }

    if (showDatePicker) {
        val today = Time.today()
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = Time.dateToDatePickerMillis(form.date),
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) =
                    !Time.datePickerMillisToDate(utcTimeMillis).isAfter(today)

                override fun isSelectableYear(year: Int) = year <= today.year
            },
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { viewModel.setDate(Time.datePickerMillisToDate(it)) }
                    showDatePicker = false
                }) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text(stringResource(R.string.cancel)) }
            },
        ) {
            DatePicker(state = pickerState)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> SimpleDropdown(
    label: String,
    options: List<Pair<T, String>>,
    selected: T?,
    isError: Boolean,
    errorText: String?,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }, modifier = modifier) {
        OutlinedTextField(
            value = options.firstOrNull { it.first == selected }?.second ?: "",
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            isError = isError,
            supportingText = if (isError && errorText != null) {
                { Text(errorText) }
            } else {
                null
            },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (value, text) ->
                DropdownMenuItem(
                    text = { Text(text) },
                    onClick = {
                        onSelect(value)
                        expanded = false
                    },
                )
            }
        }
    }
}
