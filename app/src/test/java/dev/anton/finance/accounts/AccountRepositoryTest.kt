package dev.anton.finance.accounts

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.anton.finance.data.db.AccountKind
import dev.anton.finance.data.db.FinanceDatabase
import dev.anton.finance.data.db.ReceiptEntity
import dev.anton.finance.data.db.ReceiptSource
import dev.anton.finance.data.db.ReceiptStatus
import dev.anton.finance.data.db.ReceiptType
import dev.anton.finance.rates.CurrencyConverter
import dev.anton.finance.util.Time
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class AccountRepositoryTest {
    private lateinit var db: FinanceDatabase
    private lateinit var repo: AccountRepository
    private val day = LocalDate.of(2026, 11, 20)
    private val at = Time.toEpochMillis(day, LocalTime.NOON)
    private val converter = CurrencyConverter(mapOf(day to mapOf("EUR" to BigDecimal.ONE, "RSD" to BigDecimal("100"))))

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), FinanceDatabase::class.java)
            .allowMainThreadQueries().build()
        repo = AccountRepository(db.accountDao(), { flowOf(converter) }, clock = { at })
    }

    @After
    fun tearDown() = db.close()

    private fun receipt(accountId: Long?, amount: Long, currency: String = "RSD", type: ReceiptType = ReceiptType.SALE, payment: String? = null) =
        runBlocking {
            db.captureDao().insertReceipt(
                ReceiptEntity(source = ReceiptSource.CAMERA, status = ReceiptStatus.FETCHED, type = type, totalAmount = amount,
                    currency = currency, issuedAt = at, createdAt = at, accountId = accountId, paymentMethod = payment),
            )
        }

    private fun balance(id: Long) = runBlocking { repo.observeAccounts().first().first { it.account.id == id } }

    @Test
    fun balanceFromStartExpensesRefundsAndConversion() = runBlocking {
        val tbc = repo.add("TBC", "💳", null, "EUR", AccountKind.BANK, "4821", startBalance = 100_00)
        receipt(tbc, 1000_00)                     // 1,000 RSD = 10 EUR
        receipt(tbc, 3_00, currency = "EUR")      // 3 EUR
        receipt(tbc, 200_00, type = ReceiptType.REFUND) // +2 EUR
        val b = balance(tbc)
        assertEquals(100_00 - 10_00 - 3_00 + 2_00L, b.balance)
        assertEquals(true, b.approximate)
        assertEquals(true, b.complete)
    }

    @Test
    fun setBalanceStoresDifference() = runBlocking {
        val cash = repo.add("Cash", "💵", null, "RSD", AccountKind.CASH, null, startBalance = 5_000_00)
        receipt(cash, 1_200_00)
        repo.setBalance(cash, 3_000_00)
        assertEquals(3_000_00L, balance(cash).balance)
        receipt(cash, 500_00)
        assertEquals(2_500_00L, balance(cash).balance)
    }

    @Test
    fun automaticAccountChoice() = runBlocking {
        val bank = repo.add("Bank", "🏦", null, "RSD", AccountKind.BANK, null, 0) // first -> default
        val cash = repo.add("Cash", "💵", null, "RSD", AccountKind.CASH, null, 0)
        val tbc = repo.add("TBC", "💳", null, "GEL", AccountKind.BANK, "4821", 0)

        val r1 = receipt(null, 100, payment = "CASH")
        repo.assignAfterDownload(r1)
        assertEquals(cash, db.accountDao().accountOf(r1))

        val r2 = receipt(null, 100, payment = "CARD")
        repo.assignAfterDownload(r2)
        assertEquals(bank, db.accountDao().accountOf(r2))

        repo.assignFromCard(r2, "TBC CARD VISA GOLD ••4821")
        assertEquals(tbc, db.accountDao().accountOf(r2))

        val r3 = receipt(null, 100)
        repo.assignFromCard(r3, "Other card ••1111")
        assertEquals(bank, db.accountDao().accountOf(r3))
    }

    @Test
    fun deleteMovesExpensesAndCorrections() = runBlocking {
        val a = repo.add("A", null, null, "RSD", AccountKind.BANK, null, 1_000_00)
        val b = repo.add("B", null, null, "RSD", AccountKind.BANK, null, 0)
        receipt(a, 300_00)
        repo.delete(a, b)
        val accounts = repo.observeAccounts().first()
        assertEquals(listOf(b), accounts.map { it.account.id })
        assertEquals(700_00L, accounts.single().balance)
        assertEquals(true, accounts.single().account.isDefault)
    }
}
