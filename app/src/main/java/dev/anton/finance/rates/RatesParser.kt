package dev.anton.finance.rates

import java.math.BigDecimal
import java.time.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/** One day of rates: units of each currency per 1 EUR. */
data class DailyRates(val date: LocalDate, val perEur: Map<String, BigDecimal>)

/** Parses fawazahmed0 currency-api `currencies/eur.json`: {"date":"2026-11-20","eur":{"rsd":117.69,...}}. */
object RatesParser {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(body: String): DailyRates {
        val root = json.parseToJsonElement(body).jsonObject
        val date = LocalDate.parse((root["date"] as JsonPrimitive).content)
        val eur = root["eur"] as? JsonObject ?: error("No eur object")
        val rates = eur.mapNotNull { (code, v) ->
            // Straight from the JSON literal: no Double rounding.
            val value = (v as? JsonPrimitive)?.content?.toBigDecimalOrNull() ?: return@mapNotNull null
            if (value.signum() <= 0) return@mapNotNull null
            code.uppercase() to value
        }.toMap() + ("EUR" to BigDecimal.ONE)
        return DailyRates(date, rates)
    }
}
