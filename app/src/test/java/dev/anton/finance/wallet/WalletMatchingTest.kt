package dev.anton.finance.wallet

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.anton.finance.data.db.FinanceDatabase
import dev.anton.finance.data.db.PaymentStatus
import dev.anton.finance.data.db.RawReceiptEntity
import dev.anton.finance.data.db.ReceiptEntity
import dev.anton.finance.data.db.ReceiptSource
import dev.anton.finance.data.db.ReceiptStatus
import dev.anton.finance.fiscal.FiscalReceiptParser
import java.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class WalletMatchingTest {
    private lateinit var db: FinanceDatabase
    private lateinit var repo: WalletRepository
    private lateinit var settings: AppSettings
    private val closed = mutableListOf<String>()
    private val maxi = javaClass.classLoader!!.getResource("receipts/maxi_sample.json")!!.readText()
    // Maxi fiscal time 2026-11-28T15:01:43Z; card notification ~1 minute earlier.
    private val notifiedAt = Instant.parse("2026-11-28T15:00:38Z").toEpochMilli()

    @Before
    fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()
        db = Room.inMemoryDatabaseBuilder(ctx, FinanceDatabase::class.java).allowMainThreadQueries().build()
        settings = AppSettings(ctx)
        repo = WalletRepository(
            db.walletDao(), db.receiptDao(), PaymentReminders(ctx, settings), settings,
            closeNotification = { closed += it }, clock = { 1 },
        )
    }

    @After
    fun tearDown() = db.close()

    private fun notify(text: String, at: Long = notifiedAt, title: String = "MAXI 272", key: String? = "k-$at-$text") = runBlocking {
        repo.onNotification(WalletRepository.WALLET_PACKAGE, at, title, text, null, key)
    }

    private fun fetchedMaxi(): Long = runBlocking {
        val id = db.captureDao().insertReceipt(ReceiptEntity(source = ReceiptSource.CAMERA, status = ReceiptStatus.PENDING, createdAt = 1))
        val raw = db.captureDao().insertRaw(RawReceiptEntity(receiptId = id, qrUrl = "https://suf.purs.gov.rs/v/?vl=x"))
        db.fetchDao().applyFetched(id, raw, 200, maxi, FiscalReceiptParser.parse(maxi), 1, 2)
        id
    }

    @Test
    fun paymentBeforeReceiptIsMatchedWhenReceiptArrives() = runBlocking {
        assertEquals(true, notify("RSD 3,078.88 with TBC CARD VISA GOLD ••4821"))
        val payment = db.walletDao().unmatchedIds().single()

        val receipt = fetchedMaxi()
        repo.matchAll()

        val p = db.walletDao().payment(payment)!!
        assertEquals(PaymentStatus.MATCHED, p.status)
        assertEquals(receipt, p.receiptId)
    }

    @Test
    fun receiptBeforePaymentMatchesImmediately() = runBlocking {
        val receipt = fetchedMaxi()
        notify("RSD 3,078.88 with TBC CARD VISA GOLD ••4821")
        val p = db.walletDao().payment(1)!!
        assertEquals(receipt, p.receiptId)
    }

    @Test
    fun differentAmountOrFarTimeStaysUnmatched() = runBlocking {
        fetchedMaxi()
        notify("RSD 3,078.00 with Visa")
        notify("RSD 3,078.88 with Visa", at = notifiedAt + 3 * 3600_000L)
        assertEquals(2, db.walletDao().unmatchedIds().size)
    }

    @Test
    fun sameNotificationTwiceIsStoredOnce() = runBlocking {
        notify("RSD 100.00 with Visa")
        notify("RSD 100.00 with Visa")
        assertEquals(1, db.walletDao().unmatchedIds().size)
    }

    @Test
    fun nonPaymentIsNotStored() = runBlocking {
        assertEquals(false, notify("Your card is ready", title = "Google Wallet"))
        assertEquals(0, db.walletDao().unmatchedIds().size)
    }

    @Test
    fun walletNotificationClosedOnlyWhenReceiptAlreadyAdded() = runBlocking {
        notify("RSD 3,078.88 with Visa", key = "first")
        assertEquals(emptyList<String>(), closed) // no receipt yet: Wallet notification stays
        fetchedMaxi()
        repo.matchAll()
        assertEquals(listOf("first"), closed) // receipt arrived: now it is closed
    }

    @Test
    fun closeAlwaysSetting() = runBlocking {
        settings.closeWalletAlways = true
        notify("RSD 10.00 with Visa", key = "x")
        assertEquals(listOf("x"), closed)
        settings.closeWalletAlways = false
    }

    private fun categoryNamed(name: String, parent: Long? = null): Long = runBlocking {
        db.categoryDao().insert(dev.anton.finance.data.db.CategoryEntity(name = name, parentId = parent))
    }

    private fun categoryOfReceipt(id: Long): Long? = runBlocking {
        db.captureDao().observeItems(id).first().single().categoryId
    }

    @Test
    fun noReceiptGuessesFromDictionaryThenLearns() = runBlocking {
        val groceries = categoryNamed("Groceries")
        val home = categoryNamed("Home")
        categoryNamed("Other")
        notify("RSD 500.00 with Visa", title = "MAXI 105")
        val r = repo.addWithoutReceipt(1)!!
        assertEquals("Groceries", r.categoryName)
        assertEquals(groceries, categoryOfReceipt(r.receiptId))
        assertEquals(PaymentStatus.MATCHED, db.walletDao().payment(1)!!.status)
        assertEquals(dev.anton.finance.data.db.ReceiptSource.WALLET, db.captureDao().receipt(r.receiptId)!!.source)

        // I correct it once -> a rule for this merchant; the next payment there follows it.
        val itemId = db.captureDao().observeItems(r.receiptId).first().single().id
        db.categorizeDao().setItemCategory(itemId, home, 5)
        notify("RSD 700.00 with Visa", title = "Maxi 272", at = notifiedAt + 86_400_000L)
        assertEquals("Home", repo.addWithoutReceipt(2)!!.categoryName)
    }

    @Test
    fun noReceiptUsesEarlierReceiptsOfSameShopAndFallsBackToOther() = runBlocking {
        categoryNamed("Other")
        val sport = categoryNamed("Sports nutrition")
        // earlier: payment at "D SPORT 12" matched to a receipt whose item is sports nutrition
        notify("RSD 2,190.00 with Visa", title = "D SPORT 12")
        val rid = db.captureDao().insertReceipt(
            dev.anton.finance.data.db.ReceiptEntity(source = dev.anton.finance.data.db.ReceiptSource.CAMERA,
                status = ReceiptStatus.FETCHED, createdAt = 1),
        )
        db.receiptDao().insertItem(dev.anton.finance.data.db.ItemEntity(receiptId = rid, position = 0, name = "Creatine",
            quantity = 1000, unitPrice = 219000, totalAmount = 219000, categoryId = sport))
        repo.linkToReceipt(1, rid)

        notify("RSD 990.00 with Visa", title = "D SPORT 7", at = notifiedAt + 1000)
        assertEquals("Sports nutrition", repo.addWithoutReceipt(2)!!.categoryName)

        notify("RSD 50.00 with Visa", title = "XYZ UNKNOWN", at = notifiedAt + 2000)
        assertEquals("Other", repo.addWithoutReceipt(3)!!.categoryName)
    }

    @Test
    fun ignoredPaymentIsNotMatched() = runBlocking {
        notify("RSD 3,078.88 with Visa")
        repo.ignore(1)
        fetchedMaxi()
        repo.matchAll()
        assertNull(db.walletDao().payment(1)!!.receiptId)
        assertEquals(PaymentStatus.IGNORED, db.walletDao().payment(1)!!.status)
    }
}
