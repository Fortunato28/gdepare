package dev.anton.finance.ui.inbox

import dev.anton.finance.data.db.PaymentStatus
import dev.anton.finance.data.db.ReceiptListRow
import dev.anton.finance.data.db.ReceiptSource
import dev.anton.finance.data.db.ReceiptStatus
import dev.anton.finance.data.db.ReceiptType
import dev.anton.finance.data.db.WalletPaymentEntity
import dev.anton.finance.news.NewsMessage
import org.junit.Assert.assertEquals
import org.junit.Test

/** Inbox history: handled card payments, expenses added by themselves and all news, newest first; open items stay out. */
class InboxHistoryTest {
    private fun payment(id: Long, at: Long, status: PaymentStatus, receiptId: Long? = null) = WalletPaymentEntity(
        id = id, packageName = "wallet", postedAt = at, title = "SHOP $id", text = null, bigText = null,
        merchant = "SHOP $id", amount = 100, currency = "RSD", card = "VISA ••4821", status = status, receiptId = receiptId, createdAt = at,
    )

    private fun receipt(id: Long, at: Long, source: ReceiptSource) = ReceiptListRow(
        id = id, source = source, type = ReceiptType.SALE, status = ReceiptStatus.MANUAL, totalAmount = 500, currency = "RSD",
        occurredAt = at, note = "R $id", storeName = null, merchantName = null, categoryName = "Cat", categoryColor = null,
        categoryIcon = null, itemCount = 1, photoCount = 0,
    )

    @Test
    fun handledThingsNewestFirst() {
        val day = 86_400_000L
        val entries = InboxHistory.build(
            payments = listOf(
                payment(1, 10 * day, PaymentStatus.MATCHED, receiptId = 11),
                payment(2, 11 * day, PaymentStatus.MATCHED, receiptId = 12),
                payment(3, 12 * day, PaymentStatus.IGNORED),
                payment(4, 13 * day, PaymentStatus.UNMATCHED), // still in the Inbox
                payment(5, 13 * day, PaymentStatus.DUPLICATE), // not a payment of its own
            ),
            receipts = listOf(
                receipt(11, 10 * day, ReceiptSource.CAMERA),
                receipt(12, 11 * day, ReceiptSource.WALLET),
                receipt(13, 14 * day, ReceiptSource.APP),
                receipt(14, 15 * day, ReceiptSource.EMAIL),
                receipt(15, 9 * day, ReceiptSource.RECURRING),
                receipt(16, 16 * day, ReceiptSource.MANUAL), // typed by hand: not news to anyone
            ),
            news = listOf(NewsMessage("n1", "1970-01-03", "Hello", "Text", null), NewsMessage("n2", "1970-01-20", "Update", "More", null)),
            unreadNews = setOf("n2"),
        )
        assertEquals(
            listOf(
                HistoryEntry.Kind.NEWS, HistoryEntry.Kind.ADDED_EMAIL, HistoryEntry.Kind.ADDED_APP, HistoryEntry.Kind.PAYMENT_IGNORED,
                HistoryEntry.Kind.PAYMENT_NO_RECEIPT, HistoryEntry.Kind.PAYMENT_LINKED, HistoryEntry.Kind.ADDED_RECURRING, HistoryEntry.Kind.NEWS,
            ),
            entries.map { it.kind },
        )
        assertEquals(listOf(true, false), entries.filter { it.kind == HistoryEntry.Kind.NEWS }.map { it.unread })
        assertEquals(11L, entries.first { it.kind == HistoryEntry.Kind.PAYMENT_LINKED }.receiptId)
    }
}
