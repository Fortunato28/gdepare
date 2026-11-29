package dev.anton.finance.recurring

import dev.anton.finance.data.db.RecurringDao
import dev.anton.finance.data.db.RecurringEntity
import dev.anton.finance.util.Time
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.flow.Flow

class RecurringRepository(
    private val dao: RecurringDao,
    private val today: () -> LocalDate = Time::today,
    private val clock: () -> Long = System::currentTimeMillis,
    /** After expenses were created (notify, match Google Wallet payments). */
    private val onCreated: suspend (List<Created>) -> Unit = {},
) {
    fun observeAll(): Flow<List<RecurringEntity>> = dao.observeAll()

    suspend fun save(r: RecurringEntity): Long {
        val id = if (r.id == 0L) dao.insert(r) else r.id.also { dao.update(r) }
        createDue()
        return id
    }

    suspend fun delete(id: Long) = dao.delete(id)

    suspend fun delete(ids: Collection<Long>) = ids.forEach { dao.delete(it) }

    /** Data to pre-fill "make recurring" from an existing receipt. */
    suspend fun fromReceipt(receiptId: Long): RecurringEntity? {
        val r = dao.receipt(receiptId) ?: return null
        val amount = r.totalAmount ?: return null
        val date = Time.localDate(r.issuedAt ?: r.createdAt)
        return RecurringEntity(
            name = r.note ?: dao.storeName(receiptId) ?: dao.merchantName(receiptId).orEmpty(),
            amount = amount,
            currency = r.currency,
            categoryId = dao.topCategory(receiptId) ?: dao.categoryIdByName("Subscriptions") ?: 0,
            accountId = r.accountId,
            frequency = dev.anton.finance.data.db.Frequency.MONTHLY,
            startDate = date.toString(),
            // This receipt is the first payment: it must not be created again.
            lastCreatedDate = date.toString(),
            createdAt = clock(),
        )
    }

    suspend fun linkReceipt(receiptId: Long, recurringId: Long) = dao.linkReceipt(receiptId, recurringId)

    /**
     * Creates every expense that is due (today or missed days), each exactly once.
     * New recurring expenses do not back-fill dates before today unless the start date is in the past
     * (then the missed payments are created too: the subscription was really paid).
     */
    data class Created(val receiptId: Long, val name: String, val amount: Long, val currency: String)

    suspend fun createDue(): Int {
        val created = mutableListOf<Created>()
        for (r in dao.active()) {
            val start = LocalDate.parse(r.startDate)
            val dates = Schedule.due(
                start = start,
                frequency = r.frequency,
                interval = r.interval,
                after = r.lastCreatedDate?.let(LocalDate::parse),
                upTo = today(),
                end = r.endDate?.let(LocalDate::parse),
            )
            for (d in dates) {
                val at = Time.toEpochMillis(d, LocalTime.NOON)
                val id = dao.createOccurrence(r, d.toString(), at, clock())
                if (id > 0) created += Created(id, r.name, r.amount, r.currency)
            }
        }
        if (created.isNotEmpty()) onCreated(created)
        return created.size
    }

    fun nextDate(r: RecurringEntity): LocalDate? = Schedule.next(
        LocalDate.parse(r.startDate), r.frequency, r.interval,
        r.lastCreatedDate?.let(LocalDate::parse), r.endDate?.let(LocalDate::parse),
    )
}
