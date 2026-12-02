package dev.anton.finance.export

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.anton.finance.data.db.FinanceDatabase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import kotlin.random.Random

class ExportZipTest {
    @Test
    fun storesPhotosDeflatesTheRestAndKeepsBytes() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        val db = File(dir, "finance.db").apply { writeText("x".repeat(10_000)) }
        val jpg = File(dir, "a.jpg").apply { writeBytes(Random(1).nextBytes(200_000)) }
        val zipFile = File(dir, "out.zip")
        val progress = mutableListOf<Pair<Int, Int>>()
        zipFile.outputStream().use {
            ExportZip.write(it, listOf("finance.db" to db, "receipts/a.jpg" to jpg), listOf("README.txt" to "hi")) { d, t -> progress += d to t }
        }
        ZipFile(zipFile).use { z ->
            assertEquals(listOf("README.txt", "finance.db", "receipts/a.jpg"), z.entries().toList().map { it.name })
            assertEquals(ZipEntry.STORED, z.getEntry("receipts/a.jpg").method)
            assertEquals(ZipEntry.DEFLATED, z.getEntry("finance.db").method)
            assertTrue(z.getEntry("finance.db").compressedSize < 1_000)
            assertArrayEquals(jpg.readBytes(), z.getInputStream(z.getEntry("receipts/a.jpg")).readBytes())
            assertArrayEquals(db.readBytes(), z.getInputStream(z.getEntry("finance.db")).readBytes())
            assertEquals("hi", z.getInputStream(z.getEntry("README.txt")).readBytes().decodeToString())
        }
        assertEquals(listOf(1 to 2, 2 to 2), progress)
        dir.deleteRecursively()
    }
}

/** The real thing: Room database (seeded, with WAL) + photos -> zip -> the database inside opens and matches. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class ExporterTest {
    @Test
    fun exportsConsistentDatabaseAndAllPhotos() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val room = FinanceDatabase.create(context)
        val categories = room.openHelper.writableDatabase.query("SELECT COUNT(*) FROM categories").use { it.moveToFirst(); it.getInt(0) }
        assertTrue(categories > 10)
        // A write that may still sit in the WAL must be in the export.
        room.openHelper.writableDatabase.execSQL("UPDATE categories SET name = 'Exported ✓' WHERE id = 1")
        val photosDir = File(context.filesDir, "receipts").apply { mkdirs() }
        val photos = (1..3).map { i -> File(photosDir, "p$i.jpg").apply { writeBytes(Random(i).nextBytes(50_000)) } }

        val exporter = Exporter(context, { room.openHelper }, schemaVersion = 17)
        assertEquals(3, exporter.estimate().first)
        exporter.create()
        val state = exporter.state.value
        assertTrue("state: $state", state is ExportState.Ready)
        val zip = (state as ExportState.Ready).file
        assertTrue(zip.name.startsWith("GdePare-") && zip.name.endsWith(".zip"))

        val out = File(context.cacheDir, "check").apply { mkdirs() }
        ZipFile(zip).use { z ->
            val names = z.entries().toList().map { it.name }.toSet()
            assertEquals(setOf("export.json", "README.txt", "finance.db", "receipts/p1.jpg", "receipts/p2.jpg", "receipts/p3.jpg"), names)
            photos.forEach { assertArrayEquals(it.readBytes(), z.getInputStream(z.getEntry("receipts/${it.name}")).readBytes()) }
            assertTrue(z.getInputStream(z.getEntry("export.json")).readBytes().decodeToString().contains("\"schemaVersion\": 17"))
            File(out, "finance.db").outputStream().use { o -> z.getInputStream(z.getEntry("finance.db")).copyTo(o) }
        }
        val copy = SQLiteDatabase.openDatabase(File(out, "finance.db").path, null, SQLiteDatabase.OPEN_READONLY)
        copy.use { c ->
            c.rawQuery("PRAGMA integrity_check", null).use { it.moveToFirst(); assertEquals("ok", it.getString(0)) }
            c.rawQuery("SELECT COUNT(*) FROM categories", null).use { it.moveToFirst(); assertEquals(categories, it.getInt(0)) }
            c.rawQuery("SELECT name FROM categories WHERE id = 1", null).use { it.moveToFirst(); assertEquals("Exported ✓", it.getString(0)) }
            assertEquals(17, c.version)
        }
        // The snapshot is not left lying around, only the zip.
        assertEquals(listOf(zip.name), File(context.cacheDir, "exports").list()!!.toList())
        room.close()
    }
}
