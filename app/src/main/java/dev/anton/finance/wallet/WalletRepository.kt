package dev.anton.finance.wallet

import android.service.notification.StatusBarNotification
import dev.anton.finance.data.db.ReceiptBrief
import dev.anton.finance.data.db.CategorySource
import dev.anton.finance.data.db.ItemEntity
import dev.anton.finance.data.db.PaymentStatus
import dev.anton.finance.data.db.ReceiptDao
import dev.anton.finance.data.db.ReceiptEntity
import dev.anton.finance.data.db.ReceiptSource
import dev.anton.finance.data.db.ReceiptStatus
import dev.anton.finance.data.db.ReceiptType
import dev.anton.finance.data.db.WalletDao
import dev.anton.finance.data.db.WalletPaymentEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class WalletRepository(
    private val dao: WalletDao,
    private val receiptDao: ReceiptDao,
    private val reminders: PaymentReminders,
    private val settings: AppSettings,
    /** Closes a Google Wallet notification by key (via the listener service). */
    private val closeNotification: (String) -> Unit = {},
    /** A payment got its receipt: lets the card choose the account. */
    private val onLinked: suspend (receiptId: Long, card: String?) -> Unit = { _, _ -> },
    private val clock: () -> Long = System::currentTimeMillis,
    /** Waits until starter categories added in updates exist (Car rental...), so new expenses can use them. */
    private val startersReady: suspend () -> Unit = {},
) {
    fun observeAll(): Flow<List<WalletPaymentEntity>> = dao.observeAll()
    fun observeUnmatchedCount(): Flow<Int> = dao.observeUnmatchedCount()
    suspend fun payment(id: Long) = dao.payment(id)

    /**
     * Saves a payment notification. Returns true if it is a payment that is now stored
     * (new or already saved before), false if it is not a payment.
     */
    suspend fun onNotification(
        packageName: String,
        postedAt: Long,
        title: String?,
        text: String?,
        bigText: String?,
        notificationKey: String? = null,
        catchUp: Boolean = false,
    ): Boolean {
        val parsed = WalletNotificationParser.parse(title, bigText ?: text)
            ?: WalletNotificationParser.parse(title, text)
            ?: return false
        // Seen again when the listener reconnects: already stored.
        if (catchUp && notificationKey != null && dao.seen(notificationKey, postedAt)) return false
        // Google Wallet re-posts the same notification (often with a nicer merchant name): same payment.
        if (notificationKey != null && parsed.amount != null && parsed.currency != null) {
            dao.sameTransaction(notificationKey, parsed.amount, parsed.currency, postedAt)?.let { original ->
                dao.insert(
                    WalletPaymentEntity(
                        packageName = packageName, postedAt = postedAt, title = title, text = text, bigText = bigText,
                        merchant = parsed.merchant, amount = parsed.amount, currency = parsed.currency, card = parsed.card,
                        status = PaymentStatus.DUPLICATE, notificationKey = notificationKey, createdAt = clock(),
                    ),
                )
                takeBetterName(original, parsed.merchant)
                if (settings.closeWalletAlways || (original.status == PaymentStatus.MATCHED && settings.closeWalletWhenMatched)) {
                    closeNotification(notificationKey)
                }
                return true
            }
        }
        val id = dao.insert(
            WalletPaymentEntity(
                packageName = packageName,
                postedAt = postedAt,
                title = title,
                text = text,
                bigText = bigText,
                merchant = parsed.merchant,
                amount = parsed.amount,
                currency = parsed.currency,
                card = parsed.card,
                notificationKey = notificationKey,
                createdAt = clock(),
            ),
        )
        if (id > 0) {
            val matchedReceipt = dao.match(id)
            val matched = matchedReceipt != null
            if (matchedReceipt != null) {
                onLinked(matchedReceipt, parsed.card)
                notifyIfUnusual(id)
            }
            if (!matched) dao.payment(id)?.let { reminders.show(it) }
            // Close the Wallet notification: always (if set), or because the receipt is already here.
            if (notificationKey != null && (settings.closeWalletAlways || (matched && settings.closeWalletWhenMatched))) {
                closeNotification(notificationKey)
            }
        }
        return true
    }

    /**
     * A payment another app told about (a Booking.com email, the end of an AnyGo rental...) becomes an
     * expense by itself: its name, amount and time, the source's category (or my rule for that name),
     * the default account. What the notification said is kept (without secrets). The same payment seen
     * again (re-shown, or in two mail apps) makes nothing new, even if the expense was deleted.
     * Once the expense is safely stored (now or before), the app's notification is closed if so set.
     * Returns the new expense's id, or null.
     */
    suspend fun onAppNotification(
        packageName: String, at: Long, title: String?, text: String?, notificationKey: String? = null,
    ): Long? = appLock.withLock { addAppPayment(packageName, at, title, text, notificationKey) }

    /**
     * One at a time: on reconnecting, Grab's charge and its email are seen at the same moment, and both
     * would find no expense for the booking yet.
     */
    private val appLock = Mutex()

    /**
     * Once at start: a booking that got two expenses (Grab's charge and its email at the same moment,
     * before [appLock]) keeps the email's one; the other goes to Trash.
     */
    suspend fun mergeAppDuplicates() = appLock.withLock {
        // Grab emails read before the parser knew a ride's service or a glued "Booking ID" line: their
        // booking and name, read again from the stored email.
        for (e in dao.grabEmailExpenses()) {
            val p = AppPayments.GrabEmails.parse(null, e.raw, 0) ?: continue
            if (p.key != e.key && p.key != "grab:0") dao.setRawKey(e.id, p.key)
            if (e.name == "Grab" && p.name != "Grab") {
                val normalized = dev.anton.finance.fiscal.ItemNames.normalize(p.name)
                dao.renameAppItem(e.id, p.name, normalized, null, CategorySource.AUTO.name)
                dao.renameEmailExpense(e.id, p.name)
            }
        }
        val twins = dao.appEmailTwins()
        twins.forEach { dao.trashReceipt(it, clock()) }
        if (twins.isNotEmpty()) matchAll()
    }

    private suspend fun addAppPayment(
        packageName: String, at: Long, title: String?, text: String?, notificationKey: String?,
    ): Long? {
        val p = AppPayments.parse(packageName, title, text, at, settings) ?: return null
        val close = { if (notificationKey != null && settings.closeAppNotifications) closeNotification(notificationKey) }
        val existing = dao.emailExpense(p.key, p.amount, p.currency)
        if (existing != null) {
            // Grab's charge came first; its e-receipt now tells what it was.
            if (!p.provisional && dao.receiptSource(existing) == ReceiptSource.APP.name) {
                startersReady()
                val normalized = dev.anton.finance.fiscal.ItemNames.normalize(p.name)
                val mine = dao.ruleFor(normalized)
                val categoryId = mine ?: p.categoryKeys.firstNotNullOfOrNull { dao.categoryIdByKey(it) }
                dao.completeAppExpense(
                    existing, p.source.name, p.name, normalized, categoryId,
                    if (mine != null) CategorySource.RULE.name else CategorySource.AUTO.name, p.raw,
                )
            }
            close(); return null
        }
        startersReady()
        val normalized = dev.anton.finance.fiscal.ItemNames.normalize(p.name)
        val mine = dao.ruleFor(normalized)
        val categoryId = mine ?: p.categoryKeys.firstNotNullOfOrNull { dao.categoryIdByKey(it) }
        val receipt = ReceiptEntity(
            source = p.source,
            type = ReceiptType.SALE,
            status = ReceiptStatus.MANUAL,
            issuedAt = at,
            totalAmount = p.amount,
            currency = p.currency,
            note = p.name,
            accountId = dao.defaultAccountId(),
            createdAt = clock(),
        )
        val item = ItemEntity(
            receiptId = 0,
            position = 0,
            name = p.name,
            normalizedName = normalized,
            quantity = 1000,
            unitPrice = p.amount,
            totalAmount = p.amount,
            categoryId = categoryId,
            categorySource = if (categoryId == null) null else if (mine != null) CategorySource.RULE else CategorySource.AUTO,
        )
        val raw = dev.anton.finance.data.db.RawReceiptEntity(receiptId = 0, qrUrl = p.key, responseBody = p.raw, fetchedAt = at)
        val id = dao.insertEmailExpense(receipt, item, raw)
        close()
        // A card payment caught from Google Wallet for this charge now has its expense.
        matchAll()
        reminders.showAppPaymentAdded(id, p.name, p.amount, p.currency)
        return id
    }

    /**
     * The same payment got a (usually better) merchant name: "PIETRA VRACAR" -> "Pietra Pizzeria & Cocktail Bar".
     * The payment takes it; a "no receipt" expense made from it is renamed and, unless I chose its
     * category myself (a rule for the merchant), gets the category guessed from the new name.
     * A reminder still on screen is refreshed with the new name.
     */
    private suspend fun takeBetterName(original: WalletPaymentEntity, newName: String?) {
        val name = newName?.trim().orEmpty()
        if (name.isEmpty() || name == original.merchant) return
        // Guess before renaming, or the payment's own expense would "teach" its old category back.
        val better = original.receiptId?.let { guessCategory(name) }
        dao.setMerchant(original.id, name)
        original.receiptId?.let { receiptId ->
            val chosenByMe = original.merchant?.let { dao.ruleFor(MerchantCategories.rulePattern(it)) } != null
            dao.renameWalletReceipt(receiptId, name)
            dao.renameWalletItem(receiptId, name, MerchantCategories.rulePattern(name))
            if (!chosenByMe && better != null) dao.setWalletCategory(receiptId, better)
        }
        if (original.status == PaymentStatus.UNMATCHED) dao.payment(original.id)?.let { reminders.show(it) }
    }

    /**
     * Once at start: payments saved twice before this was handled become one (the first keeps the
     * link to a receipt, whichever of the two had it, and the better name; the later one is DUPLICATE).
     */
    suspend fun mergeDuplicates() {
        val kept = mutableListOf<WalletPaymentEntity>()
        for (p in dao.paymentsWithKeys()) {
            val original = kept.firstOrNull {
                it.notificationKey == p.notificationKey && it.amount == p.amount && it.currency == p.currency &&
                    kotlin.math.abs(it.postedAt - p.postedAt) <= WalletDao.SAME_TRANSACTION_MS
            }
            if (original == null) { kept += p; continue }
            var first = original
            if (original.receiptId == null && p.receiptId != null) {
                dao.setStatus(original.id, p.status, p.receiptId)
                first = original.copy(status = p.status, receiptId = p.receiptId)
                kept[kept.indexOf(original)] = first
            }
            dao.setStatus(p.id, PaymentStatus.DUPLICATE, null)
            reminders.cancel(p.id)
            takeBetterName(first, p.merchant)
            dao.payment(first.id)?.let { kept[kept.indexOf(first)] = it }
        }
    }

    /** After a receipt was downloaded or added: link waiting payments and clear their reminders. */
    suspend fun matchAll() {
        dao.matchAll().forEach { done(it, automatic = true) }
    }

    /** Payment has its receipt: our reminder goes away, and the Wallet one too if so set. */
    private suspend fun done(paymentId: Long, automatic: Boolean = false) {
        reminders.cancel(paymentId)
        val p = dao.payment(paymentId) ?: return
        p.receiptId?.let { onLinked(it, p.card) }
        if (settings.closeWalletWhenMatched) p.notificationKey?.let(closeNotification)
        if (automatic) notifyIfUnusual(paymentId)
    }

    /**
     * Linked by itself, but not the plain way (same amount, minutes apart): the card paid only part of the
     * receipt (the rest in credits or a voucher), or the receipt came long after the payment (delivery).
     * Tells me, so a wrong link can be noticed.
     */
    private suspend fun notifyIfUnusual(paymentId: Long) {
        val p = dao.payment(paymentId) ?: return
        val receiptId = p.receiptId ?: return
        val amount = p.amount ?: return
        val r = dao.receiptBrief(receiptId) ?: return
        val unusual = unusualLink(amount, p.postedAt, r) ?: return
        val name = dev.anton.finance.util.ShopNames.clean(r.storeName) ?: r.note ?: p.merchant ?: p.title.orEmpty()
        reminders.showUnusualLink(receiptId, name, unusual)
    }

    data class NoReceiptResult(val receiptId: Long, val categoryName: String, val amount: Long, val currency: String)

    /**
     * "I have no receipt": the payment becomes an expense in a guessed category.
     * Guess order: my rule for this merchant -> category of earlier receipts from this merchant ->
     * merchant dictionary -> Other. Correcting the category later creates a rule for the merchant.
     */
    suspend fun addWithoutReceipt(paymentId: Long): NoReceiptResult? {
        val p = dao.payment(paymentId) ?: return null
        if (p.status != PaymentStatus.UNMATCHED || p.amount == null || p.currency == null) return null
        val merchant = p.merchant ?: p.title.orEmpty()
        val categoryId = guessCategory(merchant) ?: return null
        val receipt = ReceiptEntity(
            source = ReceiptSource.WALLET,
            type = ReceiptType.SALE,
            status = ReceiptStatus.MANUAL,
            issuedAt = p.postedAt,
            totalAmount = p.amount,
            currency = p.currency,
            note = merchant.ifEmpty { null },
            createdAt = clock(),
        )
        val item = ItemEntity(
            receiptId = 0,
            position = 0,
            name = merchant.ifEmpty { "Card payment" },
            normalizedName = MerchantCategories.rulePattern(merchant),
            quantity = 1000,
            unitPrice = p.amount,
            totalAmount = p.amount,
            categoryId = categoryId,
            categorySource = CategorySource.RULE,
        )
        val receiptId = receiptDao.insertManual(receipt, item)
        dao.setStatus(paymentId, PaymentStatus.MATCHED, receiptId)
        done(paymentId)
        return NoReceiptResult(receiptId, dao.categoryName(categoryId).orEmpty(), p.amount, p.currency)
    }

    internal suspend fun guessCategory(merchant: String): Long? {
        dao.ruleFor(MerchantCategories.rulePattern(merchant))?.let { return it }
        val norm = MerchantCategories.normalize(merchant)
        if (norm.isNotEmpty()) {
            val receipts = dao.linkedReceipts()
                .filter { it.merchant != null && MerchantCategories.normalize(it.merchant) == norm }
                .map { it.receiptId }
            if (receipts.isNotEmpty()) dao.topCategory(receipts)?.let { return it }
        }
        MerchantCategories.guessName(merchant)?.let { name -> dao.categoryIdByName(name)?.let { return it } }
        return dao.categoryIdByName("Other")
    }

    suspend fun ignore(id: Long) {
        dao.setStatus(id, PaymentStatus.IGNORED, null)
        reminders.cancel(id)
    }

    suspend fun unignore(id: Long) {
        dao.setStatus(id, PaymentStatus.UNMATCHED, null)
        dao.match(id)
    }

    suspend fun linkToReceipt(id: Long, receiptId: Long) {
        dao.setStatus(id, PaymentStatus.MATCHED, receiptId)
        done(id)
    }

    companion object {
        const val WALLET_PACKAGE = "com.google.android.apps.walletnfcrel"

        fun isWallet(sbn: StatusBarNotification) = sbn.packageName == WALLET_PACKAGE
    }
}

/** How a link of a card payment to a receipt was not the plain one. */
data class UnusualLink(
    val card: Long,
    /** Paid otherwise (Wolt credits, a voucher); 0 if the card paid all of it. */
    val rest: Long,
    val total: Long,
    val currency: String,
    /** Minutes between the payment and the receipt, if more than the usual match window. */
    val minutesApart: Long?,
)

fun unusualLink(cardAmount: Long, paidAt: Long, r: ReceiptBrief): UnusualLink? {
    val total = r.totalAmount ?: return null
    val rest = (total - cardAmount).coerceAtLeast(0)
    val apart = kotlin.math.abs(r.at - paidAt)
    val minutes = (apart / 60_000).takeIf { apart > dev.anton.finance.data.db.WalletDao.MATCH_WINDOW_MS }
    if (rest == 0L && minutes == null) return null
    return UnusualLink(cardAmount, rest, total, r.currency, minutes)
}
