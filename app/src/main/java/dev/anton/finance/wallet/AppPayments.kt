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
    /**
     * Only the charge is known (Grab's app): a later, fuller payment with the same [key] (its e-receipt
     * email) names the expense and files it instead of being skipped.
     */
    val provisional: Boolean = false,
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
    val parsers: List<AppPaymentParser> = listOf(BookingEmails, AnyGo, WoltEmails, GrabEmails, GrabApp)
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

        override fun parse(title: String?, text: String?, at: Long): AppPayment? {
            val body = cleanEmail(text ?: return null)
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

    /**
     * Grab e-receipt emails (rides, food, mart), as Gmail shows them. English (a ride, Thailand):
     *   title: "Grab"
     *   text:  "Your Grab E-Receipt\nGrabSUV (Airport)\nHope you enjoyed your ride!\n…Booking ID: A-A7AF…
     *           \nTotal Paid\n฿1,469\n… Breakdown\nFare\n1,406 …"
     * Thai (GrabFood): "Your Grab E-Receipt\nทานอาหารให้อร่อย!\nรวม\n฿ 1174\n…GrabFood\n…รหัสการจอง\nA-A7BW…
     *           \nสถานที่เริ่มต้นการเดินทาง:\nPizza Fiction - ถนนพระอาทิตย์ขึ้น\n…"
     * The first total carries the currency (฿, RM, S$, ₱, Rp, ₫ or a code); the booking ID tells receipts
     * apart, and is the same one Grab's own "charged" notification names ([GrabApp]).
     */
    object GrabEmails : AppPaymentParser {
        override val source = PaymentSource.GRAB_EMAIL
        override val packages = BookingEmailParser.PACKAGES
        private val header = Regex("""(?iu)\bgrab\s+e-?receipt\b""")
        private val bookingId = Regex("""(?iu)(?:(?:booking|order)\s+(?:id|code)|รหัสการจอง)\s*[:#]?\s*(A-[A-Z0-9]{6,}|[A-Z0-9][A-Z0-9-]{5,})""")
        private val totalLine = Regex("""(?imu)^\s*(?:total\s+paid|total|รวม|ยอดรวม|ยอดชำระ)\s*:?\s*$""")
        private val totalInline = Regex("""(?iu)\btotal\s+paid\b\s*:?\s*""")
        private val serviceLine = Regex("""^(?:JustGrab|Grab[A-Za-z]+)(?:\s*\([^)]{1,30}\))?$""")
        private val venueLabel = Regex("""(?imu)^\s*(?:สถานที่เริ่มต้นการเดินทาง|pick-?up location|picked up from|restaurant|ordered from|merchant)\s*:?\s*$""")

        override fun parse(title: String?, text: String?, at: Long): AppPayment? {
            val body = cleanEmail(text ?: return null)
            if (!header.containsMatchIn(body)) return null
            val total = totalLine.find(body) ?: totalInline.find(body) ?: return null
            val (currency, amount) = GrabAmounts.find(body.substring(total.range.last + 1).take(30).trimStart()) ?: return null
            val id = bookingId.find(body)?.groupValues?.get(1)
            val lines = body.lines().map { it.trim() }
            // The service: "GrabSUV (Airport)", "GrabFood", "GrabMart"... or the line under the heading
            // ("Standard Bike"; Gmail may glue the next line to it: "Standard BikeBooking ID: A-…").
            val service = lines.firstOrNull { serviceLine.matches(it) && !header.containsMatchIn(it) }
                ?: lines.dropWhile { !header.containsMatchIn(it) }.drop(1).firstOrNull { it.isNotEmpty() }
                    ?.let { Regex("""(?i)(?:booking|order)\s+(?:id|code).*$""").replace(it, "").trim() }
                    ?.takeIf { it.isNotEmpty() && it.length <= 40 && '!' !in it && ':' !in it && it.none(Char::isDigit) }
            val kind = (service.orEmpty() + "\n" + body.take(300)).lowercase()
            val food = "food" in kind || "meal" in kind || "อาหาร" in kind
            val categories = when {
                food -> listOf("cafes_restaurants.food_delivery", "cafes_restaurants")
                "mart" in kind -> listOf("groceries")
                "express" in kind || "parcel" in kind -> listOf("other")
                else -> listOf("transport.taxi", "transport")
            }
            // Food: the restaurant, without its branch ("Pizza Fiction - ถนนพระอาทิตย์ขึ้น" -> "Pizza Fiction").
            val venue = if (!food && "mart" !in kind) null else venueLabel.find(body)?.let { m ->
                body.substring(m.range.last + 1).lines().map { it.trim() }.firstOrNull { it.isNotEmpty() }
            }?.substringBefore(" - ")?.trim()?.take(80)?.ifEmpty { null }
            return AppPayment(
                key = "grab:" + (id ?: at.toString()),
                name = venue ?: service?.let { if (it.contains("grab", ignoreCase = true)) it else "Grab $it" } ?: "Grab",
                amount = amount,
                currency = currency,
                categoryKeys = categories,
                source = ReceiptSource.EMAIL,
                raw = listOfNotNull(title, body).joinToString("\n"),
            )
        }
    }

    /**
     * Grab's own app, when it charges the card: "Your Visa 7704 has been charged THB 1,174.00 for booking
     * A-A7BW…" (no title). It doesn't say what was bought: the expense is "Grab" until the e-receipt
     * email with the same booking comes ([GrabEmails]) and names it ([AppPayment.provisional]).
     */
    object GrabApp : AppPaymentParser {
        override val source = PaymentSource.GRAB_APP
        override val packages = setOf(GRAB_APP)
        private val charged = Regex("""(?iu)\bhas been charged\s+(.{1,30}?)\s+for\s+booking\s+([A-Z0-9][A-Z0-9-]{5,})""")

        override fun parse(title: String?, text: String?, at: Long): AppPayment? {
            val body = listOfNotNull(title, text).joinToString("\n")
            val m = charged.find(body) ?: return null
            val (currency, amount) = GrabAmounts.find(m.groupValues[1]) ?: return null
            return AppPayment(
                key = "grab:" + m.groupValues[2],
                name = "Grab",
                amount = amount,
                currency = currency,
                categoryKeys = emptyList(),
                source = ReceiptSource.APP,
                raw = body,
                provisional = true,
            )
        }
    }

    /** "฿1,469", "฿ 1174", "THB 1,174.00", "RM 21.50", "Rp 117.500", "45.000₫": currency code and para. */
    object GrabAmounts {
        private val symbols = mapOf(
            "฿" to "THB", "RM" to "MYR", "S$" to "SGD", "₱" to "PHP", "Rp" to "IDR",
            "₫" to "VND", "US$" to "USD", "$" to "USD", "៛" to "KHR",
        )
        private const val NUM = """\d[\d.,]*\d|\d"""
        private val sym = symbols.keys.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
        private val before = Regex("""^($sym|[A-Z]{3})\s?($NUM)""")
        private val after = Regex("""^($NUM)\s?($sym|[A-Z]{3})(?![A-Za-z])""")

        fun find(s: String): Pair<String, Long>? {
            val t = s.trim()
            val (unit, raw) = before.find(t)?.let { it.groupValues[1] to it.groupValues[2] }
                ?: after.find(t)?.let { it.groupValues[2] to it.groupValues[1] }
                ?: return null
            val amount = Money.parse(raw)?.takeIf { it > 0 } ?: return null
            return (symbols[unit] ?: unit) to amount
        }
    }

    /** Email text without invisible marks, runs of spaces and empty lines. */
    fun cleanEmail(s: String) = s
        .replace(Regex("[\u200B-\u200F\u2060\uFEFF\u034F\u00AD]"), "")
        .replace(Regex("[ \t\u00A0]+"), " ")
        .replace(Regex("\n\\s*\n+"), "\n")
        .trim()

    /** Grab's own app. */
    const val GRAB_APP = "com.grabtaxi.passenger"
}
