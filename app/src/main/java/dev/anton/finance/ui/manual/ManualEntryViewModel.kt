package dev.anton.finance.ui.manual

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.anton.finance.data.ReceiptRepository
import dev.anton.finance.accounts.AccountRepository
import dev.anton.finance.accounts.AccountWithBalance
import dev.anton.finance.data.CategoryRepository
import dev.anton.finance.util.DraftStore
import dev.anton.finance.util.optLongOrNull
import dev.anton.finance.util.optStringOrNull
import org.json.JSONObject
import dev.anton.finance.wallet.WalletRepository
import dev.anton.finance.ui.category.CategoryChoice
import dev.anton.finance.ui.category.toChoice
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import dev.anton.finance.data.db.AutoItem
import dev.anton.finance.data.db.CategorySource
import dev.anton.finance.data.db.CurrencyEntity
import dev.anton.finance.data.db.ReceiptSource
import dev.anton.finance.fiscal.ItemNames
import dev.anton.finance.util.Money
import dev.anton.finance.util.Time
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.distinctUntilChanged

data class ManualEntryForm(
    val amountText: String = "",
    val categoryId: Long? = null,
    /** "✨ Auto": GdePare picks the category from the name (default for a new expense). */
    val auto: Boolean = false,
    /** Null = use the default currency. */
    val currency: String? = null,
    /** Null = the default account. */
    val accountId: Long? = null,
    val date: LocalDate = Time.today(),
    /** Exact time when the expense comes from a card payment (null: chosen date + current time). */
    val exactTime: Long? = null,
    val note: String = "",
    val saving: Boolean = false,
    val saved: Boolean = false,
    val showErrors: Boolean = false,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("amountText", amountText).put("categoryId", categoryId ?: JSONObject.NULL).put("auto", auto)
        .put("currency", currency ?: JSONObject.NULL).put("accountId", accountId ?: JSONObject.NULL)
        .put("date", date.toString()).put("exactTime", exactTime ?: JSONObject.NULL).put("note", note)

    companion object {
        fun fromJson(j: JSONObject) = ManualEntryForm(
            amountText = j.optString("amountText"),
            categoryId = j.optLongOrNull("categoryId"),
            auto = j.optBoolean("auto", false),
            currency = j.optStringOrNull("currency"),
            accountId = j.optLongOrNull("accountId"),
            date = runCatching { LocalDate.parse(j.optString("date")) }.getOrDefault(Time.today()),
            exactTime = j.optLongOrNull("exactTime"),
            note = j.optString("note"),
        )
    }

    val amount: Long? get() = Money.parse(amountText)?.takeIf { it > 0 }
    val canSave: Boolean get() = amount != null && (categoryId != null || (auto && note.isNotBlank())) && !saving
}

/** The edited expense as it was: what "✨ Auto" needs to know about it. */
data class EditedItem(
    val note: String,
    /** A photo of a receipt: names from it may go to the shared catalog, so a typed name must not become one. */
    val fromPhoto: Boolean,
    val name: String?,
    val normalizedName: String?,
    /** The category GdePare chose itself; null if I chose it or there is none. */
    val autoCategoryId: Long?,
)

