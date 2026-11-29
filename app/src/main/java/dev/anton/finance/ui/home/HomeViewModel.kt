package dev.anton.finance.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.anton.finance.accounts.AccountRepository
import dev.anton.finance.accounts.AccountWithBalance
import dev.anton.finance.data.CategoryRepository
import dev.anton.finance.data.ReceiptRepository
import dev.anton.finance.rates.CurrencyConverter
import dev.anton.finance.rates.RatesRepository
import dev.anton.finance.wallet.WalletRepository
import dev.anton.finance.util.Time
import java.time.YearMonth
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HomeUiState(
    val loading: Boolean = true,
    val currentMonth: YearMonth = YearMonth.from(Time.today()),
    val currentMonthTotals: Totals = emptyMap(),
    val defaultCurrency: String = "RSD",
    val sections: List<MonthSection> = emptyList(),
    val uncategorizedCount: Int = 0,
    val unmatchedPayments: Int = 0,
    val mainCurrency: String = "RSD",
    /** Other currencies the user wants to see converted amounts in (may be empty). */
    val secondaryCurrencies: List<String> = emptyList(),
    val currentMonthConverted: Converted? = null,
    val currentMonthSecondary: List<Converted> = emptyList(),
    val converter: CurrencyConverter = CurrencyConverter.EMPTY,
    val accounts: List<AccountWithBalance> = emptyList(),
)

class HomeViewModel(
    private val repository: ReceiptRepository,
    categoryRepository: CategoryRepository,
    ratesRepository: RatesRepository,
    walletRepository: WalletRepository,
    accountRepository: AccountRepository,
) : ViewModel() {
    private val base: kotlinx.coroutines.flow.Flow<HomeUiState> = combine(
        repository.observeReceiptList(),
        repository.observeCurrencies(),
        categoryRepository.observeUncategorizedCount(),
        ratesRepository.observeConverter(),
        walletRepository.observeUnmatchedCount(),
    ) { rows, currencies, uncategorized, converter, unmatched ->
            val main = currencies.firstOrNull { it.isMain }?.code ?: "RSD"
            val secondary = currencies.filter { it.isShown && !it.isMain }.map { it.code }
            val monthRows = rows.filter { YearMonth.from(Time.localDate(it.occurredAt)) == YearMonth.from(Time.today()) }
            val sections = buildSections(rows, main, converter)
            val currentMonth = YearMonth.from(Time.today())
            HomeUiState(
                loading = false,
                currentMonth = currentMonth,
                currentMonthTotals = sections.firstOrNull { it.month == currentMonth }?.totals.orEmpty(),
                defaultCurrency = currencies.firstOrNull { it.isDefault }?.code ?: "RSD",
                sections = sections,
                uncategorizedCount = uncategorized,
                unmatchedPayments = unmatched,
                mainCurrency = main,
                secondaryCurrencies = secondary,
                currentMonthSecondary = secondary.map { totalIn(monthRows, it, converter) },
                currentMonthConverted = sections.firstOrNull { it.month == currentMonth }?.converted,
                converter = converter,
            )
        }


    val state: StateFlow<HomeUiState> = combine(base, accountRepository.observeAccounts()) { s, accounts ->
        s.copy(accounts = accounts.filter { !it.account.archived })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    /** Soft delete: the receipts go to the trash. */
    fun moveToTrash(ids: Set<Long>) = viewModelScope.launch { repository.moveToTrash(ids.toList()) }
}
