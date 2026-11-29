package dev.anton.finance.storage

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.anton.finance.data.PhotoStore
import dev.anton.finance.data.db.FinanceDatabase
import dev.anton.finance.data.db.ReceiptEntity
import dev.anton.finance.data.db.ReceiptPhotoEntity
import dev.anton.finance.data.db.ReceiptSource
import dev.anton.finance.data.db.ReceiptStatus
import dev.anton.finance.util.Time
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class PhotoCleanerTest {
    @Test
    fun removesOnlyOldPhotosOfDownloadedReceipts() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(ctx, FinanceDatabase::class.java).allowMainThreadQueries().build()
        val store = PhotoStore(ctx)
        val today = LocalDate.of(2026, 11, 28)
        val old = Time.toEpochMillis(LocalDate.of(2026, 6, 1), LocalTime.NOON)
        val recent = Time.toEpochMillis(LocalDate.of(2026, 11, 1), LocalTime.NOON)

        fun photo(status: ReceiptStatus, at: Long, name: String): File = runBlocking {
            val id = db.captureDao().insertReceipt(ReceiptEntity(source = ReceiptSource.CAMERA, status = status, createdAt = at))
            File(ctx.filesDir, "receipts").mkdirs()
            val f = File(ctx.filesDir, "receipts/$name.jpg").apply { writeBytes(ByteArray(1000)) }
            db.captureDao().insertPhoto(ReceiptPhotoEntity(receiptId = id, relativePath = "receipts/$name.jpg", takenAt = at, position = 0))
            f
        }
        val oldFetched = photo(ReceiptStatus.FETCHED, old, "a")
        val recentFetched = photo(ReceiptStatus.FETCHED, recent, "b")
        val oldNoQr = photo(ReceiptStatus.NO_QR, old, "c")
        val oldFailed = photo(ReceiptStatus.FAILED, old, "d")

        val cleaner = PhotoCleaner(db.photoDao(), store, today = { today })
        assertEquals(CleanupResult(0, 0), cleaner.preview(0)) // "forever" never deletes
        assertEquals(CleanupResult(1, 1000), cleaner.preview(3))

        assertEquals(CleanupResult(1, 1000), cleaner.clean(3))
        assertFalse(oldFetched.exists())
        assertTrue(recentFetched.exists())
        assertTrue(oldNoQr.exists())
        assertTrue(oldFailed.exists())
        assertEquals(3, db.photoDao().observeAll().first().size)
        // receipts themselves stay
        db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM receipts").use { it.moveToFirst(); assertEquals(4, it.getInt(0)) }
        db.close()
    }
}