class ManualEntryViewModel(
    private val repository: ReceiptRepository,
    private val categoryRepository: CategoryRepository,
    private val wallet: WalletRepository,
    accountRepository: AccountRepository,
    /** Card payment this expense is created from, or null. */
    private val paymentId: Long?,
    private val drafts: DraftStore,
    /** Existing expense being edited, or null for a new one. */
    private val editId: Long? = null,
    private val ocrRepository: dev.anton.finance.ocr.OcrRepository? = null,
    /** After saving an Auto expense the offline guess couldn't place: automatic categorisation (AI). */
    private val categorizeLater: () -> Unit = {},
) : ViewModel() {
    private val draftKey = when {
        editId != null -> "edit:$editId"
        paymentId != null -> "manual:payment:$paymentId"
        else -> "manual:new"
    }
    val isEdit: Boolean = editId != null

    /** Editing a fiscal receipt: amount and items come from the tax office, only date/note/account change. */
    val amountLocked = MutableStateFlow(false)

    /** Time of day of the edited expense, kept when only the date changes. */
    private var editTime: java.time.LocalTime? = null
    val draftRestored = MutableStateFlow(false)

    /** Every edit is written to the draft, so leaving the screen loses nothing. */
    private fun change(block: (ManualEntryForm) -> ManualEntryForm) {
        _form.update(block)
        drafts.put(draftKey, _form.value.toJson())
    }

    fun discardDraft() {
        drafts.clear(draftKey)
        draftRestored.value = false
        _form.value = ManualEntryForm(auto = editId == null)
    }

    /** Most used first: the order of the icon grid. */
    val categories: StateFlow<List<CategoryChoice>> = categoryRepository.observeByUsage()
        .map { list -> list.map { it.toChoice() } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val currencies: StateFlow<List<CurrencyEntity>> = repository.observeCurrencies()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val accounts: StateFlow<List<AccountWithBalance>> = accountRepository.observeAccounts()
        .map { l -> l.filter { !it.account.archived } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun setAccount(id: Long) = change { it.copy(accountId = id) }

    private val _form = MutableStateFlow(ManualEntryForm(auto = editId == null))
    val form: StateFlow<ManualEntryForm> = _form.asStateFlow()

    fun setAmount(text: String) = change { it.copy(amountText = text) }
    fun setCurrency(code: String) = change { it.copy(currency = code) }
    fun setCategory(id: Long) = change { it.copy(categoryId = id, auto = false) }

    fun setAuto() = change { it.copy(auto = true, categoryId = null) }

    /** What Auto would choose for the name typed so far (shown under the grid); null = decided after saving. */
    private val edited = MutableStateFlow<EditedItem?>(null)
    private val _autoGuess = MutableStateFlow<Long?>(null)
    val autoGuess: StateFlow<Long?> = _autoGuess.asStateFlow()

    init {
        viewModelScope.launch {
            _form.map { it.note }.distinctUntilChanged().combine(edited) { name, item -> name to item }.collect { (name, item) ->
                _autoGuess.value = guess(name, item)
            }
        }
    }

    private suspend fun guess(note: String, item: EditedItem?): Long? {
        // A product read off a photo: its own name says more than the note (usually the shop).
        item?.takeIf { it.fromPhoto && it.normalizedName != null }?.name?.let { n ->
            categoryRepository.guessByName(n)?.let { return it }
        }
        return categoryRepository.guessByName(note)
            // Same name: what was found before (catalog, AI) still holds.
            ?: item?.autoCategoryId?.takeIf { note.trim() == item.note.trim() }
    }

    /** "+" in the category grid: create the category (or subcategory) and pick it at once. */
    fun createCategory(name: String, parentId: Long?, icon: String?, color: Long?) {
        viewModelScope.launch { setCategory(categoryRepository.add(name, parentId, icon, color)) }
    }
    fun setDate(date: LocalDate) = change {
        it.copy(date = date, exactTime = editTime?.let { t -> Time.toEpochMillis(date, t) })
    }

    init {
        drafts.get(draftKey)?.let { j ->
            runCatching { ManualEntryForm.fromJson(j) }.getOrNull()?.let {
                _form.value = it
                draftRestored.value = true
            }
        }
        if (editId != null) {
            viewModelScope.launch {
                val (r, items) = repository.loadForEdit(editId) ?: return@launch
                val at = r.issuedAt ?: r.createdAt
                editTime = java.time.Instant.ofEpochMilli(at).atZone(Time.ZONE).toLocalTime()
                // Locked only when the data came from the tax office (or several items).
                val fiscal = r.status == dev.anton.finance.data.db.ReceiptStatus.FETCHED || items.size > 1
                amountLocked.value = fiscal
                val item = items.singleOrNull()
                val automatic = item?.categorySource == CategorySource.AUTO
                edited.value = EditedItem(
                    note = r.note.orEmpty(),
                    fromPhoto = r.source == ReceiptSource.CAMERA || r.source == ReceiptSource.GALLERY,
                    name = item?.name,
                    normalizedName = item?.normalizedName,
                    autoCategoryId = item?.categoryId.takeIf { automatic },
                )
                if (!draftRestored.value) {
                    // Receipt without QR: start from what was recognised on the photo.
                    val ocr = if (r.totalAmount == null) ocrRepository?.latest(editId) else null
                    val ocrAt = ocr?.date
                    val shop = ocr?.shop
                    val guessed = shop?.let { dev.anton.finance.wallet.MerchantCategories.guessName(it) }
                        ?.let { name -> categories.value.firstOrNull { it.name == name }?.id }
                    val category = if (automatic) null else item?.categoryId ?: guessed
                    _form.value = ManualEntryForm(
                        auto = category == null,
                        amountText = (r.totalAmount ?: ocr?.total)?.let(Money::toInput).orEmpty(),
                        categoryId = category,
                        currency = ocr?.currency ?: r.currency,
                        accountId = r.accountId,
                        date = Time.localDate(ocrAt ?: at),
                        exactTime = if (ocrAt != null) null else at,
                        note = r.note ?: shop.orEmpty(),
                    )
                }
            }
        }
        if (paymentId != null && !draftRestored.value) {
            viewModelScope.launch {
                val p = wallet.payment(paymentId) ?: return@launch
                val currency = p.currency
                if (currency != null) repository.addCurrency(currency) // no-op if already in the list
                _form.update {
                    it.copy(
                        amountText = p.amount?.let(Money::toInput).orEmpty(),
                        currency = currency,
                        date = Time.localDate(p.postedAt),
                        exactTime = p.postedAt,
                        note = p.merchant.orEmpty(),
                        accountId = accountRepository.accountForCard(p.card),
                    )
                }
            }
        }
    }
    fun setNote(text: String) = change { it.copy(note = text) }

    fun defaultCurrency(): String = currencies.value.firstOrNull { it.isDefault }?.code ?: "RSD"

    fun save() {
        if (editId != null) return saveEdit()
        val f = _form.value
        val amount = f.amount
        val category = categories.value.firstOrNull { it.id == f.categoryId }
        if (amount == null || (category == null && !(f.auto && f.note.isNotBlank())) || f.saving) {
            _form.update { it.copy(showErrors = true) }
            return
        }
        _form.update { it.copy(saving = true) }
        viewModelScope.launch {
            // Date chosen by the user + current time of day, so entries within a day keep their order.
            val occurredAt = f.exactTime ?: Time.toEpochMillis(f.date, Time.nowTime())
            val guessed = if (f.auto) categoryRepository.guessByName(f.note) else null
            val receiptId = repository.addManualExpense(
                amount = amount,
                currency = f.currency ?: defaultCurrency(),
                categoryId = if (f.auto) guessed else category?.id,
                categoryName = category?.name,
                auto = f.auto,
                occurredAt = occurredAt,
                note = f.note.trim().ifEmpty { null },
                accountId = f.accountId ?: accounts.value.firstOrNull { it.account.isDefault }?.account?.id,
            )
            if (paymentId != null) wallet.linkToReceipt(paymentId, receiptId) else wallet.matchAll()
            if (f.auto && guessed == null) categorizeLater()
            drafts.clear(draftKey)
            _form.update { it.copy(saving = false, saved = true) }
        }
    }

    private fun saveEdit() {
        val f = _form.value
        val locked = amountLocked.value
        val amount = f.amount
        if (f.saving) return
        if (!locked && (amount == null || (f.categoryId == null && !f.auto))) {
            _form.update { it.copy(showErrors = true) }
            return
        }
        _form.update { it.copy(saving = true) }
        viewModelScope.launch {
            val auto = f.auto && !locked
            val item = edited.value
            val guessed = if (auto) guess(f.note, item) else null
            val sameName = item != null && f.note.trim() == item.note.trim()
            val keepName = item?.normalizedName != null && (item.fromPhoto || sameName)
            if (auto && guessed == null && !keepName && (f.note.isBlank() || item?.fromPhoto == true)) {
                // Nothing to go by later either: ask for a category.
                _form.update { it.copy(saving = false, auto = false, showErrors = true) }
                return@launch
            }
            repository.updateExpense(
                id = editId!!,
                at = f.exactTime ?: Time.toEpochMillis(f.date, Time.nowTime()),
                note = f.note.trim().ifEmpty { null },
                accountId = f.accountId,
                amount = if (locked) null else amount,
                currency = if (locked) null else f.currency ?: defaultCurrency(),
                categoryId = if (locked) null else if (auto) guessed else f.categoryId,
                auto = if (!auto) null else AutoItem(
                    normalizedName = when {
                        keepName || item?.fromPhoto == true -> item?.normalizedName
                        else -> f.note.trim().ifEmpty { null }?.let { ItemNames.normalize(it) }
                    },
                    name = f.note.trim().ifEmpty { null }.takeIf { !keepName && item?.fromPhoto != true },
                ),
            )
            if (auto && guessed == null) categorizeLater()
            drafts.clear(draftKey)
            _form.update { it.copy(saving = false, saved = true) }
        }
    }
}
