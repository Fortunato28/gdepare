package dev.anton.finance.rates

import dev.anton.finance.data.db.RatesDao
import java.math.BigDecimal
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class RatesRepository(private val dao: RatesDao, private val scheduler: () -> RatesScheduler) {
    fun observeConverter(): Flow<CurrencyConverter> = dao.observeAll().map { rows ->
        CurrencyConverter(
            rows.groupBy { LocalDate.parse(it.date) }
                .mapValues { (_, list) -> list.associate { it.code to BigDecimal(it.perEur) } },
        )
    }

    fun observeLatestDate(): Flow<String?> = dao.observeLatestDate()

    fun updateNow() = scheduler().updateNow()
}
