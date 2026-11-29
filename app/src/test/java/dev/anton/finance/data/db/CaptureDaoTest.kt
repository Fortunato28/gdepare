package dev.anton.finance.data.db

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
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
class CaptureDaoTest {
    private lateinit var db: FinanceDatabase
    private val qr = "https://suf.purs.gov.rs/v/?vl=abc"

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), FinanceDatabase::class.java)
            .allowMainThreadQueries().build()
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun galleryImportKeepsSource() = runBlocking {
        val r = db.captureDao().attachPhoto(null, "receipts/a.jpg", 1, qr, ReceiptSource.GALLERY)
        assertEquals(PhotoOutcome.NEW_WITH_QR, r.outcome)
        assertEquals(ReceiptSource.GALLERY, db.captureDao().receipt(r.receiptId)!!.source)
    }

    @Test
    fun trashHidesFromListAndRescanRestores() = runBlocking {
        val dao = db.captureDao()
        val first = dao.attachPhoto(null, "receipts/a.jpg", 1, qr, ReceiptSource.CAMERA)
        db.receiptDao().moveToTrash(first.receiptId, 10)

        assertEquals(0, db.receiptDao().observeReceiptList(trash = false).first().size)
        assertEquals(1, db.receiptDao().observeReceiptList(trash = true).first().size)

        val again = dao.attachPhoto(null, "receipts/b.jpg", 2, qr, ReceiptSource.CAMERA)
        assertEquals(PhotoOutcome.DUPLICATE, again.outcome)
        assertEquals(first.receiptId, again.receiptId)
        assertNull(dao.receipt(first.receiptId)!!.deletedAt)
        assertEquals(1, db.receiptDao().observeReceiptList(trash = false).first().single().let { 1 })
    }

    @Test
    fun noQrPhotosThenQrInSession() = runBlocking {
        val dao = db.captureDao()
        val a = dao.attachPhoto(null, "receipts/a.jpg", 1, null, ReceiptSource.CAMERA)
        assertEquals(PhotoOutcome.NEW_NO_QR, a.outcome)
        val b = dao.attachPhoto(a.receiptId, "receipts/b.jpg", 2, qr, ReceiptSource.CAMERA)
        assertEquals(PhotoOutcome.QR_ADDED, b.outcome)
        assertEquals(ReceiptStatus.PENDING, dao.receipt(a.receiptId)!!.status)
    }
}
