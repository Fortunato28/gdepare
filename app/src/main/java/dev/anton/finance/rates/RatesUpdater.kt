package dev.anton.finance.rates

import android.util.Log
import dev.anton.finance.data.db.ExchangeRateEntity
import dev.anton.finance.data.db.RatesDao
import dev.anton.finance.util.Time
import java.io.IOException
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Daily exchange rates from fawazahmed0 currency-api (free, no key, 300+ currencies incl. RSD,
 * history by date). Only currencies of interest are stored.
 */
class RatesUpdater(
    private val dao: RatesDao,
    private val client: OkHttpClient = OkHttpClient.Builder().callTimeout(30, TimeUnit.SECONDS).build(),
    private val baseUrls: List<(String) -> String> = DEFAULT_URLS,
    private val today: () -> LocalDate = Time::today,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** Returns false if something could not be downloaded (worker retries later). */
    suspend fun update(maxHistoricalDays: Int = 30): Boolean {
        val codes = (dao.codesOfInterest() + "EUR").map { it.uppercase() }.toSet()
        // A date counts as present only if it has every currency of interest (a newly added
        // currency, e.g. THB, makes older dates incomplete -> they are fetched again).
        val have = dao.completeDates(codes.toList(), codes.size).map(LocalDate::parse).toMutableSet()
        var ok = true

        if (today() !in have && have.none { it >= today().minusDays(1) }) {
            ok = fetchAndStore("latest", codes, have) && ok
        }

        // Past purchases in another currency than the main one need the rate of their day.
        val shown = dao.shownCurrencies().toSet()
        val missing = dao.receiptMoments()
            .filter { m -> shown.any { it != m.currency } }
            .map { Time.localDate(it.occurredAt) }
            .filter { it !in have && it < today() }
            .distinct()
            .sortedDescending()
            .take(maxHistoricalDays)
        for (date in missing) {
            if (date in have) continue
            ok = fetchAndStore(date.toString(), codes, have) && ok
        }
        return ok
    }

    private suspend fun fetchAndStore(version: String, codes: Set<String>, have: MutableSet<LocalDate>): Boolean {
        for (url in baseUrls) {
            val body = try {
                get(url(version))
            } catch (e: IOException) {
                Log.w(TAG, "Rates $version from ${url(version)} failed", e)
                null
            } ?: continue
            val rates = try {
                RatesParser.parse(body)
            } catch (e: Exception) {
                Log.w(TAG, "Bad rates response for $version", e)
                continue
            }
            val now = clock()
            dao.insertAll(
                rates.perEur.filterKeys { it in codes }.map { (code, value) ->
                    ExchangeRateEntity(rates.date.toString(), code, value.toPlainString(), SOURCE, now)
                },
            )
            have += rates.date
            return true
        }
        return false
    }

    private suspend fun get(url: String): String? = withContext(Dispatchers.IO) {
        client.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (r.isSuccessful) r.body.string() else null
        }
    }

    companion object {
        private const val TAG = "RatesUpdater"
        const val SOURCE = "fawazahmed0/currency-api"

        val DEFAULT_URLS: List<(String) -> String> = listOf(
            { v -> "https://cdn.jsdelivr.net/npm/@fawazahmed0/currency-api@$v/v1/currencies/eur.json" },
            { v -> "https://$v.currency-api.pages.dev/v1/currencies/eur.json" },
        )
    }
}
