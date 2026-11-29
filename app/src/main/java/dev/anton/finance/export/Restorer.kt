package dev.anton.finance.export

import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import dev.anton.finance.data.PhotoStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.zip.ZipInputStream

/** What the restore part of the export screen shows. */
sealed interface RestoreState {
    data object Idle : RestoreState
    data object Checking : RestoreState
    /** The backup is unpacked and checked; it replaces the current data after a restart. */
    data class Ready(val info: BackupInfo) : RestoreState
    data class Failed(val reason: Reason, val detail: String = "") : RestoreState

    enum class Reason { NOT_A_BACKUP, NEWER_APP, DAMAGED, NO_SPACE, ERROR }
}

data class BackupInfo(
    val createdAt: Long?,
    val expenses: Int,
    val photos: Int,
    val schemaVersion: Int,
    /** Expenses now on the phone, to show what gets replaced. */
    val currentExpenses: Int,
)

/** The data put aside by the last restore (or by undoing one): can be brought back. */
data class SavedCopy(val dir: File, val createdAt: Long, val bytes: Long)

/**
 * Restore from an export zip ([Exporter]). Replaces everything: the database and the receipt photos.
 * Nothing is lost on the way:
 * 1. [stage] unpacks the zip into filesDir/restore-staging and checks it (integrity, a GdePare
 *    database, schema not newer than this app's); the current data is not touched.
 * 2. [confirm] marks it ready and restarts the app.
 * 3. On the next start, before the database opens, [applyPending] moves the current database
 *    (with its WAL) and photos aside to filesDir/before-restore/<time>, and moves the backup in.
 *    An older schema is then migrated by Room as usual.
 * The put-aside copy stays until the user deletes it; "Bring it back" swaps it in the same way.
 */
