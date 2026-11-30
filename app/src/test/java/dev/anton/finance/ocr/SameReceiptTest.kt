package dev.anton.finance.ocr

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.anton.finance.data.db.FinanceDatabase
import dev.anton.finance.data.db.ReceiptStatus
import dev.anton.finance.data.db.SameReceiptCandidate
import dev.anton.finance.util.Time
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The same paper receipt photographed twice is one purchase; two equal purchases stay two. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class SameReceiptTest {
    private val day = LocalDate.of(2026, 11, 27)
    private fun at(t: LocalTime) = Time.toEpochMillis(day, t)
    private fun draft(shop: String?, time: LocalTime? = null) = ReceiptDraft(17499, "RSD", day, shop, time = time)
    private fun cand(note: String?, time: LocalTime = LocalTime.NOON, status: ReceiptStatus = ReceiptStatus.RECOGNIZED, pfr: String? = null) =
        SameReceiptCandidate(1, status, at(time), note, pfr)

    @Test
    fun matching() {
        // Read from photos, no number or time: the same shop decides.
        assertTrue(OcrRepository.isSame(cand("Kadinjača"), draft("KADINJAČA"), null, null))
        assertFalse(OcrRepository.isSame(cand("Maxi"), draft("Kadinjača"), null, null))
        assertFalse(OcrRepository.isSame(cand(null), draft(null), null, null))
        // The receipt number, when both have it, decides.
        assertTrue(OcrRepository.isSame(cand("x"), draft("y"), "WKBMSWKC-WKBMSWKC-138277", "wkbmswkc wkbmswkc 138277"))
        assertFalse(OcrRepository.isSame(cand("Kadinjača"), draft("Kadinjača"), "AAAA-BBBB-1", "AAAA-BBBB-2"))
        // Times: the same minute (±2) is the same receipt; two coffees an hour apart are not.
        assertTrue(OcrRepository.isSame(cand("Kadinjača", LocalTime.of(15, 39)), draft("Kadinjača", LocalTime.of(15, 40)), null, null))
        assertFalse(OcrRepository.isSame(cand("Kadinjača", LocalTime.of(9, 0)), draft("Kadinjača", LocalTime.of(10, 0)), null, null))
        // A tax-office receipt needs a number or a time.
        assertFalse(OcrRepository.isSame(cand("Kadinjača", status = ReceiptStatus.FETCHED), draft("Kadinjača"), null, null))
    }

    @Test
    fun phoneReadingIsEnoughOnlyWithProductsAddingUp() {
        assertFalse(OcrRepository.goodEnough(draft("Kadinjača")))
        assertTrue(OcrRepository.goodEnough(draft("x").copy(items = listOf(DraftItem("Perece", 1000, 17499, 17499)))))
        assertFalse(OcrRepository.goodEnough(draft("x").copy(items = listOf(DraftItem("Perece", 1000, 5000, 5000)))))
        assertFalse(OcrRepository.goodEnough(draft("x").copy(date = null, items = listOf(DraftItem("Perece", 1000, 17499, 17499)))))
    }

    @Test
    fun mergeMovesPhotosAndTrashesTheCopy() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(ctx, FinanceDatabase::class.java).allowMainThreadQueries().build()
        val w = db.openHelper.writableDatabase
        val t = at(LocalTime.NOON)
        w.execSQL("INSERT INTO receipts (id, source, type, status, currency, totalAmount, issuedAt, note, createdAt) VALUES (25, 'CAMERA', 'SALE', 'RECOGNIZED', 'RSD', 17499, $t, 'Kadinjača', 0)")
        w.execSQL("INSERT INTO receipts (id, source, type, status, currency, createdAt) VALUES (26, 'CAMERA', 'SALE', 'NO_QR', 'RSD', 1)")
        w.execSQL("INSERT INTO receipt_photos (receiptId, relativePath, takenAt, position) VALUES (25, 'receipts/a.jpg', 0, 0)")
        w.execSQL("INSERT INTO receipt_photos (receiptId, relativePath, takenAt, position) VALUES (26, 'receipts/b.jpg', 1, 0)")
        val dao = db.ocrDao()
        assertEquals(listOf(25L), dao.sameAmountSameDay(26, 17499, "RSD", at(LocalTime.MIDNIGHT), at(LocalTime.MIDNIGHT) + 86_400_000).map { it.id })
        dao.mergeInto(26, 25, 99)
        assertEquals(listOf("receipts/a.jpg", "receipts/b.jpg"), dao.photos(25))
        assertTrue(dao.photos(26).isEmpty())
        db.openHelper.readableDatabase.query("SELECT deletedAt FROM receipts WHERE id = 26").use { it.moveToFirst(); assertEquals(99L, it.getLong(0)) }
        db.close()
    }
}
