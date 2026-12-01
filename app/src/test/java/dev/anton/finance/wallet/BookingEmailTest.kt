package dev.anton.finance.wallet

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.anton.finance.data.db.CategorySource
import dev.anton.finance.data.db.FinanceDatabase
import dev.anton.finance.data.db.PaymentStatus
import dev.anton.finance.data.db.ReceiptSource
import dev.anton.finance.data.db.Seed
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** A Booking.com "Payment successful" email in Gmail's notification becomes an expense, once. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class BookingEmailTest {
    // As Gmail shows it (made-up numbers), preview padded with invisible characters.
    private val pad = " ‌".repeat(40)
    private val email = """Payment successful
$pad
Confirmation: 1234567890
PIN: 4321 (Confidential)
Payment successful
Hi Guest,
We received your payment for your booking at Sea View Hotel and Residence.
Payment info
________________________________
Total cost
THB 62,325
Total paid
THB 62,325
Your payment details
Other taxes or fees may be charged by the property during your stay.Booking.com
Oosterdokskade 163
1011 DL Amsterdam
The Netherlands"""

    @Test
    fun parsesWhatWasPaid() {
        val p = BookingEmailParser.parse("Booking.com", email)!!
        assertEquals("1234567890", p.confirmation)
        assertEquals("Sea View Hotel and Residence", p.property)
        assertEquals(6_232_500L, p.amount)
        assertEquals("THB", p.currency)
    }

    @Test
    fun onlyThePaidPartCounts() {
        // Paid part now: the rest at the property.
        val partly = email.replace("Total paid\nTHB 62,325", "Total paid\n€ 120.50")
        assertEquals(12_050L, BookingEmailParser.parse("Booking.com", partly)!!.amount)
        // Not a payment: a booking confirmation, a refund, someone else's email.
        assertNull(BookingEmailParser.parse("Booking.com", "Your booking is confirmed\nConfirmation: 1234567890\nTotal price THB 5,000"))
        assertNull(BookingEmailParser.parse("Booking.com", email.replace("We received your payment", "We sent your refund").replace("Payment successful", "Refund")))
        assertNull(BookingEmailParser.parse("Mom", "Payment successful, total paid RSD 100, confirmation 1234567"))
        assertNull(BookingEmailParser.parse("Booking.com", email.replace(Regex("Total paid\\n.*"), "")))
    }

    @Test
    fun pinIsNeverKept() {
        val kept = BookingEmailParser.storable("Booking.com", email)
        assertFalse(kept, "4321" in kept)
        assertTrue("1234567890" in kept)
        assertFalse("‌" in kept)
    }

    private lateinit var db: FinanceDatabase
    private lateinit var repo: WalletRepository
    private lateinit var settings: AppSettings
    private val closed = mutableListOf<String>()

    @Before
    fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()
        db = Room.inMemoryDatabaseBuilder(ctx, FinanceDatabase::class.java).allowMainThreadQueries().build()
        Seed.seedAll(db.openHelper.writableDatabase)
        settings = AppSettings(ctx).apply { readBookingEmails = true }
        repo = WalletRepository(db.walletDao(), db.receiptDao(), PaymentReminders(ctx, settings), settings, closeNotification = { closed += it }, clock = { 1 })
    }

    @After
    fun tearDown() = db.close()

    private fun query(sql: String) = db.openHelper.readableDatabase.query(sql).use { c ->
        c.moveToFirst()
        (0 until c.columnCount).map { if (c.isNull(it)) null else c.getString(it) }
    }

    @Test
    fun becomesAnExpenseOnce_andTakesTheCardPayment() = runBlocking {
        val at = 1_796_058_290_645L
        // The card payment for it, caught from Google Wallet a minute earlier.
        repo.onNotification(WalletRepository.WALLET_PACKAGE, at - 60_000, "BOOKING.COM", "THB 62,325.00 with TBC CARD ••4821", null, "w1")

        val id = repo.onAppNotification("com.google.android.gm", at, "Booking.com", email)
        assertNotNull(id)
        val (source, total, currency, note, issuedAt) =
            query("SELECT source, totalAmount, currency, note, issuedAt FROM receipts WHERE id = $id")
        val account = query("SELECT accountId FROM receipts WHERE id = $id")[0]
        assertEquals(ReceiptSource.EMAIL.name, source)
        assertEquals("6232500", total)
        assertEquals("THB", currency)
        assertEquals("Sea View Hotel and Residence", note)
        assertEquals(at.toString(), issuedAt)
        assertNotNull("default account", account)
        val (key, catSource) = query("SELECT c.stableKey, i.categorySource FROM items i JOIN categories c ON c.id = i.categoryId WHERE i.receiptId = $id")
        assertEquals("travel.accommodation", key)
        assertEquals(CategorySource.AUTO.name, catSource)
        val raw = query("SELECT qrUrl, responseBody FROM raw_receipts WHERE receiptId = $id")
        assertEquals("booking:1234567890", raw[0])
        assertFalse("4321" in raw[1]!!)
        val payment = db.walletDao().observeAll().first().single()
        assertEquals(PaymentStatus.MATCHED, payment.status)
        assertEquals(id, payment.receiptId)

        // Shown again (or in a second mail app), even after being deleted: nothing new.
        db.openHelper.writableDatabase.execSQL("UPDATE receipts SET deletedAt = 5 WHERE id = $id")
        assertNull(repo.onAppNotification("com.google.android.gm", at + 1000, "Booking.com", email))
        assertEquals("1", query("SELECT COUNT(*) FROM receipts")[0])

        // Switched off: emails are not read.
        settings.readBookingEmails = false
        assertNull(repo.onAppNotification("com.google.android.gm", at, "Booking.com", email.replace("1234567890", "1111111111")))
        settings.readBookingEmails = true
    }

    @Test
    fun anyGoRentalBecomesCarRental() = runBlocking {
        val at = 1_796_164_312_186L
        val text = "Rent is over. Total: 1680.00 rsd. Promo code for friends: ABC123."
        // Another app's notification with the same text is not AnyGo's.
        assertNull(repo.onAppNotification("com.example.other", at, null, text))
        val id = repo.onAppNotification("anygo.ct.ms", at, null, text)
        assertNotNull(id)
        val (source, total, currency, note) = query("SELECT source, totalAmount, currency, note FROM receipts WHERE id = $id")
        assertEquals(ReceiptSource.APP.name, source)
        assertEquals("168000", total)
        assertEquals("RSD", currency)
        assertEquals("AnyGo", note)
        val (key, name) = query("SELECT c.stableKey, c.name FROM items i JOIN categories c ON c.id = i.categoryId WHERE i.receiptId = $id")
        assertEquals("transport.car_rental", key)
        assertEquals("Car rental", name)
        // The same notification again: nothing new, and it is closed once saved.
        assertNull(repo.onAppNotification("anygo.ct.ms", at, null, text, "k1"))
        assertEquals(listOf("k1"), closed)
        settings.closeAppNotifications = false
        assertNull(repo.onAppNotification("anygo.ct.ms", at, null, text, "k2"))
        assertEquals(listOf("k1"), closed)
        settings.closeAppNotifications = true
        // The next rental (another time): a new expense.
        assertNotNull(repo.onAppNotification("anygo.ct.ms", at + 86_400_000, null, "Rent is over. Total: 920 rsd."))
        // Not the end of a rental.
        assertNull(repo.onAppNotification("anygo.ct.ms", at, null, "Your car is booked for 15 minutes for free."))
        settings.readAnyGo = false
        assertNull(repo.onAppNotification("anygo.ct.ms", at + 2 * 86_400_000, null, text))
        settings.readAnyGo = true
    }
}
