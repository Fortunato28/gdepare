package dev.anton.finance.ui.inbox

import dev.anton.finance.data.db.PaymentStatus
import dev.anton.finance.data.db.ReceiptListRow
import dev.anton.finance.data.db.ReceiptSource
import dev.anton.finance.data.db.ReceiptStatus
import dev.anton.finance.data.db.ReceiptType
import dev.anton.finance.data.db.WalletPaymentEntity
import org.junit.Assert.assertEquals
import org.junit.Test

/** The number on the Inbox tab: a receipt that hasn't loaded and its card payment are one thing, not two. */
class InboxCountTest {
    private val min = 60_000L

    private fun payment(id: Long, at: Long) = WalletPaymentEntity(
        id = id, packageName = "wallet", postedAt = at, title = "SHOP", text = null, bigText = null,
        merchant = "SHOP", amount = 100, currency = "RSD", card = null, status = PaymentStatus.UNMATCHED, createdAt = at,
    )

    private fun receipt(id: Long, at: Long, total: Long? = null) = ReceiptListRow(
        id = id, source = ReceiptSource.CAMERA, type = ReceiptType.SALE, status = ReceiptStatus.FAILED, totalAmount = total,
        currency = "RSD", occurredAt = at, note = null, storeName = null, merchantName = null, categoryName = null,
        categoryColor = null, categoryIcon = null, itemCount = 0, photoCount = 1,
    )

    @Test
    fun twoReceiptsAndTheirPaymentsAreTwo() {
        // Real timing: the second payment's notification came 20 minutes after its receipt was scanned.
        val s = InboxState.of(listOf(payment(1, 100 * min), payment(2, 124 * min)), 0, listOf(receipt(10, 100 * min), receipt(11, 103 * min)))
        assertEquals(2, s.count)
        assertEquals(mapOf(10L to 1L, 11L to 2L), s.paidBy.mapValues { it.value.id })
    }

    @Test
    fun otherPaymentsStillCount() {
        // One receipt covers one payment; a payment hours away, or a receipt with a known amount, covers none.
        assertEquals(2, InboxState.of(listOf(payment(1, 100 * min), payment(2, 101 * min)), 0, listOf(receipt(10, 100 * min))).count)
        assertEquals(2, InboxState.of(listOf(payment(1, 300 * min)), 0, listOf(receipt(10, 100 * min))).count)
        assertEquals(5, InboxState.of(listOf(payment(1, 100 * min)), 3, listOf(receipt(10, 100 * min, total = 999))).count)
    }
}