class Restorer(
    private val context: Context,
    private val currentSchema: Int,
    private val currentExpenses: suspend () -> Int,
) {
    private val _state = MutableStateFlow<RestoreState>(RestoreState.Idle)
    val state: StateFlow<RestoreState> = _state

    private val staging get() = File(context.filesDir, STAGING)

    /** Unpack and check a backup; [size] (bytes, if known) for the free-space check. */
    suspend fun stage(size: Long?, open: () -> InputStream) = withContext(Dispatchers.IO) {
        if (_state.value == RestoreState.Checking) return@withContext
        _state.value = RestoreState.Checking
        _state.value = runCatching { unpackAndCheck(size, open) }.getOrElse {
            Log.w(TAG, "restore check failed", it)
            staging.deleteRecursively()
            RestoreState.Failed(RestoreState.Reason.ERROR, it.message ?: it.javaClass.simpleName)
        }
    }

    private suspend fun unpackAndCheck(size: Long?, open: () -> InputStream): RestoreState {
        staging.deleteRecursively()
        val photos = File(staging, PhotoStore.DIR).apply { mkdirs() }
        if (size != null && context.filesDir.usableSpace < size + SPARE) return RestoreState.Failed(RestoreState.Reason.NO_SPACE)
        var hasDb = false
        var photoCount = 0
        var createdAt: Long? = null
        open().use { raw ->
            ZipInputStream(raw.buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val name = entry.name
                    // Only the files an export has; nothing can be written outside the staging folder.
                    val target = when {
                        entry.isDirectory -> null
                        name == Exporter.DB_NAME -> File(staging, Exporter.DB_NAME).also { hasDb = true }
                        name.startsWith(PhotoStore.DIR + "/") -> name.substringAfter('/')
                            .takeIf { safeName(it) }?.let { File(photos, it) }?.also { photoCount++ }
                        name == "export.json" -> {
                            val text = zip.readBytes().decodeToString()
                            createdAt = Regex(""""createdAt"\s*:\s*"([^"]+)"""").find(text)?.groupValues?.get(1)
                                ?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() }
                            null
                        }
                        else -> null
                    }
                    if (target != null) {
                        if (context.filesDir.usableSpace < SPARE) return RestoreState.Failed(RestoreState.Reason.NO_SPACE)
                        target.outputStream().use { zip.copyTo(it, 1 shl 16) }
                    }
                }
            }
        }
        if (!hasDb) {
            staging.deleteRecursively()
            return RestoreState.Failed(RestoreState.Reason.NOT_A_BACKUP)
        }
        val check = checkDatabase(File(staging, Exporter.DB_NAME), currentSchema)
        if (check !is DbCheck.Ok) {
            staging.deleteRecursively()
            return when (check) {
                DbCheck.Newer -> RestoreState.Failed(RestoreState.Reason.NEWER_APP)
                DbCheck.NotOurs -> RestoreState.Failed(RestoreState.Reason.NOT_A_BACKUP)
                is DbCheck.Damaged -> RestoreState.Failed(RestoreState.Reason.DAMAGED, check.detail)
                is DbCheck.Ok -> error("unreachable")
            }
        }
        return RestoreState.Ready(BackupInfo(createdAt, check.expenses, photoCount, check.version, currentExpenses()))
    }

    /** Use the checked backup: marked ready, applied on the next start. Returns false if nothing is staged. */
    fun confirm(): Boolean {
        if (_state.value !is RestoreState.Ready || !File(staging, Exporter.DB_NAME).isFile) return false
        File(staging, READY).writeText(System.currentTimeMillis().toString())
        return true
    }

    fun cancel() {
        if (_state.value == RestoreState.Checking) return
        staging.deleteRecursively()
        _state.value = RestoreState.Idle
    }

    /** Copies put aside by restores, newest first. */
    suspend fun savedCopies(): List<SavedCopy> = withContext(Dispatchers.IO) {
        File(context.filesDir, BEFORE).listFiles { f -> f.isDirectory && File(f, Exporter.DB_NAME).isFile }.orEmpty()
            .map { SavedCopy(it, it.lastModified(), it.walkTopDown().filter { f -> f.isFile }.sumOf { f -> f.length() }) }
            .sortedByDescending { it.createdAt }
    }

    /** "Bring it back": the put-aside copy becomes the staged backup (the current data is put aside in turn). */
    suspend fun stageSaved(copy: SavedCopy): Boolean = withContext(Dispatchers.IO) {
        staging.deleteRecursively()
        if (!copy.dir.renameTo(staging)) return@withContext false
        File(staging, PhotoStore.DIR).mkdirs()
        File(staging, READY).writeText(System.currentTimeMillis().toString())
        true
    }

    /** Deleting a put-aside copy (only when the user asks and confirms). */
    suspend fun delete(copy: SavedCopy) = withContext(Dispatchers.IO) { copy.dir.deleteRecursively() }

    sealed interface DbCheck {
        data class Ok(val version: Int, val expenses: Int) : DbCheck
        data object Newer : DbCheck
        data object NotOurs : DbCheck
        data class Damaged(val detail: String) : DbCheck
    }

    companion object {
        private const val TAG = "Restorer"
        const val STAGING = "restore-staging"
        const val BEFORE = "before-restore"
        private const val READY = "READY"
        private const val SPARE = 50L * 1024 * 1024
        private val DB_FILES = listOf("", "-wal", "-shm", "-journal")

        private fun safeName(name: String) =
            name.isNotEmpty() && '/' !in name && '\\' !in name && name != "." && name != ".."

        fun checkDatabase(file: File, currentSchema: Int): DbCheck = runCatching {
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                val integrity = db.rawQuery("PRAGMA integrity_check", null).use { it.moveToFirst(); it.getString(0) }
                if (integrity != "ok") return DbCheck.Damaged(integrity)
                val tables = db.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table'", null).use { c ->
                    buildSet { while (c.moveToNext()) add(c.getString(0)) }
                }
                if (listOf("receipts", "items", "categories", "room_master_table").any { it !in tables }) return DbCheck.NotOurs
                if (db.version > currentSchema) return DbCheck.Newer
                if (db.version < 1) return DbCheck.NotOurs
                val expenses = db.rawQuery("SELECT COUNT(*) FROM receipts WHERE deletedAt IS NULL", null)
                    .use { it.moveToFirst(); it.getInt(0) }
                DbCheck.Ok(db.version, expenses)
            }
        }.getOrElse { DbCheck.Damaged(it.message ?: it.javaClass.simpleName) }

        /**
         * At start, before anything opens the database: if a restore is ready, put the current data
         * aside and move the backup in. If moving in fails, the current data goes back.
         */
        fun applyPending(context: Context) {
            val staging = File(context.filesDir, STAGING)
            if (!File(staging, READY).isFile) return
            val dbFile = context.getDatabasePath(Exporter.DB_NAME)
            val photos = File(context.filesDir, PhotoStore.DIR)
            val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss"))
            val aside = File(File(context.filesDir, BEFORE), stamp).apply { mkdirs() }
            val moved = mutableListOf<Pair<File, File>>()
            fun move(from: File, to: File): Boolean {
                if (!from.exists()) return true
                if (!from.renameTo(to)) return false
                moved += from to to
                return true
            }
            try {
                // 1. Current data aside (the database together with its WAL, so it stays consistent).
                for (s in DB_FILES) check(move(File(dbFile.path + s), File(aside, Exporter.DB_NAME + s))) { "can't move ${dbFile.name}$s" }
                check(move(photos, File(aside, PhotoStore.DIR))) { "can't move photos" }
                // 2. The backup in.
                dbFile.parentFile?.mkdirs()
                for (s in DB_FILES) check(move(File(staging, Exporter.DB_NAME + s), File(dbFile.path + s))) { "can't move backup database" }
                val newPhotos = File(staging, PhotoStore.DIR)
                if (newPhotos.exists()) check(move(newPhotos, photos)) { "can't move backup photos" } else photos.mkdirs()
                staging.deleteRecursively()
                if (!File(aside, Exporter.DB_NAME).exists()) aside.deleteRecursively() // nothing was there (fresh install)
                Log.i(TAG, "restored; previous data in ${aside.name}")
            } catch (e: Exception) {
                Log.e(TAG, "restore failed, putting the current data back", e)
                for ((from, to) in moved.asReversed()) to.renameTo(from)
                File(staging, READY).delete()
            }
        }

        /** Start the app again in a new process (the database is opened fresh). */
        fun restart(context: Context) {
            val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
            context.startActivity(Intent.makeRestartActivityTask(launch.component))
            Runtime.getRuntime().exit(0)
        }
    }
}
