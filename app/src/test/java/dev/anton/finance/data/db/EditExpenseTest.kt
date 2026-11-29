package dev.anton.finance.data.db

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class EditExpenseTest {
    @Test
    fun manualExpenseFullyEditable() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), FinanceDatabase::class.java)
            .allowMainThreadQueries().build()
        val a = db.categoryDao().insert(CategoryEntity(name = "A"))
        val b = db.categoryDao().insert(CategoryEntity(name = "B"))
        val id = db.receiptDao().insertManual(
            ReceiptEntity(source = ReceiptSource.MANUAL, status = ReceiptStatus.MANUAL, totalAmount = 100, currency = "RSD", issuedAt = 1, createdAt = 1),
            ItemEntity(receiptId = 0, position = 0, name = "x", quantity = 1000, unitPrice = 100, totalAmount = 100, categoryId = a),
        )
        db.receiptDao().updateExpense(id, 5, "note", null, 250, "EUR", b)
        val r = db.receiptDao().receiptById(id)!!
        val item = db.receiptDao().itemsOf(id).single()
        assertEquals(listOf(5L, 250L), listOf(r.issuedAt, r.totalAmount))
        assertEquals("EUR", r.currency)
        assertEquals("note", r.note)
        assertEquals(250L, item.totalAmount)
        assertEquals(b, item.categoryId)

        // fiscal-style edit: amount null -> only meta changes
        db.receiptDao().updateExpense(id, 9, null, null, null, null, null)
        assertEquals(250L, db.receiptDao().receiptById(id)!!.totalAmount)
        assertEquals(9L, db.receiptDao().receiptById(id)!!.issuedAt)
        db.close()
    }

    @Test
    fun confirmingPhotoOnlyReceiptCreatesItemAndStatus() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), FinanceDatabase::class.java)
            .allowMainThreadQueries().build()
        val gym = db.categoryDao().insert(CategoryEntity(name = "Training"))
        val id = db.captureDao().insertReceipt(ReceiptEntity(source = ReceiptSource.GALLERY, status = ReceiptStatus.NO_QR, createdAt = 1))
        db.receiptDao().updateExpense(id, 7, "Sportska akademija", null, 385000, "RSD", gym)
        val r = db.receiptDao().receiptById(id)!!
        assertEquals(ReceiptStatus.MANUAL, r.status)
        assertEquals(385000L, r.totalAmount)
        val item = db.receiptDao().itemsOf(id).single()
        assertEquals(gym, item.categoryId)
        assertEquals(385000L, item.totalAmount)
        db.close()
    }
}
