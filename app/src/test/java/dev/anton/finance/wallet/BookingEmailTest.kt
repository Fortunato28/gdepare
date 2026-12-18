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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.async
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

    // A Wolt receipt email as Gmail shows it (made-up venue and order ID); amounts carry invisible LTR marks.
    private val lrm = "\u200E"
    private val wolt = """Vaša porudžbina je isporučena: Kifla i Kafa 02.12.2026
Hvala na porudžbini, Ana!
Račun:
Kifla i Kafa
децембар 02, 2026, 15:10${" "}
ID porudžbine: 0a1b2c3d4e5f60718293a4b5
Ukupno
RSD ${lrm}1.380,00
${lrm}1.311,33
Krediti
${lrm}68,67
Podaci u vezi sa tvojom porudžbinom su prilogu imejla."""

    @Test
    fun woltOrderBecomesFoodDelivery() = runBlocking {
        val at = 1_796_220_735_089L
        // Charged when ordered, almost an hour before the email about the delivery.
        repo.onNotification(WalletRepository.WALLET_PACKAGE, at - 55 * 60_000, "Wolt doo", "RSD 1,311.33 with TBC CARD ••4821", null, "w1")
        val id = repo.onAppNotification("com.google.android.gm", at, "Wolt", wolt, "g1")
        assertNotNull(id)
        val (source, total, currency, note) = query("SELECT source, totalAmount, currency, note FROM receipts WHERE id = $id")
        assertEquals(ReceiptSource.EMAIL.name, source)
        assertEquals("131133", total) // paid with money: 1380.00 minus 68.67 of Wolt credits
        assertEquals("RSD", currency)
        assertEquals("Kifla i Kafa", note)
        assertEquals("cafes_restaurants.food_delivery", query("SELECT c.stableKey FROM items i JOIN categories c ON c.id = i.categoryId WHERE i.receiptId = $id")[0])
        assertEquals("wolt:0a1b2c3d4e5f60718293a4b5", query("SELECT qrUrl FROM raw_receipts WHERE receiptId = $id")[0])
        assertEquals(id, db.walletDao().observeAll().first().single().receiptId)
        // The same email again (a second notification of it): nothing new, closed.
        assertNull(repo.onAppNotification("com.google.android.gm", at, "Wolt", wolt, "g2"))
        assertTrue("g2" in closed)
        // No credits: the whole total.
        val noCredits = wolt.replace("0a1b2c3d4e5f60718293a4b5", "ffffeeee0000").replace(Regex("\u200E1\\.311,33\nKrediti\n\u200E68,67"), "")
        val second = repo.onAppNotification("com.google.android.gm", at + 1, "Wolt", noCredits)!!
        assertEquals("138000", query("SELECT totalAmount FROM receipts WHERE id = $second")[0])
        // Other Wolt emails (promotions) and switched off: nothing.
        assertNull(repo.onAppNotification("com.google.android.gm", at, "Wolt", "Popust 20% na sledeću porudžbinu! Ukupno\nRSD 500"))
        settings.readWoltEmails = false
        assertNull(repo.onAppNotification("com.google.android.gm", at, "Wolt", wolt.replace("0a1b", "9999")))
        settings.readWoltEmails = true
    }

    // A Grab ride receipt as Gmail shows it (made-up booking ID, passenger and places).
    private val grab = """Your Grab E-Receipt
GrabSUV (Airport)
Hope you enjoyed your ride!
Picked up on 17 December 2026
Booking ID: A-TESTBOOKING01
Total Paid
฿1,469
4.8
Compliments for driver
Breakdown
Fare
1,406
Platform Fee
20
Foreign payment fee
43
Total Paid
1,469
Passenger
Ana
Profile
PERSONAL
Paid by
4821
1,469
Got an issue? We've got your back.
Your Trip
39.76 km • 1 hour 28 mins
Grab Pick-Up Point - Airport
5:36PM
Some Hotel
7:04PM
© Grab 2026"""

    @Test
    fun grabRideBecomesTaxi() = runBlocking {
        val at = 1_797_509_066_209L
        val id = repo.onAppNotification("com.google.android.gm", at, "Grab", grab, "g1")
        assertNotNull(id)
        val (source, total, currency, note) = query("SELECT source, totalAmount, currency, note FROM receipts WHERE id = $id")
        assertEquals(ReceiptSource.EMAIL.name, source)
        assertEquals("146900", total)
        assertEquals("THB", currency)
        assertEquals("GrabSUV (Airport)", note)
        assertEquals("transport.taxi", query("SELECT c.stableKey FROM items i JOIN categories c ON c.id = i.categoryId WHERE i.receiptId = $id")[0])
        assertEquals("grab:A-TESTBOOKING01", query("SELECT qrUrl FROM raw_receipts WHERE receiptId = $id")[0])
        // Shown again: nothing new.
        assertNull(repo.onAppNotification("com.google.android.gm", at + 5000, "Grab", grab, "g2"))
        // Food and other countries' currencies.
        val food = grab.replace("GrabSUV (Airport)", "GrabFood").replace("A-TESTBOOKING01", "A-TESTFOOD0002")
            .replace("Hope you enjoyed your ride!", "Hope you enjoyed your meal!").replace("฿1,469", "RM 21.50")
        val f = repo.onAppNotification("com.google.android.gm", at + 1, "Grab", food)!!
        assertEquals(listOf("2150", "MYR"), query("SELECT totalAmount, currency FROM receipts WHERE id = $f"))
        assertEquals("cafes_restaurants.food_delivery", query("SELECT c.stableKey FROM items i JOIN categories c ON c.id = i.categoryId WHERE i.receiptId = $f")[0])
        val idr = grab.replace("A-TESTBOOKING01", "A-TESTIDR00003").replace("฿1,469", "Rp 117.500")
        val i = repo.onAppNotification("com.google.android.gm", at + 2, "Grab", idr)!!
        assertEquals(listOf("11750000", "IDR"), query("SELECT totalAmount, currency FROM receipts WHERE id = $i"))
        // A bike, its "Booking ID" glued to the service line by Gmail; Grab's charge after it adds nothing.
        val bike = grab.replace("GrabSUV (Airport)\nHope you enjoyed your ride!\nPicked up on 17 December 2026\nBooking ID: A-TESTBOOKING01", "Standard BikeBooking ID: A-TESTBIKE0005").replace("฿1,469", "฿39")
        val b = repo.onAppNotification("com.google.android.gm", at + 3, "Grab", bike)!!
        assertEquals(listOf("Grab Standard Bike", "3900"), query("SELECT note, totalAmount FROM receipts WHERE id = $b"))
        assertEquals("grab:A-TESTBIKE0005", query("SELECT qrUrl FROM raw_receipts WHERE receiptId = $b")[0])
        assertNull(repo.onAppNotification(AppPayments.GRAB_APP, at + 4, null, "Your Visa 4821 has been charged THB 39.00 for booking A-TESTBIKE0005."))
        // Saved before the parser knew it (no name, a made-up key) and the charge again: repaired at start.
        db.openHelper.writableDatabase.execSQL("UPDATE receipts SET note = 'Grab' WHERE id = $b")
        db.openHelper.writableDatabase.execSQL("UPDATE raw_receipts SET qrUrl = 'grab:123' WHERE receiptId = $b")
        val charge = repo.onAppNotification(AppPayments.GRAB_APP, at + 4, null, "Your Visa 4821 has been charged THB 39.00 for booking A-TESTBIKE0005.")!!
        repo.mergeAppDuplicates()
        assertEquals(listOf("Grab Standard Bike", null), query("SELECT note, deletedAt FROM receipts WHERE id = $b"))
        assertNotNull(query("SELECT deletedAt FROM receipts WHERE id = $charge")[0])
        // Other Grab emails (offers) and switched off: nothing.
        assertNull(repo.onAppNotification("com.google.android.gm", at, "Grab", "50% off your next ride! Use code RIDE50"))
        settings.readGrabEmails = false
        assertNull(repo.onAppNotification("com.google.android.gm", at, "Grab", grab.replace("A-TESTBOOKING01", "A-OFF00000004")))
        settings.readGrabEmails = true
    }

    // A GrabFood receipt in Thai as Gmail shows it (made-up booking, passenger and address).
    private val grabFood = """Your Grab E-Receipt
${" "}
ทานอาหารให้อร่อย!
รวม
฿ 1174
วันที่   |  เวลา
17 Dec 26 20:24 +0700
ใบเสร็จรับเงิน
รายละเอียดการเดินทาง
GrabFood
ชื่อผู้เดินทาง
Ana
รหัสการจอง
A-TESTFOOD0009
สถานที่เริ่มต้นการเดินทาง:
Pizza Place - ถนนพระอาทิตย์ขึ้น
สถานที่ปลายทาง:
1/2, Some Road, Phuket, Thailand
รูปแบบการชำระเงิน:
Visa   4821
รายละเอียด
จำนวน:
1x   Pepperoni Pizza
฿ 380
ค่าอาหาร
฿ 1140
ค่าจัดส่ง
฿ 24
รวม${"    "}
฿ 1174"""

    @Test
    fun grabFoodInThai_afterGrabsChargeNotification() = runBlocking {
        val at = 1_797_515_640_000L
        // Grab's app tells about the charge first: an expense "Grab", not yet filed.
        val id = repo.onAppNotification(AppPayments.GRAB_APP, at, null, "Your Visa 4821 has been charged THB 1,174.00 for booking A-TESTFOOD0009.", "a1")
        assertNotNull(id)
        assertEquals(listOf("APP", "117400", "THB", "Grab"), query("SELECT source, totalAmount, currency, note FROM receipts WHERE id = $id"))
        // Its e-receipt names it and files it; no second expense.
        assertNull(repo.onAppNotification("com.google.android.gm", at + 240_000, "Grab", grabFood, "g1"))
        assertEquals(listOf("EMAIL", "117400", "Pizza Place"), query("SELECT source, totalAmount, note FROM receipts WHERE id = $id"))
        assertEquals(listOf("Pizza Place", "cafes_restaurants.food_delivery"), query("SELECT i.name, c.stableKey FROM items i JOIN categories c ON c.id = i.categoryId WHERE i.receiptId = $id"))
        assertEquals("1", query("SELECT COUNT(*) FROM receipts WHERE note = 'Pizza Place' OR note = 'Grab'")[0])
        // The email alone (no charge notification) makes the expense too.
        val other = repo.onAppNotification("com.google.android.gm", at + 1, "Grab", grabFood.replace("A-TESTFOOD0009", "A-TESTFOOD0010"))!!
        assertEquals(listOf("EMAIL", "117400", "THB", "Pizza Place"), query("SELECT source, totalAmount, currency, note FROM receipts WHERE id = $other"))
        // Charge seen after the email: nothing new.
        assertNull(repo.onAppNotification(AppPayments.GRAB_APP, at + 2, null, "Your Visa 4821 has been charged THB 1,174.00 for booking A-TESTFOOD0010."))
        // Other Grab notifications: nothing.
        assertNull(repo.onAppNotification(AppPayments.GRAB_APP, at, "Grab", "Your order from Pizza Place is here!"))
    }

    @Test
    fun grabChargeAndEmailAtTheSameMoment_oneExpense() = runBlocking {
        val at = 1_797_515_640_000L
        val charge = "Your Visa 4821 has been charged THB 1,174.00 for booking A-TESTFOOD0009."
        listOf(
            async(Dispatchers.Default) { repo.onAppNotification(AppPayments.GRAB_APP, at, null, charge) },
            async(Dispatchers.Default) { repo.onAppNotification("com.google.android.gm", at, "Grab", grabFood) },
        ).awaitAll()
        assertEquals(listOf("1", "Pizza Place"), query("SELECT COUNT(*), MAX(note) FROM receipts WHERE deletedAt IS NULL"))
        // Two expenses saved before this was handled: the charge's one goes to Trash at start.
        val dup = repo.onAppNotification(AppPayments.GRAB_APP, at, null, charge.replace("0009", "0011"))!!
        db.openHelper.writableDatabase.execSQL("INSERT INTO receipts (source, type, status, issuedAt, totalAmount, currency, note, createdAt) VALUES ('EMAIL', 'SALE', 'MANUAL', $at, 117400, 'THB', 'Pizza Place', $at)")
        db.openHelper.writableDatabase.execSQL("INSERT INTO raw_receipts (receiptId, qrUrl, responseBody, fetchedAt) VALUES ((SELECT MAX(id) FROM receipts), 'grab:A-TESTFOOD0011', '', $at)")
        repo.mergeAppDuplicates()
        assertNotNull(query("SELECT deletedAt FROM receipts WHERE id = $dup")[0])
        assertEquals("2", query("SELECT COUNT(*) FROM receipts WHERE deletedAt IS NULL")[0])
    }

    @Test
    fun walletNotificationSeenAgainOnReconnect() = runBlocking {
        val at = 1_796_415_540_061L
        // Missed while the listener was unbound, still on screen when it reconnects: stored once.
        assertTrue(repo.onNotification(WalletRepository.WALLET_PACKAGE, at, "Wolt doo", "RSD 2,217.10 with TBC CARD ••4821", null, "w9", catchUp = true))
        assertFalse(repo.onNotification(WalletRepository.WALLET_PACKAGE, at, "Wolt doo", "RSD 2,217.10 with TBC CARD ••4821", null, "w9", catchUp = true))
        assertEquals("1", query("SELECT COUNT(*) FROM wallet_payments")[0])
        assertEquals(221_710L, db.walletDao().observeAll().first().single().amount)
    }
}
