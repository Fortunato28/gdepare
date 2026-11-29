package dev.anton.finance.storage

import dev.anton.finance.data.PhotoStore
import dev.anton.finance.data.db.PhotoDao
import dev.anton.finance.util.Time
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class CleanupResult(val photos: Int, val bytes: Long)

/**
 * The only place where receipt photos are ever deleted (CLAUDE.md, stage 11): photos older than the
 * chosen period, of downloaded receipts only. Receipt rows, items and raw responses stay.
 */
class PhotoCleaner(
    private val dao: PhotoDao,
    private val store: PhotoStore,
    private val today: () -> LocalDate = Time::today,
) {
    fun cutoff(months: Int): Long = Time.toEpochMillis(today().minusMonths(months.toLong()), LocalTime.MIDNIGHT)

    suspend fun preview(months: Int): CleanupResult = withContext(Dispatchers.IO) {
        if (months <= 0) return@withContext CleanupResult(0, 0)
        val list = dao.removable(cutoff(months))
        CleanupResult(list.size, list.sumOf { store.file(it.relativePath).length() })
    }

    suspend fun clean(months: Int): CleanupResult = withContext(Dispatchers.IO) {
        if (months <= 0) return@withContext CleanupResult(0, 0)
        var count = 0
        var bytes = 0L
        for (p in dao.removable(cutoff(months))) {
            val f = store.file(p.relativePath)
            val size = f.length()
            // Row goes only after the file is really gone (or was already missing).
            if (!f.exists() || f.delete()) {
                dao.deleteRow(p.id)
                count++
                bytes += size
            }
        }
        CleanupResult(count, bytes)
    }
}
