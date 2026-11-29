package dev.anton.finance.recurring

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.filled.Close
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.anton.finance.R
import dev.anton.finance.accounts.AccountRepository
import dev.anton.finance.accounts.AccountWithBalance
import dev.anton.finance.data.CategoryRepository
import dev.anton.finance.data.ReceiptRepository
import dev.anton.finance.data.db.Frequency
import dev.anton.finance.data.db.RecurringEntity
import dev.anton.finance.ui.category.CategoryChoice
import dev.anton.finance.ui.category.CategoryIcon
import dev.anton.finance.ui.category.CategoryPicker
import dev.anton.finance.ui.category.toChoice
import dev.anton.finance.ui.privateAmount
import dev.anton.finance.util.Money
import dev.anton.finance.util.Time
import java.time.LocalDate
import dev.anton.finance.util.DraftStore
import dev.anton.finance.util.optLongOrNull
import dev.anton.finance.util.optStringOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class RecurringListViewModel(val repo: RecurringRepository, categories: CategoryRepository) : ViewModel() {
    fun delete(ids: Set<Long>) = viewModelScope.launch { repo.delete(ids) }

    val items: StateFlow<List<RecurringEntity>> = repo.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val categories: StateFlow<List<CategoryChoice>> = categories.observeAllForSettings().map { l -> l.map { it.toChoice() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
}

@Composable
fun scheduleText(r: RecurringEntity): String = when (r.frequency) {
    Frequency.MONTHLY -> pluralStringResource(R.plurals.every_months, r.interval, r.interval)
    Frequency.WEEKLY -> pluralStringResource(R.plurals.every_weeks, r.interval, r.interval)
    Frequency.YEARLY -> pluralStringResource(R.plurals.every_years, r.interval, r.interval)
    Frequency.EVERY_N_DAYS -> pluralStringResource(R.plurals.every_days, r.interval, r.interval)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecurringListScreen(viewModel: RecurringListViewModel, onBack: (() -> Unit)?, onEdit: (Long?) -> Unit) {
    val items by viewModel.items.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    var selected by remember { mutableStateOf(setOf<Long>()) }
    var confirm by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(enabled = selected.isNotEmpty()) { selected = emptySet() }
    Scaffold(
        topBar = {
            if (selected.isNotEmpty()) {
                TopAppBar(
                    title = { Text(pluralStringResource(R.plurals.selected_count, selected.size, selected.size)) },
                    navigationIcon = {
                        IconButton(onClick = { selected = emptySet() }) {
                            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.cancel))
                        }
                    },
                    actions = {
                        IconButton(onClick = { confirm = true }) {
                            Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.delete))
                        }
                    },
                )
            } else {
                TopAppBar(
                    title = { Text(stringResource(R.string.recurring)) },
                    navigationIcon = {
                        if (onBack != null) {
                            IconButton(onClick = onBack) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                            }
                        }
                    },
                actions = { dev.anton.finance.ui.PrivacyButton() },
                )
            }
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { onEdit(null) },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text(stringResource(R.string.add_recurring)) },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(bottom = 96.dp)) {
            item {
                Text(
                    stringResource(R.string.recurring_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
            items(items, key = { it.id }) { r ->
                val c = categories.firstOrNull { it.id == r.categoryId }
                val tint = c?.color?.let { Color(it.toInt()) } ?: MaterialTheme.colorScheme.outline
                androidx.compose.material3.Surface(
                    color = if (r.id in selected) MaterialTheme.colorScheme.primaryContainer
                    else androidx.compose.ui.graphics.lerp(MaterialTheme.colorScheme.surfaceContainer, tint, 0.12f),
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .combinedClickable(
                            onClick = {
                                if (selected.isEmpty()) onEdit(r.id)
                                else selected = if (r.id in selected) selected - r.id else selected + r.id
                            },
                            onLongClick = { selected = selected + r.id },
                        )
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CategoryIcon(c?.icon, c?.color, size = 44.dp)
                    Column(Modifier.weight(1f).padding(start = 16.dp)) {
                        Text(r.name.ifEmpty { c?.name.orEmpty() })
                        val next = viewModel.repo.nextDate(r)
                        Text(
                            listOfNotNull(
                                scheduleText(r),
                                if (!r.paused) next?.let { stringResource(R.string.next_on, Time.formatDay(it)) } else null,
                                if (r.paused) stringResource(R.string.paused) else null,
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        Money.format(r.amount, r.currency),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                        modifier = Modifier.privateAmount(),
                    )
                }
                }
            }
        }
    }

    if (confirm) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(pluralStringResource(R.plurals.delete_recurring_title, selected.size, selected.size)) },
            text = { Text(stringResource(R.string.delete_recurring_text)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.delete(selected)
                    selected = emptySet()
                    confirm = false
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

data class RecurringForm(
    val id: Long = 0,
    val name: String = "",
    val amountText: String = "",
    val currency: String = "RSD",
    val categoryId: Long? = null,
    val accountId: Long? = null,
    val frequency: Frequency = Frequency.MONTHLY,
    val intervalText: String = "1",
    val start: LocalDate = Time.today(),
    val end: LocalDate? = null,
    val paused: Boolean = false,
    val lastCreatedDate: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val loaded: Boolean = false,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("amountText", amountText).put("currency", currency)
        .put("categoryId", categoryId ?: JSONObject.NULL).put("accountId", accountId ?: JSONObject.NULL)
        .put("frequency", frequency.name).put("intervalText", intervalText).put("start", start.toString())
        .put("end", end?.toString() ?: JSONObject.NULL).put("paused", paused)
        .put("lastCreatedDate", lastCreatedDate ?: JSONObject.NULL).put("createdAt", createdAt)

    companion object {
        fun fromJson(j: JSONObject) = RecurringForm(
            id = j.optLong("id"),
            name = j.optString("name"),
            amountText = j.optString("amountText"),
            currency = j.optString("currency", "RSD"),
            categoryId = j.optLongOrNull("categoryId"),
            accountId = j.optLongOrNull("accountId"),
            frequency = runCatching { Frequency.valueOf(j.optString("frequency")) }.getOrDefault(Frequency.MONTHLY),
            intervalText = j.optString("intervalText", "1"),
            start = runCatching { LocalDate.parse(j.optString("start")) }.getOrDefault(Time.today()),
            end = j.optStringOrNull("end")?.let(LocalDate::parse),
            paused = j.optBoolean("paused"),
            lastCreatedDate = j.optStringOrNull("lastCreatedDate"),
            createdAt = j.optLong("createdAt", System.currentTimeMillis()),
            loaded = true,
        )
    }
}

class RecurringEditViewModel(
    private val repo: RecurringRepository,
    categories: CategoryRepository,
    accounts: AccountRepository,
    receipts: ReceiptRepository,
    private val drafts: DraftStore,
    savedState: SavedStateHandle,
) : ViewModel() {
    private val id: Long? = savedState.get<Long>("id")?.takeIf { it > 0 }
    private val fromReceipt: Long? = savedState.get<Long>("fromReceipt")?.takeIf { it > 0 }
    private val draftKey = when {
        id != null -> "recurring:$id"
        fromReceipt != null -> "recurring:fromReceipt:$fromReceipt"
        else -> "recurring:new"
    }
    val isNew: Boolean = id == null
    val form = MutableStateFlow(RecurringForm(loaded = false))
    val showErrors = MutableStateFlow(false)
    /** A draft from an earlier visit was restored. */
    val draftRestored = MutableStateFlow(false)
    private var saved = false

    val categories: StateFlow<List<CategoryChoice>> = categories.observeByUsage().map { l -> l.map { it.toChoice() } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val accounts: StateFlow<List<AccountWithBalance>> = accounts.observeAccounts().map { l -> l.filter { !it.account.archived } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val currencies: StateFlow<List<String>> = receipts.observeCurrencies().map { l -> l.map { it.code } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    init {
        viewModelScope.launch {
            val draft = drafts.get(draftKey)?.let { runCatching { RecurringForm.fromJson(it) }.getOrNull() }
            form.value = when {
                draft != null -> draft.also { draftRestored.value = true }
                id != null -> repo.observeAll().first().firstOrNull { it.id == id }?.let { r ->
                    RecurringForm(
                        r.id, r.name, Money.toInput(r.amount), r.currency, r.categoryId, r.accountId, r.frequency,
                        r.interval.toString(), LocalDate.parse(r.startDate), r.endDate?.let(LocalDate::parse), r.paused,
                        r.lastCreatedDate, r.createdAt, loaded = true,
                    )
                } ?: RecurringForm(loaded = true)
                fromReceipt != null -> repo.fromReceipt(fromReceipt)?.let { r ->
                    RecurringForm(
                        0, r.name, Money.toInput(r.amount), r.currency, r.categoryId.takeIf { it > 0 }, r.accountId,
                        r.frequency, "1", LocalDate.parse(r.startDate), null, false, r.lastCreatedDate, r.createdAt, loaded = true,
                    )
                } ?: RecurringForm(loaded = true)
                else -> RecurringForm(
                    currency = receipts.observeCurrencies().first().firstOrNull { it.isDefault }?.code ?: "RSD",
                    loaded = true,
                )
            }
        }
    }

    fun update(f: RecurringForm) {
        form.value = f
        if (f.loaded) drafts.put(draftKey, f.toJson())
    }

    fun discardDraft() {
        drafts.clear(draftKey)
        draftRestored.value = false
        form.value = RecurringForm(loaded = false)
        // reload original
        viewModelScope.launch {
            form.value = id?.let { i ->
                repo.observeAll().first().firstOrNull { it.id == i }?.let { r ->
                    RecurringForm(
                        r.id, r.name, Money.toInput(r.amount), r.currency, r.categoryId, r.accountId, r.frequency,
                        r.interval.toString(), LocalDate.parse(r.startDate), r.endDate?.let(LocalDate::parse), r.paused,
                        r.lastCreatedDate, r.createdAt, loaded = true,
                    )
                }
            } ?: RecurringForm(loaded = true)
        }
    }

    fun nextDate(f: RecurringForm): LocalDate? {
        val today = Time.today()
        // Not created yet: a past start date is caught up on save, so the next one is after today.
        val after = f.lastCreatedDate?.let(LocalDate::parse)
            ?: if (f.start.isBefore(today)) today else f.start.minusDays(1)
        return Schedule.next(f.start, f.frequency, f.intervalText.toIntOrNull() ?: 1, after, f.end)
    }

    fun canSave(f: RecurringForm) =
        (Money.parse(f.amountText) ?: 0) > 0 && f.categoryId != null && (f.intervalText.toIntOrNull() ?: 0) >= 1

    fun save(onDone: () -> Unit) {
        val f = form.value
        if (!canSave(f)) {
            showErrors.value = true
            return
        }
        viewModelScope.launch {
            persist(f)
            onDone()
        }
    }

    /**
     * Back arrow / back gesture: an existing, valid recurring expense is saved (like a notes app);
     * anything else stays as a draft and comes back next time.
     */
    fun onLeave(onDone: () -> Unit) {
        val f = form.value
        if (!isNew && f.loaded && canSave(f) && !saved) {
            viewModelScope.launch {
                persist(f)
                onDone()
            }
        } else {
            onDone()
        }
    }

    private suspend fun persist(f: RecurringForm) {
        val newId = repo.save(
            RecurringEntity(
                id = f.id,
                name = f.name.trim(),
                amount = Money.parse(f.amountText)!!,
                currency = f.currency,
                categoryId = f.categoryId!!,
                accountId = f.accountId,
                frequency = f.frequency,
                interval = f.intervalText.toInt(),
                startDate = f.start.toString(),
                endDate = f.end?.toString(),
                paused = f.paused,
                // Changing the schedule never re-creates what was already created.
                lastCreatedDate = f.lastCreatedDate,
                createdAt = f.createdAt,
            ),
        )
        // The receipt it was made from is its first payment.
        if (fromReceipt != null) repo.linkReceipt(fromReceipt, newId)
        drafts.clear(draftKey)
        saved = true
    }

    fun delete(onDone: () -> Unit) = viewModelScope.launch {
        if (id != null) repo.delete(id)
        drafts.clear(draftKey)
        saved = true
        onDone()
    }
}

/** A titled block of the form. */
@Composable
fun FormCard(title: String?, isError: Boolean = false, content: @Composable () -> Unit) {
    androidx.compose.material3.Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            title?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                )
            }
            content()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecurringEditScreen(viewModel: RecurringEditViewModel, onBack: () -> Unit) {
    val f by viewModel.form.collectAsStateWithLifecycle()
    val categories by viewModel.categories.collectAsStateWithLifecycle()
    val accounts by viewModel.accounts.collectAsStateWithLifecycle()
    val currencies by viewModel.currencies.collectAsStateWithLifecycle()
    val showErrors by viewModel.showErrors.collectAsStateWithLifecycle()
    val draftRestored by viewModel.draftRestored.collectAsStateWithLifecycle()
    var picking by remember { mutableStateOf<String?>(null) } // "start" | "end"
    val amountMissing = (Money.parse(f.amountText) ?: 0) <= 0
    val categoryMissing = f.categoryId == null
    val leave = { viewModel.onLeave(onBack) }
    androidx.activity.compose.BackHandler { leave() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(if (viewModel.isNew) R.string.add_recurring else R.string.edit_recurring)) },
                navigationIcon = {
                    IconButton(onClick = leave) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    if (!viewModel.isNew) {
                        IconButton(onClick = { viewModel.delete(onBack) }) {
                            Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.delete))
                        }
                    }
                    // Save always visible: no scrolling down to find it.
                    TextButton(onClick = { viewModel.save(onBack) }) {
                        Icon(Icons.Filled.Check, contentDescription = null)
                        Text(stringResource(R.string.save), Modifier.padding(start = 4.dp))
                    }
                },
            )
        },
    ) { padding ->
        if (!f.loaded) return@Scaffold
        Column(
            Modifier.padding(padding).fillMaxSize().imePadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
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
            if (showErrors && (amountMissing || categoryMissing)) {
                val missing = listOfNotNull(
                    if (amountMissing) stringResource(R.string.amount) else null,
                    if (categoryMissing) stringResource(R.string.category) else null,
                ).joinToString(", ")
                Text(stringResource(R.string.error_required, missing), color = MaterialTheme.colorScheme.error)
            }

            FormCard(null) {
                OutlinedTextField(
                    value = f.name,
                    onValueChange = { viewModel.update(f.copy(name = it)) },
                    label = { Text(stringResource(R.string.recurring_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = f.amountText,
                    onValueChange = { viewModel.update(f.copy(amountText = it)) },
                    label = { Text(stringResource(R.string.amount)) },
                    suffix = { Text(f.currency) },
                    isError = showErrors && amountMissing,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    textStyle = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(currencies) { c -> FilterChip(f.currency == c, { viewModel.update(f.copy(currency = c)) }, { Text(c) }) }
                }
            }

            FormCard(stringResource(R.string.category), isError = showErrors && categoryMissing) {
                CategoryPicker(
                    categories, f.categoryId, { viewModel.update(f.copy(categoryId = it.id)) },
                    onCreate = dev.anton.finance.ui.category.rememberCategoryCreator { viewModel.update(f.copy(categoryId = it.id)) },
                )
                // A picked subcategory is not visible on the top-level grid, so name it.
                categories.firstOrNull { it.id == f.categoryId && it.parentId != null }?.let { picked ->
                    val parent = categories.firstOrNull { it.id == picked.parentId }
                    Text("${parent?.name.orEmpty()} › ${picked.icon.orEmpty()} ${picked.name}", color = MaterialTheme.colorScheme.primary)
                }
            }

            if (accounts.isNotEmpty()) {
                FormCard(stringResource(R.string.account)) {
                    val selected = f.accountId ?: accounts.firstOrNull { it.account.isDefault }?.account?.id
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(accounts) { a ->
                            FilterChip(a.account.id == selected, { viewModel.update(f.copy(accountId = a.account.id)) }, {
                                Text("${a.account.icon.orEmpty()} ${a.account.name}")
                            })
                        }
                    }
                }
            }

            FormCard(stringResource(R.string.repeat)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.every))
                    OutlinedTextField(
                        value = f.intervalText,
                        onValueChange = { viewModel.update(f.copy(intervalText = it.filter(Char::isDigit).take(3))) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.width(64.dp),
                    )
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(Frequency.entries) { fr ->
                        FilterChip(f.frequency == fr, { viewModel.update(f.copy(frequency = fr)) }, {
                            Text(
                                stringResource(
                                    when (fr) {
                                        Frequency.MONTHLY -> R.string.freq_months
                                        Frequency.WEEKLY -> R.string.freq_weeks
                                        Frequency.YEARLY -> R.string.freq_years
                                        Frequency.EVERY_N_DAYS -> R.string.freq_days
                                    },
                                ),
                            )
                        })
                    }
                }
                DateRow(stringResource(R.string.first_payment), Time.formatDay(f.start)) { picking = "start" }
                DateRow(stringResource(R.string.end_date), f.end?.let(Time::formatDay) ?: stringResource(R.string.no_end)) { picking = "end" }
                if (f.end != null) {
                    TextButton(onClick = { viewModel.update(f.copy(end = null)) }) { Text(stringResource(R.string.no_end)) }
                }
                if (f.start.isBefore(Time.today()) && f.lastCreatedDate == null) {
                    Text(
                        stringResource(R.string.past_start_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!viewModel.isNew) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.pause), Modifier.weight(1f))
                        Switch(checked = f.paused, onCheckedChange = { viewModel.update(f.copy(paused = it)) })
                    }
                }
                viewModel.nextDate(f)?.takeIf { !f.paused }?.let {
                    Text(
                        stringResource(R.string.next_payment, Time.formatDay(it)),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            androidx.compose.foundation.layout.Spacer(Modifier.padding(bottom = 24.dp))
        }
    }

    picking?.let { which ->
        val state = rememberDatePickerState(
            initialSelectedDateMillis = Time.dateToDatePickerMillis(if (which == "start") f.start else f.end ?: f.start),
        )
        DatePickerDialog(
            onDismissRequest = { picking = null },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { ms ->
                        val d = Time.datePickerMillisToDate(ms)
                        viewModel.update(if (which == "start") f.copy(start = d) else f.copy(end = d))
                    }
                    picking = null
                }) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { picking = null }) { Text(stringResource(R.string.cancel)) } },
        ) { DatePicker(state = state) }
    }
}

@Composable
private fun DateRow(label: String, value: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f))
        Text(value, color = MaterialTheme.colorScheme.primary)
    }
}
