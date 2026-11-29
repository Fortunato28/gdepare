package dev.anton.finance.ui.history

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.anton.finance.R
import dev.anton.finance.data.ReceiptRepository
import dev.anton.finance.rates.CurrencyConverter
import dev.anton.finance.rates.RatesRepository
import dev.anton.finance.ui.home.MonthSection
import dev.anton.finance.ui.home.ReceiptList
import dev.anton.finance.ui.home.buildSections
import dev.anton.finance.ui.privateAmount
import dev.anton.finance.util.Money
import dev.anton.finance.util.Time
import java.time.YearMonth
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class HistoryState(
    val month: YearMonth = YearMonth.from(Time.today()),
    val section: MonthSection? = null,
    val main: String = "RSD",
    val secondary: List<String> = emptyList(),
    val converter: CurrencyConverter = CurrencyConverter.EMPTY,
    val first: YearMonth? = null,
    val loaded: Boolean = false,
)

/** Any month's expenses, one month at a time (the main screen shows only the current month). */
class HistoryViewModel(receipts: ReceiptRepository, rates: RatesRepository, savedState: SavedStateHandle) : ViewModel() {
    val month = MutableStateFlow(
        savedState.get<String>("month")?.takeIf { it.isNotEmpty() }?.let(YearMonth::parse)
            ?: YearMonth.from(Time.today()).minusMonths(1),
    )

    val state: StateFlow<HistoryState> = combine(
        receipts.observeReceiptList(),
        receipts.observeCurrencies(),
        rates.observeConverter(),
        month,
    ) { rows, currencies, converter, m ->
        val main = currencies.firstOrNull { it.isMain }?.code ?: "RSD"
        val monthRows = rows.filter { YearMonth.from(Time.localDate(it.occurredAt)) == m }
        HistoryState(
            month = m,
            section = buildSections(monthRows, main, converter).firstOrNull(),
            main = main,
            secondary = currencies.filter { it.isShown && !it.isMain }.map { it.code },
            converter = converter,
            first = rows.minOfOrNull { YearMonth.from(Time.localDate(it.occurredAt)) },
            loaded = true,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HistoryState())

    fun previous() { month.value = month.value.minusMonths(1) }
    fun next() { if (month.value < YearMonth.from(Time.today())) month.value = month.value.plusMonths(1) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(viewModel: HistoryViewModel, onBack: () -> Unit, onOpenReceipt: (Long) -> Unit) {
    val s by viewModel.state.collectAsStateWithLifecycle()
    val canGoBack = s.first?.let { s.month > it } ?: false
    val canGoForward = s.month < YearMonth.from(Time.today())
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.history)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = { dev.anton.finance.ui.PrivacyButton() },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                androidx.compose.foundation.layout.Row(
                    Modifier.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = viewModel::previous, enabled = canGoBack) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = stringResource(R.string.previous_month))
                    }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            Time.formatMonth(s.month),
                            style = MaterialTheme.typography.labelLarge,
                            color = LocalContentColor.current.copy(alpha = 0.75f),
                        )
                        val c = s.section?.converted
                        Text(
                            when {
                                c != null && c.complete -> (if (c.approximate) "≈ " else "") + Money.format(c.amount, c.currency)
                                else -> Money.format(0, s.main)
                            },
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.privateAmount(),
                        )
                    }
                    IconButton(onClick = viewModel::next, enabled = canGoForward) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = stringResource(R.string.next_month))
                    }
                }
            }
            val section = s.section
            if (s.loaded && section == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.no_expenses_month), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else if (section != null) {
                ReceiptList(
                    sections = listOf(section),
                    selected = emptySet(),
                    onClick = onOpenReceipt,
                    onLongClick = {},
                    mainCurrency = s.main,
                    converter = s.converter,
                    secondaryCurrencies = s.secondary,
                    hideMonthHeader = s.month,
                )
            }
        }
    }
}
