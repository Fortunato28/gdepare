package dev.anton.finance.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.anton.finance.data.ReceiptRepository
import dev.anton.finance.rates.RatesRepository
import dev.anton.finance.data.db.CurrencyEntity
import java.util.Currency
import java.util.Locale
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class CurrenciesViewModel(
    private val repository: ReceiptRepository,
    private val rates: RatesRepository,
) : ViewModel() {
    val ratesDate: StateFlow<String?> = rates.observeLatestDate()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setMain(code: String) = viewModelScope.launch { repository.setMainCurrency(code) }

    fun setShown(code: String, shown: Boolean) = viewModelScope.launch { repository.setCurrencyShown(code, shown) }

    fun updateRates() = rates.updateNow()

    val currencies: StateFlow<List<CurrencyEntity>> = repository.observeCurrencies()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** All ISO 4217 currencies known to the system: code to English name. */
    val allCurrencies: List<Pair<String, String>> by lazy {
        Currency.getAvailableCurrencies()
            .map { it.currencyCode to it.getDisplayName(Locale.getDefault()) }
            .sortedBy { it.first }
    }

    fun add(code: String) = viewModelScope.launch { repository.addCurrency(code) }
    fun setDefault(code: String) = viewModelScope.launch { repository.setDefaultCurrency(code) }
    fun remove(code: String) = viewModelScope.launch { repository.removeCurrency(code) }
}
