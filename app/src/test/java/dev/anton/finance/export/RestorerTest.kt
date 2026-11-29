package dev.anton.finance.export

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.anton.finance.data.db.FinanceDatabase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Export -> change things -> restore: the export's data is back, the replaced data is put aside and can be brought back. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class RestorerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val photos get() = File(context.filesDir, "receipts")

    private fun categoryName(): String {
        val room = FinanceDatabase.create(context)
        return room.openHelper.readableDatabase.query("SELECT name FROM categories WHERE id = 1")
            .use { it.moveToFirst(); it.getString(0) }
            .also { room.close() }
    }

    private fun restorer() = Restorer(context, currentSchema = 16) { 0 }

    @Test
    fun restoresExportAndCanBringBackWhatWasReplaced() = runBlocking {
        var room = FinanceDatabase.create(context)
        room.openHelper.writableDatabase.execSQL("UPDATE categories SET name = 'From backup' WHERE id = 1")
        photos.mkdirs()
        File(photos, "old.jpg").writeText("old photo")
        val exporter = Exporter(context, { room.openHelper }, schemaVersion = 16)
        exporter.create()
        val zip = (exporter.state.value as ExportState.Ready).file

        // After the export: more changes (they sit in the WAL too) and a new photo.
        room.openHelper.writableDatabase.execSQL("UPDATE categories SET name = 'Current' WHERE id = 1")
        File(photos, "new.jpg").writeText("new photo")

        val restorer = restorer()
        restorer.stage(zip.length()) { zip.inputStream() }
        val ready = restorer.state.value
        assertTrue("state: $ready", ready is RestoreState.Ready)
        assertEquals(1, (ready as RestoreState.Ready).info.photos)
        assertEquals(16, ready.info.schemaVersion)
        assertTrue(ready.info.createdAt != null)
        // Checking touched nothing.
        assertTrue(File(photos, "new.jpg").exists())
        assertTrue(restorer.confirm())
        room.close()

        Restorer.applyPending(context)
        assertEquals("From backup", categoryName())
        assertEquals(setOf("old.jpg"), photos.list()!!.toSet())
        assertFalse(File(context.filesDir, Restorer.STAGING).exists())

        // The replaced data is put aside, whole (WAL included), and can be brought back.
        val saved = restorer.savedCopies()
        assertEquals(1, saved.size)
        assertEquals(setOf("old.jpg", "new.jpg"), File(saved[0].dir, "receipts").list()!!.toSet())
        assertTrue(restorer.stageSaved(saved[0]))
        Restorer.applyPending(context)
        assertEquals("Current", categoryName())
        assertEquals(setOf("old.jpg", "new.jpg"), photos.list()!!.toSet())
        // ...and the restored data is now the one put aside.
        val again = restorer.savedCopies()
        assertEquals(1, again.size)
        assertEquals(setOf("old.jpg"), File(again[0].dir, "receipts").list()!!.toSet())
        restorer.delete(again[0])
        assertTrue(restorer.savedCopies().isEmpty())

        room = FinanceDatabase.create(context)
        room.openHelper.readableDatabase.query("PRAGMA integrity_check").use { it.moveToFirst(); assertEquals("ok", it.getString(0)) }
        room.close()
    }

    private fun zipOf(vararg entries: Pair<String, ByteArray>): File {
        val f = File.createTempFile("test", ".zip", context.cacheDir)
        ZipOutputStream(f.outputStream()).use { z -> entries.forEach { (n, b) -> z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } }
        return f
    }

    @Test
    fun refusesWhatIsNotAnExportAndNeverWritesOutside() = runBlocking {
        val restorer = restorer()
        val evil = zipOf("receipts/../../evil.txt" to "x".toByteArray(), "readme.txt" to "hi".toByteArray())
        restorer.stage(null) { evil.inputStream() }
        assertEquals(RestoreState.Failed(RestoreState.Reason.NOT_A_BACKUP), restorer.state.value)
        assertFalse(File(context.filesDir, "evil.txt").exists())
        assertFalse(File(context.filesDir.parentFile, "evil.txt").exists())
        assertFalse(File(context.filesDir, Restorer.STAGING).exists())
        restorer.cancel()

        val junk = zipOf("finance.db" to "not a database at all".repeat(100).toByteArray())
        restorer.stage(null) { junk.inputStream() }
        val s = restorer.state.value
        assertTrue("state: $s", s is RestoreState.Failed && s.reason in setOf(RestoreState.Reason.DAMAGED, RestoreState.Reason.NOT_A_BACKUP))
        restorer.cancel()
        // Nothing staged, so nothing happens at start.
        assertFalse(restorer.confirm())
        Restorer.applyPending(context)
    }

    @Test
    fun refusesAnExportFromANewerApp() = runBlocking {
        val room = FinanceDatabase.create(context)
        room.openHelper.writableDatabase.execSQL("UPDATE categories SET name = 'x' WHERE id = 1")
        val exporter = Exporter(context, { room.openHelper }, schemaVersion = 16)
        exporter.create()
        val zip = (exporter.state.value as ExportState.Ready).file
        room.close()
        val restorer = Restorer(context, currentSchema = 15) { 0 }
        restorer.stage(null) { zip.inputStream() }
        assertEquals(RestoreState.Failed(RestoreState.Reason.NEWER_APP), restorer.state.value)
        // A plain SQLite file with the right tables but a version from the future is refused the same way.
        val file = File(context.cacheDir, "future.db")
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            listOf("receipts", "items", "categories", "room_master_table").forEach { db.execSQL("CREATE TABLE $it (id INTEGER, deletedAt INTEGER)") }
            db.version = 99
        }
        assertEquals(Restorer.DbCheck.Newer, Restorer.checkDatabase(file, 16))
    }
}
