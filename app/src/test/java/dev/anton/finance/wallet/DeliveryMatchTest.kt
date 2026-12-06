package dev.anton.finance.wallet

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.anton.finance.autocat.ShopKind
import dev.anton.finance.data.db.FinanceDatabase
import dev.anton.finance.data.db.PaymentStatus
import dev.anton.finance.data.db.ReceiptShopNames
import dev.anton.finance.data.db.Seed
import dev.anton.finance.fiscal.FiscalReceiptParser
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * A Wolt Market order: the card is charged when ordering, the tax office receipt is printed on delivery
 * (hours later), and Wolt credits may pay part of it (a voucher on the receipt).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class DeliveryMatchTest {
    private lateinit var db: FinanceDatabase
    private lateinit var repo: WalletRepository
    private val hour = 3_600_000L
    private val at = 1_796_445_039_000L

    @Before
    fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()
        db = Room.inMemoryDatabaseBuilder(ctx, FinanceDatabase::class.java).allowMainThreadQueries().build()
        Seed.seedAll(db.openHelper.writableDatabase)
        val settings = AppSettings(ctx)
        repo = WalletRepository(db.walletDao(), db.receiptDao(), PaymentReminders(ctx, settings), settings, closeNotification = {}, clock = { 1 })
        db.openHelper.writableDatabase.execSQL(
            "INSERT INTO merchants (id, pib, name) VALUES (1, '100000001', 'Wolt Services d.o.o.'), (2, '100000002', 'Some Shop d.o.o.')",
        )
        db.openHelper.writableDatabase.execSQL(
            "INSERT INTO stores (id, merchantId, name) VALUES (1, 1, 'Wolt market Novi Beograd'), (2, 2, 'Corner shop')",
        )
    }

    @After
    fun tearDown() = db.close()

    private fun body(vararg payments: Pair<Int, String>) = """{"invoiceRequest":{"payments":[${
        payments.joinToString(",") { (t, a) -> """{"paymentType":$t,"amount":$a}""" }
    }]}}"""

    private fun receipt(id: Long, store: Long, total: Long, issuedAt: Long, body: String) {
        val w = db.openHelper.writableDatabase
        w.execSQL("INSERT INTO receipts (id, source, type, status, currency, storeId, totalAmount, issuedAt, createdAt) VALUES ($id, 'GALLERY', 'SALE', 'FETCHED', 'RSD', $store, $total, $issuedAt, $issuedAt)")
        w.execSQL("INSERT INTO raw_receipts (receiptId, qrUrl, responseBody) VALUES ($id, 'https://suf.purs.gov.rs/v/?vl=$id', '$body')")
    }

    private suspend fun pay(amount: String, key: String, merchant: String = "Wolt doo") =
        repo.onNotification(WalletRepository.WALLET_PACKAGE, at, merchant, "RSD $amount with TBC CARD ••4821", null, key)

    private suspend fun linkOf(key: String) = db.walletDao().observeAll().first().single { it.notificationKey == key }

    @Test
    fun cardPartOfASplitPayment() {
        assertEquals(379_075L, FiscalReceiptParser.cardPartOfSplit(body(2 to "3790.75", 5 to "1799.1")))
        assertNull(FiscalReceiptParser.cardPartOfSplit(body(2 to "5589.85")))
        assertNull(FiscalReceiptParser.cardPartOfSplit(body(1 to "100")))
        assertNull(FiscalReceiptParser.cardPartOfSplit("not json"))
    }

    @Test
    fun woltCreditsPaidPart_receiptTwoHoursLater() = runBlocking {
        pay("3,790.75", "w1")
        receipt(1, 1, 558_985, at + 2 * hour, body(2 to "3790.75", 5 to "1799.1"))
        repo.matchAll()
        val p = linkOf("w1")
        assertEquals(PaymentStatus.MATCHED, p.status)
        assertEquals(1L, p.receiptId)
    }

    @Test
    fun deliveryPaidAllByCard_receiptLater() = runBlocking {
        pay("1,200.00", "w2")
        receipt(2, 1, 120_000, at + 90 * 60_000, body(2 to "1200.00"))
        repo.matchAll()
        assertEquals(2L, linkOf("w2").receiptId)
    }

    @Test
    fun ordinaryShopHoursLaterIsNotThePayment() = runBlocking {
        pay("1,200.00", "w3", merchant = "CORNER SHOP")
        receipt(3, 2, 120_000, at + 2 * hour, body(2 to "1200.00"))
        repo.matchAll()
        assertEquals(PaymentStatus.UNMATCHED, linkOf("w3").status)
    }

    @Test
    fun woltMarketIsAShop_restaurantByWoltIsARestaurant() {
        // A grocery shop run by Wolt: not food delivery (its products are groceries).
        val market = ReceiptShopNames(1, "Wolt market Novi Beograd Genex", "Wolt Services d.o.o.", "Wolt doo", null)
        assertNull(ShopKind.of(market))
        assertEquals(true, ShopKind.known(market)) // so the AI is not asked what kind of place it is
        // A restaurant's receipt, ordered through Wolt: the restaurant decides.
        assertEquals(ShopKind.RESTAURANT, ShopKind.of(ReceiptShopNames(2, "Pietra Pizzeria", "Pietra doo", "Wolt doo", null)))
        // Only Wolt known: food delivery, as before.
        assertEquals(ShopKind.DELIVERY, ShopKind.of(ReceiptShopNames(3, null, null, "Wolt doo", "Zlatna ruka")))
    }

    @Test
    fun whatIsUnusualAboutALink() {
        val brief = { total: Long, at: Long -> dev.anton.finance.data.db.ReceiptBrief(total, at, "RSD", "Wolt market", null) }
        // Plain: same amount, minutes apart.
        assertNull(unusualLink(120_000, at, brief(120_000, at + 5 * 60_000)))
        // Wolt credits paid part, receipt 2 h 11 min later.
        val u = unusualLink(379_075, at, brief(558_985, at + 131 * 60_000))!!
        assertEquals(179_910L, u.rest)
        assertEquals(131L, u.minutesApart)
        // Only late (all by card).
        assertEquals(0L, unusualLink(120_000, at, brief(120_000, at + 90 * 60_000))!!.rest)
    }
}
