package dev.anton.finance.export

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.sqlite.db.SupportSQLiteOpenHelper
import dev.anton.finance.BuildConfig
import dev.anton.finance.data.PhotoStore
import dev.anton.finance.util.Time
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** What the export screen shows. */
sealed interface ExportState {
    data object Idle : ExportState
    data class Working(val done: Int, val total: Int) : ExportState
    data class Ready(val file: File) : ExportState
    data class Failed(val reason: String) : ExportState
}

/**
 * Export: one zip with the whole database and all receipt photos, shared with the system Share
 * sheet or saved with the file picker. A backup the user owns (and the step before cleaning up photos).
 *
 * The database is copied with `VACUUM INTO`: a consistent snapshot even while the app writes,
 * WAL included, without closing Room. Photos are copied as they are. The zip is built in
 * cacheDir/exports (only the newest export is kept there) and nothing is uploaded anywhere.
 */
class Exporter(
    private val context: Context,
    private val db: () -> SupportSQLiteOpenHelper,
    private val schemaVersion: Int,
) {
    private val _state = MutableStateFlow<ExportState>(ExportState.Idle)
    val state: StateFlow<ExportState> = _state

    private val dir get() = File(context.cacheDir, DIR)

    /** Photos, and an estimate of the zip size in bytes (database + photos). */
    suspend fun estimate(): Pair<Int, Long> = withContext(Dispatchers.IO) {
        val photos = photoFiles()
        val dbFile = context.getDatabasePath(DB_NAME)
        photos.size to (photos.sumOf { it.length() } + dbFile.length() + File(dbFile.path + "-wal").length())
    }

    suspend fun create() = withContext(Dispatchers.IO) {
        if (_state.value is ExportState.Working) return@withContext
        _state.value = ExportState.Working(0, 0)
        runCatching {
            dir.deleteRecursively()
            dir.mkdirs()
            val needed = estimate().second
            if (dir.usableSpace < needed + 50L * 1024 * 1024) error("not enough space")
            val snapshot = File(dir, DB_NAME)
            db().writableDatabase.execSQL("VACUUM INTO '" + snapshot.path.replace("'", "''") + "'")
            val photos = photoFiles()
            val stamp = LocalDateTime.now(Time.ZONE).format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm"))
            val zip = File(dir, "GdePare-$stamp.zip")
            val files = listOf("$DB_NAME" to snapshot) + photos.map { "${PhotoStore.DIR}/${it.name}" to it }
            zip.outputStream().use { out ->
                ExportZip.write(out, files, listOf("export.json" to info(photos.size), "README.txt" to README)) { done, total ->
                    _state.value = ExportState.Working(done, total)
                }
            }
            snapshot.delete()
            zip
        }.onSuccess { _state.value = ExportState.Ready(it) }
            .onFailure {
                Log.w(TAG, "export failed", it)
                dir.deleteRecursively()
                _state.value = ExportState.Failed(it.message ?: it.javaClass.simpleName)
            }
    }

    /** Copy the ready zip to a place the user picked (Downloads, a USB stick, a cloud folder...). */
    suspend fun saveTo(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        val file = (_state.value as? ExportState.Ready)?.file ?: return@withContext false
        runCatching {
            context.contentResolver.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out, 1 shl 16) } }
        }.onFailure { Log.w(TAG, "save failed", it) }.isSuccess
    }

    fun reset() {
        if (_state.value !is ExportState.Working) _state.value = ExportState.Idle
    }

    private fun photoFiles(): List<File> =
        File(context.filesDir, PhotoStore.DIR).listFiles { f -> f.isFile }.orEmpty().sortedBy { it.name }

    private fun info(photos: Int) = """
        {
          "app": "GdePare",
          "versionName": "${BuildConfig.VERSION_NAME}",
          "versionCode": ${BuildConfig.VERSION_CODE},
          "schemaVersion": $schemaVersion,
          "createdAt": "${java.time.Instant.now()}",
          "database": "$DB_NAME",
          "photos": $photos
        }
    """.trimIndent() + "\n"

    companion object {
        const val DIR = "exports"
        const val DB_NAME = "finance.db"
        private const val TAG = "Exporter"
        private val README = """
            GdePare export

            finance.db   - the whole database (SQLite). Open with any SQLite tool, e.g. `sqlite3 finance.db`.
                           Money is stored as whole cents (1 RSD = 100), times as UTC epoch milliseconds.
            receipts/    - all receipt photos; receipt_photos.relativePath in the database points to them.
            export.json  - app version, database schema version, when the export was made.

            Nothing in this file was sent anywhere by GdePare. Keep it somewhere safe.
        """.trimIndent() + "\n"
    }
}
