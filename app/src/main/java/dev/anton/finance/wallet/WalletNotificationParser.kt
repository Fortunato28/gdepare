package dev.anton.finance.wallet

import dev.anton.finance.util.Money

data class ParsedPayment(val merchant: String?, val amount: Long, val currency: String, val card: String?)

/**
 * Google Wallet payment notifications, e.g.
 *   title: "PROTEINI.SI SHOP USCE"
 *   text:  "RSD 2,190.00 with TBC CARD VISA GOLD ••4821"
 * Also handles symbols ("€12.50", "12,50 €", "฿1,250.00"). Returns null if the text has no amount
 * (not a payment: card added, offers, ...).
 */
object WalletNotificationParser {
    private val symbols = mapOf(
        "€" to "EUR", "$" to "USD", "US$" to "USD", "£" to "GBP", "₽" to "RUB", "฿" to "THB",
        "₺" to "TRY", "₾" to "GEL", "¥" to "JPY", "₹" to "INR", "zł" to "PLN", "Kč" to "CZK",
        "din." to "RSD", "дин." to "RSD", "RSD" to "RSD",
    )
    private const val NUM = """\d[\d.,   ]*\d|\d"""
    private val sym = symbols.keys.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }

    private val codeBefore = Regex("""(?<![A-Za-z])([A-Z]{3})\s?($NUM)""")
    private val symBefore = Regex("""($sym)\s?($NUM)""")
    private val after = Regex("""($NUM)\s?($sym|[A-Z]{3})(?![A-Za-z])""")
    private val cardPart = Regex("""\b(?:with|using|via|by|karticom|картой|card)\s+(.+)$""", RegexOption.IGNORE_CASE)

    fun parse(title: String?, text: String?): ParsedPayment? {
        val body = text?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val (currency, rawAmount) = findAmount(body) ?: return null
        val amount = Money.parse(rawAmount) ?: return null
        if (amount <= 0) return null
        val card = cardPart.find(body)?.groupValues?.get(1)?.trim()?.ifEmpty { null }
        return ParsedPayment(title?.trim()?.ifEmpty { null }, amount, currency, card)
    }

    /** Currency code and the amount as written, from the first amount in [s]. */
    fun findAmount(s: String): Pair<String, String>? {
        codeBefore.find(s)?.let { return it.groupValues[1] to it.groupValues[2] }
        symBefore.find(s)?.let { return symbols.getValue(it.groupValues[1]) to it.groupValues[2] }
        after.find(s)?.let { m ->
            val unit = m.groupValues[2]
            return (symbols[unit] ?: unit) to m.groupValues[1]
        }
        return null
    }
}
