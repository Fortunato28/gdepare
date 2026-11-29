package dev.anton.finance.wallet

import android.service.notification.StatusBarNotification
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
    ): Boolean {
        val parsed = WalletNotificationParser.parse(title, bigText ?: text)
            ?: WalletNotificationParser.parse(title, text)
            ?: return false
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
            if (matchedReceipt != null) onLinked(matchedReceipt, parsed.card)
            if (!matched) dao.payment(id)?.let { reminders.show(it) }
            // Close the Wallet notification: always (if set), or because the receipt is already here.
            if (notificationKey != null && (settings.closeWalletAlways || (matched && settings.closeWalletWhenMatched))) {
                closeNotification(notificationKey)
            }
        }
        return true
    }

    /** After a receipt was downloaded or added: link waiting payments and clear their reminders. */
    suspend fun matchAll() {
        dao.matchAll().forEach { done(it) }
    }

    /** Payment has its receipt: our reminder goes away, and the Wallet one too if so set. */
    private suspend fun done(paymentId: Long) {
        reminders.cancel(paymentId)
        val p = dao.payment(paymentId) ?: return
        p.receiptId?.let { onLinked(it, p.card) }
        if (settings.closeWalletWhenMatched) p.notificationKey?.let(closeNotification)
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
