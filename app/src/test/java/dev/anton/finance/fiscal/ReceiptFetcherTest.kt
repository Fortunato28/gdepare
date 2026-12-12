package dev.anton.finance.fiscal

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.anton.finance.data.db.FinanceDatabase
import dev.anton.finance.data.db.RawReceiptEntity
import dev.anton.finance.data.db.ReceiptEntity
import dev.anton.finance.data.db.ReceiptPhotoEntity
import dev.anton.finance.data.db.ReceiptSource
import dev.anton.finance.data.db.ReceiptStatus
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class ReceiptFetcherTest {
    private lateinit var db: FinanceDatabase
    private lateinit var server: MockWebServer
    private lateinit var fetcher: ReceiptFetcher
    private var now = 1000L
    private val maxi = javaClass.classLoader!!.getResource("receipts/maxi_sample.json")!!.readText()

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), FinanceDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        server = MockWebServer().apply { start() }
        fetcher = ReceiptFetcher(db.fetchDao(), clock = { now })
    }

    @After
    fun tearDown() {
        db.close()
        server.close()
    }

    private fun pendingReceipt(): Long = runBlocking {
        val capture = db.captureDao()
        val id = capture.insertReceipt(ReceiptEntity(source = ReceiptSource.CAMERA, status = ReceiptStatus.PENDING, createdAt = 1))
        capture.insertRaw(RawReceiptEntity(receiptId = id, qrUrl = server.url("/v/?vl=abc").toString()))
        capture.insertPhoto(ReceiptPhotoEntity(receiptId = id, relativePath = "receipts/$id.jpg", takenAt = 1, position = 0))
        id
    }

    private fun json(body: String, code: Int = 200) =
        MockResponse.Builder().code(code).body(body).addHeader("Content-Type", "application/json").build()

    @Test
    fun successStoresEverything() = runBlocking {
        server.enqueue(json(maxi))
        val id = pendingReceipt()

        assertEquals(FetchOutcome.SUCCESS, fetcher.fetch(id, finalAttempt = false))

        assertEquals("application/json", server.takeRequest().headers["Accept"])
        val r = db.fetchDao().receipt(id)!!
        assertEquals(ReceiptStatus.FETCHED, r.status)
        assertEquals("DEMO0001-DEMO0001-95940", r.pfrNumber)
        assertEquals(307888L, r.totalAmount)
        assertEquals("CARD", r.paymentMethod)
        assertNotNull(r.storeId)
        assertEquals(8, db.fetchDao().itemCount(id))
        val raw = db.fetchDao().firstRaw(id)!!
        assertEquals(maxi, raw.responseBody)
        assertEquals(200, raw.httpStatus)
        assertEquals(FiscalReceiptParser.VERSION, raw.parserVersion)
        assertNull(raw.errorMessage)
    }

    @Test
    fun serverErrorRetriesThenFails() = runBlocking {
        server.enqueue(json("oops", 503))
        server.enqueue(json("oops", 503))
        val id = pendingReceipt()

        assertEquals(FetchOutcome.RETRY, fetcher.fetch(id, finalAttempt = false))
        assertEquals(ReceiptStatus.PENDING, db.fetchDao().receipt(id)!!.status)

        assertEquals(FetchOutcome.FAILED, fetcher.fetch(id, finalAttempt = true))
        assertEquals(ReceiptStatus.FAILED, db.fetchDao().receipt(id)!!.status)
        assertEquals(2, db.fetchDao().firstRaw(id)!!.attempts)
    }

    @Test
    fun unparsableResponseIsKeptAndFails() = runBlocking {
        server.enqueue(json("<html>maintenance</html>"))
        val id = pendingReceipt()
        now = ReceiptFetcher.FRESH_MS + 10
        assertEquals(FetchOutcome.FAILED, fetcher.fetch(id, finalAttempt = false))
        val raw = db.fetchDao().firstRaw(id)!!
        assertEquals("<html>maintenance</html>", raw.responseBody)
        assertNotNull(raw.errorMessage)
    }

    /** Scanned seconds after printing: the tax office doesn't know the receipt yet and answers with an error. */
    @Test
    fun freshReceiptIsNotGivenUpOn() = runBlocking {
        server.enqueue(json("not found", 404))
        server.enqueue(json("<html>no such receipt</html>"))
        server.enqueue(json(maxi))
        val id = pendingReceipt()
        assertEquals(FetchOutcome.RETRY, fetcher.fetch(id, finalAttempt = false))
        assertEquals(FetchOutcome.RETRY, fetcher.fetch(id, finalAttempt = false))
        assertEquals(ReceiptStatus.PENDING, db.fetchDao().receipt(id)!!.status)
        assertEquals(FetchOutcome.SUCCESS, fetcher.fetch(id, finalAttempt = false))
    }

    /** A broken connection is tried again in seconds; a receipt the tax office doesn't have, after 20, 40, 60... minutes. */
    @Test
    fun whenToTryAgain() = runBlocking {
        val id = pendingReceipt()
        server.close()
        assertEquals(FetchOutcome.RETRY_SOON, fetcher.fetch(id, finalAttempt = false))
        val spec = FetchReceiptWorker.request(id).workSpec
        assertEquals(androidx.work.BackoffPolicy.LINEAR, spec.backoffPolicy)
        assertEquals(20 * 60_000L, spec.backoffDelayDuration)
        assertEquals(id, spec.input.getLong("receiptId", -1))
    }

    @Test
    fun badLinkFailsOnceTheReceiptIsOld() = runBlocking {
        server.enqueue(json("not found", 404))
        val id = pendingReceipt()
        now = ReceiptFetcher.FRESH_MS + 10
        assertEquals(FetchOutcome.FAILED, fetcher.fetch(id, finalAttempt = false))
        assertEquals(listOf(id), db.fetchDao().failedIds(0))
    }

    @Test
    fun sameFiscalNumberMergesIntoExistingReceipt() = runBlocking {
        server.enqueue(json(maxi))
        server.enqueue(json(maxi))
        val first = pendingReceipt()
        val second = pendingReceipt()

        fetcher.fetch(first, finalAttempt = false)
        fetcher.fetch(second, finalAttempt = false)

        assertNull("duplicate shell removed", db.fetchDao().receipt(second))
        db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM receipt_photos WHERE receiptId = $first").use {
            it.moveToFirst(); assertEquals(2, it.getInt(0))
        }
        db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM raw_receipts WHERE receiptId = $first").use {
            it.moveToFirst(); assertEquals(2, it.getInt(0))
        }
        assertEquals(8, db.fetchDao().itemCount(first))
    }
}
