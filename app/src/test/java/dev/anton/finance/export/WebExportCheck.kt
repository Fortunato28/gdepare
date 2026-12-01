package dev.anton.finance.export

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.anton.finance.data.db.FinanceDatabase
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** An export made by the web version restores here, and Room opens it. Runs only with GDEPARE_WEB_EXPORT=<zip>. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class WebExportCheck {
    @Test
    fun webExportRestores() = runBlocking {
        val zip = System.getenv("GDEPARE_WEB_EXPORT")?.let(::File)
        assumeTrue(zip != null && zip.isFile)
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val r = Restorer(ctx, currentSchema = 16) { 0 }
        r.stage(zip!!.length()) { zip.inputStream() }
        val s = r.state.value
        assertTrue("state: $s", s is RestoreState.Ready)
        assertTrue(r.confirm())
        Restorer.applyPending(ctx)
        val room = FinanceDatabase.create(ctx)
        val names = room.openHelper.readableDatabase.query("SELECT note FROM receipts WHERE deletedAt IS NULL").use { c ->
            buildList { while (c.moveToNext()) add(c.getString(0)) }
        }
        room.close()
        assertEquals(listOf("Before export"), names)
    }
}

/** Writes an export made by this app (a tax-office receipt with a photo; made-up data) for the web version's tests. GDEPARE_ANDROID_EXPORT=<zip>. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class AndroidExportFixture {
    @Test
    fun write() = runBlocking {
        val out = System.getenv("GDEPARE_ANDROID_EXPORT")?.let(::File)
        assumeTrue(out != null)
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val room = FinanceDatabase.create(ctx)
        val w = room.openHelper.writableDatabase
        w.execSQL("INSERT INTO merchants (id, pib, name) VALUES (1, '100000001', 'PRIMER DOO BEOGRAD')")
        w.execSQL("INSERT INTO stores (id, merchantId, name, address) VALUES (1, 1, '1234567-272 Maxi', 'Bulevar 1')")
        val at = java.time.ZonedDateTime.of(2026, 11, 30, 10, 0, 0, 0, java.time.ZoneId.of("Europe/Belgrade")).toInstant().toEpochMilli() // the web test pins its clock to this month
        w.execSQL("INSERT INTO receipts (id, source, type, status, pfrNumber, issuedAt, totalAmount, currency, storeId, createdAt, accountId) VALUES (1, 'CAMERA', 'SALE', 'FETCHED', 'TEST1234-TEST1234-1', $at, 30788, 'RSD', 1, $at, 1)")
        val dairy = w.query("SELECT id FROM categories WHERE stableKey = 'groceries.dairy_eggs'").use { it.moveToFirst(); it.getLong(0) }
        w.execSQL("INSERT INTO items (receiptId, position, name, normalizedName, quantity, unitPrice, totalAmount, categoryId, categorySource) VALUES (1, 0, 'Mleko 2.8% 1L', 'mleko 2.8% 1l', 2000, 15394, 30788, $dairy, 'AUTO')")
        File(ctx.filesDir, "receipts").mkdirs()
        val photo = File(ctx.filesDir, "receipts/1_test.jpg")
        android.graphics.Bitmap.createBitmap(40, 60, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.WHITE) }
            .compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, photo.outputStream())
        w.execSQL("INSERT INTO receipt_photos (receiptId, relativePath, takenAt, position) VALUES (1, 'receipts/1_test.jpg', $at, 0)")
        val exporter = Exporter(ctx, { room.openHelper }, schemaVersion = 16)
        exporter.create()
        (exporter.state.value as ExportState.Ready).file.copyTo(out!!, overwrite = true)
        room.close()
    }
}
