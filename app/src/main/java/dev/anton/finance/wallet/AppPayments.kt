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
    val parsers: List<AppPaymentParser> = listOf(BookingEmails, AnyGo, WoltEmails)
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

    /**
     * Wolt "order delivered" emails with the receipt, as Gmail shows them (Serbian; English and Russian
     * wording guessed the same way):
     *   title: "Wolt"
     *   text:  "Vaša porudžbina je isporučena: Rollna Bakery 02.12.2026 … ID porudžbine: 6b10…
     *           Ukupno RSD 1.380,00 1.311,33 Krediti 68,67 …"
     * Wolt credits paid part of it: the expense is what was paid with money (total minus credits), so it
     * matches the card payment. The order ID tells orders apart.
     */
    object WoltEmails : AppPaymentParser {
        override val source = PaymentSource.WOLT_EMAIL
        override val packages = BookingEmailParser.PACKAGES
        private val delivered = Regex("""(?iu)(?:porud[žz]bina je isporu[čc]ena|поруџбина је испоручена|order (?:has been |was )?delivered|заказ (?:был )?доставлен)""")
        private val venue = Regex("""(?iu)(?:isporu[čc]ena|испоручена|delivered|доставлен)\s*:\s*(.+?)\s*(?:\d{1,2}\.\d{1,2}\.\d{4}\.?)?\s*$""", RegexOption.MULTILINE)
        private val orderId = Regex("""(?iu)(?:id porud[žz]bine|ид поруџбине|order id|id заказа|номер заказа)\s*:?\s*([0-9a-z]{6,})""")
        private val total = Regex("""(?iu)^\s*(?:ukupno|укупно|total|итого|всего)\s*:?\s*$""", RegexOption.MULTILINE)
        private val credits = Regex("""(?iu)^\s*(?:krediti|кредити|credits|кредиты)\s*:?\s*\n?\s*-?\s*(?:[A-Z]{3}\s*)?(\d[\d.,]*)""", RegexOption.MULTILINE)

        private fun clean(s: String) = s
            .replace(Regex("[\u200B-\u200F\u2060\uFEFF\u034F\u00AD]"), "")
            .replace(Regex("[ \t\u00A0]+"), " ")
            .replace(Regex("\n\\s*\n+"), "\n")
            .trim()

        override fun parse(title: String?, text: String?, at: Long): AppPayment? {
            val body = clean(text ?: return null)
            if (!(title.orEmpty() + "\n" + body).contains("wolt", ignoreCase = true)) return null
            if (!delivered.containsMatchIn(body)) return null
            val id = orderId.find(body)?.groupValues?.get(1) ?: return null
            val after = total.find(body)?.let { body.substring(it.range.last + 1).take(40) } ?: return null
            val (code, raw) = WalletNotificationParser.findAmount(after) ?: return null
            val currency = if (code.equals("din", true) || code.equals("дин", true)) "RSD" else code.uppercase()
            val sum = Money.parse(raw)?.takeIf { it > 0 } ?: return null
            val used = credits.find(body)?.groupValues?.get(1)?.let { Money.parse(it) } ?: 0
            val paid = (sum - used).takeIf { it > 0 } ?: return null
            val name = venue.find(body)?.groupValues?.get(1)?.trim()?.take(120)?.ifEmpty { null } ?: "Wolt"
            return AppPayment(
                key = "wolt:$id",
                name = name,
                amount = paid,
                currency = currency,
                categoryKeys = listOf("cafes_restaurants.food_delivery", "cafes_restaurants"),
                source = ReceiptSource.EMAIL,
                raw = listOfNotNull(title, body).joinToString("\n"),
            )
        }
    }
}
