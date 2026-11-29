package dev.anton.finance.recurring

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.anton.finance.data.db.CategoryEntity
import dev.anton.finance.data.db.FinanceDatabase
import dev.anton.finance.data.db.Frequency
import dev.anton.finance.data.db.PaymentStatus
import dev.anton.finance.data.db.ReceiptSource
import dev.anton.finance.data.db.RecurringEntity
import dev.anton.finance.util.Time
import dev.anton.finance.wallet.AppSettings
import dev.anton.finance.wallet.PaymentReminders
import dev.anton.finance.wallet.WalletRepository
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

class ScheduleTest {
    private fun d(s: String): LocalDate = LocalDate.parse(s)

    @Test
    fun monthlyKeepsDayOfMonthAcrossShortMonths() {
        val dates = Schedule.due(d("2026-01-31"), Frequency.MONTHLY, 1, null, d("2026-04-30"))
        assertEquals(listOf("2026-01-31", "2026-02-28", "2026-03-31", "2026-04-30"), dates.map { it.toString() })
    }

    @Test
    fun afterAndEndAndIntervals() {
        assertEquals(
            listOf("2026-03-01"),
            Schedule.due(d("2026-01-01"), Frequency.MONTHLY, 2, d("2026-01-01"), d("2026-04-15")).map { it.toString() },
        )
        assertEquals(
            listOf("2026-01-01", "2026-01-15"),
            Schedule.due(d("2026-01-01"), Frequency.WEEKLY, 2, null, d("2026-12-31"), end = d("2026-01-20")).map { it.toString() },
        )
        assertEquals(d("2027-06-10"), Schedule.next(d("2026-06-10"), Frequency.YEARLY, 1, d("2026-06-10"), null))
        assertEquals(null, Schedule.next(d("2026-06-10"), Frequency.YEARLY, 1, d("2026-06-10"), d("2027-01-01")))
    }
}

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class RecurringRepositoryTest {
    private lateinit var db: FinanceDatabase
    private var today = LocalDate.of(2026, 11, 28)
    private lateinit var repo: RecurringRepository
    private var category = 0L

    @Before
    fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), FinanceDatabase::class.java)
            .allowMainThreadQueries().build()
        category = db.categoryDao().insert(CategoryEntity(name = "Subscriptions"))
        repo = RecurringRepository(db.recurringDao(), today = { today }, clock = { 1 })
    }

    @After
    fun tearDown() = db.close()

    private fun netflix(start: String) = RecurringEntity(
        name = "Netflix", amount = 1_299_00, currency = "RSD", categoryId = category,
        frequency = Frequency.MONTHLY, startDate = start, createdAt = 1,
    )

    private fun created() = runBlocking {
        db.receiptDao().observeReceiptList().first().filter { it.source == ReceiptSource.RECURRING }
    }

    @Test
    fun catchesUpMissedMonthsOnceAndOnlyOnce() = runBlocking {
        repo.save(netflix("2026-09-05")) // Sep 5, Oct 5, Nov 5 are due
        assertEquals(3, created().size)
        assertEquals(0, repo.createDue()) // running again creates nothing
        today = LocalDate.of(2026, 12, 5)
        assertEquals(1, repo.createDue())
        assertEquals(4, created().size)
        assertEquals("Netflix", created().first().note)
    }

    @Test
    fun futureStartCreatesNothingYetAndPausedNothingAtAll() = runBlocking {
        repo.save(netflix("2026-12-01"))
        assertEquals(0, created().size)
        val id = repo.save(netflix("2026-11-01").copy(paused = true))
        assertEquals(0, created().size)
        repo.delete(id)
    }

    @Test
    fun walletPaymentForSubscriptionLinksInsteadOfDuplicating() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()
        val settings = AppSettings(ctx)
        val wallet = WalletRepository(db.walletDao(), db.receiptDao(), PaymentReminders(ctx, settings), settings)
        repo.save(netflix("2026-11-28")) // created today at noon
        // Bank charged at 03:10 the same day, 9 hours earlier.
        val at = Time.toEpochMillis(today, LocalTime.of(3, 10))
        wallet.onNotification(WalletRepository.WALLET_PACKAGE, at, "NETFLIX.COM", "RSD 1,299.00 with Visa", null)
        val p = db.walletDao().payment(1)!!
        assertEquals(PaymentStatus.MATCHED, p.status)
        assertEquals(created().single().id, p.receiptId)
    }
}

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class MakeRecurringFromReceiptTest {
    @Test
    fun receiptBecomesFirstPaymentNotDuplicated() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), FinanceDatabase::class.java)
            .allowMainThreadQueries().build()
        val subs = db.categoryDao().insert(CategoryEntity(name = "Subscriptions"))
        val day = LocalDate.of(2026, 10, 3)
        val receiptId = db.receiptDao().insertManual(
            dev.anton.finance.data.db.ReceiptEntity(
                source = ReceiptSource.MANUAL, status = dev.anton.finance.data.db.ReceiptStatus.MANUAL,
                totalAmount = 599_00, currency = "RSD", note = "YouTube Music",
                issuedAt = Time.toEpochMillis(day, LocalTime.NOON), createdAt = 1,
            ),
            dev.anton.finance.data.db.ItemEntity(receiptId = 0, position = 0, name = "YouTube Music", quantity = 1000,
                unitPrice = 599_00, totalAmount = 599_00, categoryId = subs),
        )
        var today = LocalDate.of(2026, 11, 28)
        val repo = RecurringRepository(db.recurringDao(), today = { today }, clock = { 1 })
        val prefill = repo.fromReceipt(receiptId)!!
        assertEquals("YouTube Music", prefill.name)
        assertEquals(subs, prefill.categoryId)
        val id = repo.save(prefill)
        repo.linkReceipt(receiptId, id)

        val list = db.receiptDao().observeReceiptList().first()
        // Oct 3 = the receipt itself (now linked), Nov 3 created; nothing duplicated.
        assertEquals(2, list.size)
        assertEquals(1, list.count { it.source == ReceiptSource.RECURRING })
        assertEquals(id, db.captureDao().receipt(receiptId)!!.recurringId)
        db.close()
    }
}
