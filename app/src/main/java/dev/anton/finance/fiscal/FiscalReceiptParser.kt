package dev.anton.finance.fiscal

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

data class ParsedItem(
    val name: String,
    /** Thousandths. */
    val quantity: Long,
    /** Para. */
    val unitPrice: Long,
    /** Para. */
    val totalAmount: Long,
    val gtin: String?,
    val vatLabel: String?,
    /** Basis points (20% = 2000). */
    val vatRateBp: Int?,
)

data class ParsedReceipt(
    val pfrNumber: String,
    /** UTC epoch millis. */
    val issuedAt: Long,
    /** Para. */
    val totalAmount: Long,
    val isRefund: Boolean,
    /** TaxCore invoice type: 0 normal, 1 pro forma, 2 copy, 3 training, 4 advance. */
    val invoiceType: Int,
    val merchantPib: String,
    val merchantName: String,
    /** Point-of-sale code, e.g. "1238717" from "1238717-272 Maxi". */
    val locationCode: String?,
    /** Point-of-sale name, e.g. "272 Maxi". */
    val storeName: String,
    val address: String?,
    val paymentMethod: String?,
    val items: List<ParsedItem>,
    val isValid: Boolean,
)

class FiscalParseException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Parses the JSON answer of suf.purs.gov.rs (TaxCore) for a receipt QR link.
 * Bump [VERSION] whenever the output for the same input can change: receipts parsed by an
 * older version can then be re-parsed from the stored raw response.
 */
object FiscalReceiptParser {
    const val VERSION = 1

    private val json = Json { ignoreUnknownKeys = true }

    fun parse(body: String): ParsedReceipt {
        val root = try {
            json.parseToJsonElement(body).jsonObject
        } catch (e: Exception) {
            throw FiscalParseException("Response is not JSON", e)
        }
        val request = root.obj("invoiceRequest")
        val result = root.obj("invoiceResult")

        val journal = root.str("journal").orEmpty()
        val journalItems = JournalParser.items(journal)
        val rates = JournalParser.taxRates(journal)

        val jsonItems = request.arr("items")
        // Labels come from the journal; use them only if the item lists line up.
        val labelsMatch = journalItems.size == jsonItems.size
        val items = jsonItems.mapIndexed { index, el ->
            val o = el.jsonObject
            val label = if (labelsMatch) journalItems[index].label else null
            ParsedItem(
                name = o.str("name")?.trim() ?: throw FiscalParseException("Item $index has no name"),
                quantity = o.decimal("quantity").toThousandths(),
                unitPrice = o.decimal("unitPrice").toPara(),
                totalAmount = o.decimal("totalPrice").toPara(),
                gtin = o.str("gtin")?.trim()?.ifEmpty { null },
                vatLabel = label,
                vatRateBp = label?.let { rates[it] },
            )
        }

        val location = request.str("locationName")?.trim().orEmpty()
        val (code, storeName) = splitLocation(location)
        val address = listOfNotNull(
            request.str("address")?.trim()?.ifEmpty { null },
            request.str("city")?.trim()?.ifEmpty { null },
        ).joinToString(", ").ifEmpty { null }

        val payments = request.optArr("payments").map { it.jsonObject }
        val paymentMethod = payments
            .mapNotNull { p -> p.int("paymentType")?.let(::paymentName) }
            .distinct()
            .joinToString(",")
            .ifEmpty { null }

        return ParsedReceipt(
            pfrNumber = result.str("invoiceNumber")?.trim()?.ifEmpty { null }
                ?: throw FiscalParseException("No invoiceNumber"),
            issuedAt = result.str("sdcTime")?.let { parseTime(it) } ?: throw FiscalParseException("No sdcTime"),
            totalAmount = result.decimal("totalAmount").toPara(),
            isRefund = request.int("transactionType") == 1,
            invoiceType = request.int("invoiceType") ?: 0,
            merchantPib = request.str("taxId")?.trim() ?: throw FiscalParseException("No taxId"),
            merchantName = request.str("businessName")?.trim().orEmpty(),
            locationCode = code,
            storeName = storeName.ifEmpty { location },
            address = address,
            paymentMethod = paymentMethod,
            items = items,
            isValid = (root["isValid"] as? JsonPrimitive)?.content?.toBooleanStrictOrNull() ?: false,
        )
    }

    /**
     * What was paid by card (payment type 2), in para, if the receipt was paid partly otherwise (a Wolt
     * order: card + Wolt credits as a voucher). Null when the card paid all of it, nothing, or unreadable.
     */
    fun cardPartOfSplit(body: String): Long? = runCatching {
        val payments = json.parseToJsonElement(body).jsonObject.obj("invoiceRequest").optArr("payments").map { it.jsonObject }
        val card = payments.filter { it.int("paymentType") == 2 }
        if (card.isEmpty() || card.size == payments.size) return@runCatching null
        card.sumOf { it.decimal("amount").toPara() }
    }.getOrNull()

    /** "1238717-272 Maxi" -> ("1238717", "272 Maxi"). */
    internal fun splitLocation(location: String): Pair<String?, String> {
        val m = Regex("""^(\d+)\s*-\s*(.*)$""").find(location) ?: return null to location
        return m.groupValues[1] to m.groupValues[2].trim()
    }

    private fun paymentName(type: Int): String = when (type) {
        0 -> "OTHER"
        1 -> "CASH"
        2 -> "CARD"
        3 -> "CHECK"
        4 -> "WIRE_TRANSFER"
        5 -> "VOUCHER"
        6 -> "MOBILE_MONEY"
        else -> "TYPE_$type"
    }

    private fun parseTime(s: String): Long = try {
        Instant.parse(s).toEpochMilli()
    } catch (e: Exception) {
        throw FiscalParseException("Bad sdcTime: $s", e)
    }

    private fun BigDecimal.toPara(): Long = movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValueExact()
    private fun BigDecimal.toThousandths(): Long = movePointRight(3).setScale(0, RoundingMode.HALF_UP).longValueExact()

    private fun JsonObject.obj(key: String): JsonObject =
        (this[key] as? JsonObject) ?: throw FiscalParseException("Missing $key")

    private fun JsonObject.arr(key: String): JsonArray =
        (this[key] as? JsonArray) ?: throw FiscalParseException("Missing $key")

    private fun JsonObject.optArr(key: String): JsonArray = (this[key] as? JsonArray) ?: JsonArray(emptyList())

    private fun JsonObject.str(key: String): String? = when (val v: JsonElement? = this[key]) {
        null, JsonNull -> null
        is JsonPrimitive -> v.content
        else -> null
    }

    private fun JsonObject.int(key: String): Int? = str(key)?.toIntOrNull()

    /** Decimal straight from the JSON literal text: no Double rounding. */
    private fun JsonObject.decimal(key: String): BigDecimal {
        val raw = str(key) ?: throw FiscalParseException("Missing number $key")
        return raw.toBigDecimalOrNull() ?: throw FiscalParseException("Bad number $key: $raw")
    }
}
