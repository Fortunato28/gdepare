package dev.anton.finance.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.anton.finance.accounts.AccountRepository
import dev.anton.finance.data.CategoryRepository
import dev.anton.finance.data.ReceiptRepository
import dev.anton.finance.data.db.StatsDao
import dev.anton.finance.rates.RatesRepository
import dev.anton.finance.recurring.RecurringRepository
import dev.anton.finance.util.Time
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn

data class StatsQuery(val period: Period, val drill: Long? = null)

class StatsViewModel(
    statsDao: StatsDao,
    categories: CategoryRepository,
    accounts: AccountRepository,
    receipts: ReceiptRepository,
    rates: RatesRepository,
    recurring: RecurringRepository,
) : ViewModel() {
    val query = MutableStateFlow(StatsQuery(Period.of(PeriodKind.MONTH, Time.today())))

    private val inputs = combine(
        statsDao.observeItems(),
        categories.observeAllForSettings(),
        accounts.observeAccounts(),
        receipts.observeCurrencies(),
        recurring.observeAll(),
    ) { items, cats, accs, currencies, rec -> Inputs(items, cats, accs, currencies, rec) }

    val stats: StateFlow<Stats?> = combine(inputs, rates.observeConverter(), query) { i, conv, q ->
        val main = i.currencies.firstOrNull { it.isMain }?.code ?: "RSD"
        StatsCalculator.compute(
            items = i.items,
            period = q.period,
            currency = main,
            converter = conv,
            categories = i.categories.map { CategoryInfo(it.id, it.name, it.icon, it.color, it.parentId) },
            accounts = i.accounts.map { AccountInfo(it.account.id, it.account.name, it.account.icon, it.account.color) },
            recurring = i.recurring.map { RecurringInfo(it.amount, it.currency, it.frequency, it.interval, it.paused) },
            drillCategory = q.drill,
        )
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setKind(kind: PeriodKind) {
        query.value = StatsQuery(
            if (kind == PeriodKind.CUSTOM) {
                val p = query.value.period
                Period(PeriodKind.CUSTOM, p.from, p.to)
            } else {
                Period.of(kind, Time.today())
            },
        )
    }

    fun setCustom(from: java.time.LocalDate, to: java.time.LocalDate) {
        query.value = StatsQuery(Period(PeriodKind.CUSTOM, from, to))
    }

    fun previous() { query.value = query.value.copy(period = query.value.period.previous()) }
    fun next() { query.value = query.value.copy(period = query.value.period.next()) }
    fun drill(category: Long?) { query.value = query.value.copy(drill = category) }

    private data class Inputs(
        val items: List<dev.anton.finance.data.db.StatItemRow>,
        val categories: List<dev.anton.finance.data.db.CategoryWithUsage>,
        val accounts: List<dev.anton.finance.accounts.AccountWithBalance>,
        val currencies: List<dev.anton.finance.data.db.CurrencyEntity>,
        val recurring: List<dev.anton.finance.data.db.RecurringEntity>,
    )
}
