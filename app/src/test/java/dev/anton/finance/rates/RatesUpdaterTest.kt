package dev.anton.finance.rates

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.anton.finance.data.db.FinanceDatabase
import dev.anton.finance.data.db.ReceiptEntity
import dev.anton.finance.data.db.ReceiptSource
import dev.anton.finance.data.db.ReceiptStatus
import dev.anton.finance.util.Time
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class RatesUpdaterTest {
    private lateinit var db: FinanceDatabase
    private lateinit var server: MockWebServer
    private val requested = mutableListOf<String>()
    private val today = LocalDate.of(2026, 11, 28)

    private fun body(date: String) = """{"date":"$date","eur":{"rsd":117.5,"usd":1.1,"thb":37.1,"gel":2.8}}"""

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), FinanceDatabase::class.java)
            .allowMainThreadQueries().build()
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val v = request.url.pathSegments.first()
                requested += v
                return if (v == "fail") MockResponse.Builder().code(500).build()
                else MockResponse.Builder().body(body(if (v == "latest") today.toString() else v)).build()
            }
        }
        server.start()
    }

    @After
    fun tearDown() {
        db.close(); server.close()
    }

    private fun updater(urls: List<(String) -> String> = listOf({ v -> server.url("/$v/eur.json").toString() })) =
        RatesUpdater(db.ratesDao(), baseUrls = urls, today = { today }, clock = { 1 })

    @Test
    fun fetchesLatestAndDaysOfForeignPurchases() = runBlocking {
        db.openHelper.writableDatabase.execSQL(
            "INSERT INTO currencies (code, position, isDefault, isMain) VALUES ('RSD',0,1,0),('EUR',1,0,1)",
        )
        val at = Time.toEpochMillis(LocalDate.of(2026, 11, 20), LocalTime.NOON)
        db.captureDao().insertReceipt(
            ReceiptEntity(source = ReceiptSource.MANUAL, status = ReceiptStatus.MANUAL, totalAmount = 100,
                currency = "RSD", issuedAt = at, createdAt = at),
        )

        assertTrue(updater().update())

        assertEquals(listOf("latest", "2026-11-20"), requested)
        val rows = db.ratesDao().observeAll().first()
        // only currencies of interest are stored
        assertEquals(setOf("EUR", "RSD"), rows.map { it.code }.toSet())
        assertEquals(setOf("2026-11-28", "2026-11-20"), rows.map { it.date }.toSet())

        requested.clear()
        assertTrue(updater().update())
        assertEquals(emptyList<String>(), requested) // nothing missing any more
    }

    @Test
    fun newCurrencyMakesOldDatesIncomplete() = runBlocking {
        db.openHelper.writableDatabase.execSQL(
            "INSERT INTO currencies (code, position, isDefault, isMain, isShown) VALUES ('RSD',0,1,1,1),('EUR',1,0,0,1)",
        )
        assertTrue(updater().update())
        assertEquals(listOf("latest"), requested)
        requested.clear()
        db.openHelper.writableDatabase.execSQL("INSERT INTO currencies (code, position) VALUES ('THB', 2)")
        assertTrue(updater().update())
        assertEquals(listOf("latest"), requested)
        assertTrue(db.ratesDao().observeAll().first().any { it.code == "THB" })
    }

    @Test
    fun usesMirrorWhenFirstSourceFails() = runBlocking {
        val ok = updater(
            listOf({ _ -> server.url("/fail/eur.json").toString() }, { v -> server.url("/$v/eur.json").toString() }),
        ).update()
        assertTrue(ok)
        assertEquals(listOf("fail", "latest"), requested)
    }
}
