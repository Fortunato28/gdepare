package dev.anton.finance.wallet

import dev.anton.finance.util.Money

/** A payment Booking.com confirmed by email. [confirmation]: the booking's confirmation number. */
data class BookingPayment(val confirmation: String, val property: String?, val amount: Long, val currency: String)

/**
 * Booking.com "Payment successful" emails, as a mail app (Gmail) shows them in its notification:
 *   title: "Booking.com"
 *   text:  "Payment successful … Confirmation: 5016876298  PIN: 1234 (Confidential) … We received your
 *           payment for your booking at SJ Phuket Hotel and Residence. … Total cost THB 62,325
 *           Total paid THB 62,325 …"
 * Only what was actually paid counts ("Total paid"): a booking confirmation that is paid at the
 * property, a cancellation or a refund is not an expense, so it returns null.
 */
object BookingEmailParser {
    private val paid = Regex("""(?i)\b(?:we received your payment|payment successful|payment received)\b""")
    private val notPaid = Regex("""(?i)\b(?:refund|cancel)""")
    private val confirmation = Regex("""(?i)\bconfirmation(?:\s+number)?\s*[:#]?\s*(\d[\d.]{5,}\d)""")
    private val totalPaid = Regex("""(?i)\btotal\s+paid\b[:\s]*""")
    private val property = Regex("""(?i)\byour (?:booking|reservation|stay) at\s+(.+?)(?:\.(?:\s|$)|\n|$)""")
    private val pin = Regex("""(?im)^.*\bPIN\b.*$""")

    /** Mail apps whose notifications may carry such an email, and the Booking.com app itself. */
    val PACKAGES = setOf(
        "com.google.android.gm",
        "com.samsung.android.email.provider",
        "com.microsoft.office.outlook",
        "ch.protonmail.android",
        "com.booking",
    )

    fun parse(title: String?, text: String?): BookingPayment? {
        val body = clean(text ?: return null)
        val all = clean(title.orEmpty()) + "\n" + body
        if (!all.contains("booking.com", ignoreCase = true)) return null
        if (!paid.containsMatchIn(body) || notPaid.containsMatchIn(body)) return null
        val number = confirmation.find(body)?.groupValues?.get(1)?.filter { it.isDigit() } ?: return null
        val after = totalPaid.find(body)?.let { body.substring(it.range.last + 1).take(40) } ?: return null
        val (currency, raw) = WalletNotificationParser.findAmount(after) ?: return null
        val amount = Money.parse(raw)?.takeIf { it > 0 } ?: return null
        val place = property.find(body)?.groupValues?.get(1)?.trim()?.take(120)?.ifEmpty { null }
        return BookingPayment(number, place, amount, currency)
    }

    /** What is kept of the email: its text without the booking PIN (it lets anyone change the booking). */
    fun storable(title: String?, text: String?): String =
        listOfNotNull(title, text).joinToString("\n") { clean(it) }.replace(pin, "PIN: (not stored)")

    /** Emails pad their preview with invisible characters; they and runs of spaces go. */
    private fun clean(s: String) = s
        .replace(Regex("[​-‍⁠﻿͏­]"), "")
        .replace(Regex("[ \t ]+"), " ")
        .replace(Regex("\n\\s*\n+"), "\n")
        .trim()

    /** Saved with the expense in raw_receipts; also how the same email is recognised again. */
    fun key(confirmation: String) = "booking:$confirmation"
}
