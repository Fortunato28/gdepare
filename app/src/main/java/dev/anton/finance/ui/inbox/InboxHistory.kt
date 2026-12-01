package dev.anton.finance.ui.inbox

import dev.anton.finance.data.db.PaymentStatus
import dev.anton.finance.data.db.ReceiptListRow
import dev.anton.finance.data.db.ReceiptSource
import dev.anton.finance.data.db.WalletPaymentEntity
import dev.anton.finance.news.NewsMessage
import dev.anton.finance.util.Time
import java.time.LocalDate
import java.time.LocalTime

/** One thing that was in the Inbox (or was handled by itself) and is done now. */
data class HistoryEntry(
    val at: Long,
    val kind: Kind,
    val title: String,
    val detail: String? = null,
    val amount: Long? = null,
    val currency: String? = null,
    val receiptId: Long? = null,
    val unread: Boolean = false,
) {
    enum class Kind {
        /** Card payment linked to its receipt. */
        PAYMENT_LINKED,
        /** Card payment that became an expense without a receipt. */
        PAYMENT_NO_RECEIPT,
        /** Card payment I said needs no receipt. */
        PAYMENT_IGNORED,
        /** Expense added by itself from a payment email (Booking.com). */
        ADDED_EMAIL,
        /** Expense added by itself from another app's notification (AnyGo). */
        ADDED_APP,
        /** Expense added by a recurring expense. */
        ADDED_RECURRING,
        /** Message from the developer. */
        NEWS,
    }
}

/** Inbox history: everything handled, newest first. Open items stay in the Inbox itself. */
object InboxHistory {
    fun build(
        payments: List<WalletPaymentEntity>,
        receipts: List<ReceiptListRow>,
        news: List<NewsMessage>,
        unreadNews: Set<String>,
    ): List<HistoryEntry> {
        val bySource = receipts.associateBy { it.id }
        val out = mutableListOf<HistoryEntry>()
        payments.forEach { p ->
            val kind = when (p.status) {
                PaymentStatus.MATCHED ->
                    if (p.receiptId?.let { bySource[it] }?.source == ReceiptSource.WALLET) HistoryEntry.Kind.PAYMENT_NO_RECEIPT
                    else HistoryEntry.Kind.PAYMENT_LINKED
                PaymentStatus.IGNORED -> HistoryEntry.Kind.PAYMENT_IGNORED
                else -> return@forEach
            }
            out += HistoryEntry(
                at = p.postedAt, kind = kind, title = p.merchant ?: p.title.orEmpty(), detail = p.card,
                amount = p.amount, currency = p.currency, receiptId = p.receiptId,
            )
        }
        receipts.forEach { r ->
            val kind = when (r.source) {
                ReceiptSource.EMAIL -> HistoryEntry.Kind.ADDED_EMAIL
                ReceiptSource.APP -> HistoryEntry.Kind.ADDED_APP
                ReceiptSource.RECURRING -> HistoryEntry.Kind.ADDED_RECURRING
                else -> return@forEach
            }
            out += HistoryEntry(
                at = r.occurredAt, kind = kind, title = r.note ?: r.storeName ?: r.categoryName.orEmpty(),
                detail = r.categoryName, amount = r.totalAmount, currency = r.currency, receiptId = r.id,
            )
        }
        news.forEach { m ->
            val day = runCatching { LocalDate.parse(m.date.take(10)) }.getOrNull() ?: return@forEach
            out += HistoryEntry(
                at = Time.toEpochMillis(day, LocalTime.NOON), kind = HistoryEntry.Kind.NEWS, title = m.title,
                detail = m.text, unread = m.id in unreadNews,
            )
        }
        return out.sortedByDescending { it.at }
    }
}
