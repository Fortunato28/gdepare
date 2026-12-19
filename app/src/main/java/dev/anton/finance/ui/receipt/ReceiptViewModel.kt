package dev.anton.finance.ui.receipt

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.anton.finance.data.CaptureRepository
import dev.anton.finance.accounts.AccountRepository
import dev.anton.finance.accounts.AccountWithBalance
import dev.anton.finance.data.CategoryRepository
import dev.anton.finance.data.ReceiptRepository
import dev.anton.finance.rates.RatesRepository
import dev.anton.finance.util.Money
import dev.anton.finance.util.Time
import java.time.LocalDate
import dev.anton.finance.ui.category.CategoryChoice
import dev.anton.finance.ui.category.toChoice
import kotlinx.coroutines.flow.map
import dev.anton.finance.data.db.ItemWithCategory
import dev.anton.finance.data.db.RawReceiptEntity
import dev.anton.finance.data.db.ReceiptEntity
import dev.anton.finance.data.db.ReceiptPhotoEntity
import dev.anton.finance.data.db.StoreInfo
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class ReceiptUiState(
    val loading: Boolean = true,
    val receipt: ReceiptEntity? = null,
    val photos: List<ReceiptPhotoEntity> = emptyList(),
    val raw: List<RawReceiptEntity> = emptyList(),
    val items: List<ItemWithCategory> = emptyList(),
    val store: StoreInfo? = null,
)

class ReceiptViewModel(
    private val repository: CaptureRepository,
    private val receipts: ReceiptRepository,
    private val categoryRepository: CategoryRepository,
    ratesRepository: RatesRepository,
    private val accountRepository: AccountRepository,
    savedState: SavedStateHandle,
    ocrRepository: dev.anton.finance.ocr.OcrRepository? = null,
) : ViewModel() {
    val ocr: StateFlow<dev.anton.finance.data.db.OcrResultEntity?> =
        (ocrRepository?.observeLatest(checkNotNull(savedState.get<Long>("id"))) ?: kotlinx.coroutines.flow.flowOf(null))
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val accounts: StateFlow<List<AccountWithBalance>> = accountRepository.observeAccounts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun setAccount(accountId: Long) = viewModelScope.launch {
        accountRepository.setReceiptAccount(checkNotNull(receiptIdArg), accountId)
    }

    /** Total in the main currency at the rate of the purchase day, with the date of the rate used. */
    val converted: StateFlow<List<Pair<String, LocalDate>>> = combine(
        receipts.observeCurrencies(),
        ratesRepository.observeConverter(),
        repository.observeReceipt(checkNotNull(savedState.get<Long>("id"))),
    ) { currencies, converter, receipt ->
        val total = receipt?.totalAmount ?: return@combine emptyList()
        val date = Time.localDate(receipt.issuedAt ?: receipt.createdAt)
        currencies.filter { (it.isMain || it.isShown) && it.code != receipt.currency }.mapNotNull { c ->
            val value = converter.convert(total, receipt.currency, c.code, date) ?: return@mapNotNull null
            Money.format(value, c.code) to (converter.rateDate(date, receipt.currency, c.code) ?: date)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val categories: StateFlow<List<CategoryChoice>> = categoryRepository.observeByUsage()
        .map { list -> list.map { it.toChoice() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun setItemCategory(itemId: Long, categoryId: Long) =
        viewModelScope.launch { categoryRepository.setItemCategory(itemId, categoryId) }

    fun setNotMine(itemId: Long, notMine: Boolean) =
        viewModelScope.launch { categoryRepository.setNotMine(itemId, notMine) }

    /** After "Auto": a short message if nothing could be decided. */
    val autoMessage = kotlinx.coroutines.flow.MutableStateFlow<Boolean?>(null)

    fun setItemAuto(itemId: Long) = viewModelScope.launch {
        autoMessage.value = categoryRepository.setItemAuto(itemId)
    }

    private val receiptIdArg: Long? = savedState.get<Long>("id")
    val receiptId: Long = checkNotNull(receiptIdArg)
    val photoStore = repository.photoStore

    val state: StateFlow<ReceiptUiState> = combine(
        repository.observeReceipt(receiptId),
        repository.observePhotos(receiptId),
        repository.observeRaw(receiptId),
        repository.observeItems(receiptId),
        repository.observeStoreInfo(receiptId),
    ) { receipt, photos, raw, items, store -> ReceiptUiState(false, receipt, photos, raw, items, store) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ReceiptUiState())

    /** "Looks right": the recognised receipt becomes a normal one. */
    fun confirmRecognized() = viewModelScope.launch { receipts.confirmRecognized(receiptId) }

    fun retryDownload() = viewModelScope.launch { repository.retryDownload(receiptId) }
    fun moveToTrash() = viewModelScope.launch { receipts.moveToTrash(receiptId) }
    fun restore() = viewModelScope.launch { receipts.restore(receiptId) }
}
