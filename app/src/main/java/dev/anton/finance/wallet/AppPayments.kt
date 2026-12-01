package dev.anton.finance.wallet

import dev.anton.finance.data.db.ReceiptSource
import dev.anton.finance.util.Money

/**
 * A payment another app told about in its notification, ready to become an expense.
 * [key]: the same payment seen again has the same key (kept in raw_receipts; never added twice).
 * [categoryKeys]: starter categories to file it under, first existing one wins (my rule for [name] first).
 */
data class AppPayment(
    val key: String,
    val name: String,
    val amount: Long,
    val currency: String,
    val categoryKeys: List<String>,
    val source: ReceiptSource,
    /** What is kept of the notification (secrets such as a booking PIN removed). */
    val raw: String,
)

/** One app (or kind of email) whose payment notifications become expenses. */
interface AppPaymentParser {
    val source: PaymentSource
    val packages: Set<String>
    /** [at]: when the notification says it happened (stable when the same notification is shown again). */
    fun parse(title: String?, text: String?, at: Long): AppPayment?
}

/** Every app payment source; a new one is a parser here plus a [PaymentSource] entry. */
object AppPayments {
    val parsers: List<AppPaymentParser> = listOf(BookingEmails, AnyGo)
    val packages: Set<String> = parsers.flatMap { it.packages }.toSet()

    fun parse(packageName: String, title: String?, text: String?, at: Long, settings: AppSettings): AppPayment? =
        parsers.asSequence()
            .filter { packageName in it.packages && it.source.isOn(settings) }
            .firstNotNullOfOrNull { it.parse(title, text, at) }

    object BookingEmails : AppPaymentParser {
        override val source = PaymentSource.BOOKING_EMAIL
        override val packages = BookingEmailParser.PACKAGES
        override fun parse(title: String?, text: String?, at: Long): AppPayment? {
            val p = BookingEmailParser.parse(title, text) ?: return null
            return AppPayment(
                key = BookingEmailParser.key(p.confirmation),
                name = p.property ?: "Booking.com",
                amount = p.amount,
                currency = p.currency,
                categoryKeys = listOf("travel.accommodation", "travel"),
                source = ReceiptSource.EMAIL,
                raw = BookingEmailParser.storable(title, text),
            )
        }
    }

    /**
     * AnyGo car sharing (Belgrade): at the end of a rental, "Rent is over. Total: 1680.00 rsd. Promo code
     * for friends: XXXXXX." The rental has no number in it: the notification's time tells rentals apart.
     */
    object AnyGo : AppPaymentParser {
        override val source = PaymentSource.ANYGO
        override val packages = setOf("anygo.ct.ms")
        private val over = Regex("""(?iu)\b(?:rent(?:al)? is over|rent(?:al)? (?:is )?(?:finished|completed|ended)|najam je (?:završen|zavrsen)|аренда (?:завершена|окончена))""")
        private val total = Regex("""(?iu)\b(?:total|ukupno|итого|всего)\s*:?\s*(\d[\d\s.,]*\d|\d)\s*([a-zа-я.]{3,4})?""")

        override fun parse(title: String?, text: String?, at: Long): AppPayment? {
            val body = listOfNotNull(title, text).joinToString("\n")
            if (!over.containsMatchIn(body)) return null
            val m = total.find(body) ?: return null
            val amount = Money.parse(m.groupValues[1].trim())?.takeIf { it > 0 } ?: return null
            val unit = m.groupValues[2].trimEnd('.').lowercase()
            val currency = when (unit) {
                "", "rsd", "din", "дин" -> "RSD"
                else -> unit.uppercase().takeIf { it.length == 3 && it.all { c -> c in 'A'..'Z' } } ?: return null
            }
            return AppPayment(
                key = "anygo:$at",
                name = "AnyGo",
                amount = amount,
                currency = currency,
                categoryKeys = listOf("transport.car_rental", "transport"),
                source = ReceiptSource.APP,
                raw = body,
            )
        }
    }
}
