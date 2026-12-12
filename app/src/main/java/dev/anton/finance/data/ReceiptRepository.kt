package dev.anton.finance.data

import dev.anton.finance.data.db.CategoryDao
import dev.anton.finance.data.db.CategoryEntity
import dev.anton.finance.data.db.CategorySource
import dev.anton.finance.data.db.CurrencyDao
import dev.anton.finance.data.db.CurrencyEntity
import dev.anton.finance.data.db.ItemEntity
import dev.anton.finance.data.db.ReceiptDao
import dev.anton.finance.data.db.ReceiptEntity
import dev.anton.finance.data.db.ReceiptListRow
import dev.anton.finance.data.db.ReceiptSource
import dev.anton.finance.data.db.ReceiptStatus
import dev.anton.finance.data.db.ReceiptType
import kotlinx.coroutines.flow.Flow

class ReceiptRepository(
    private val receiptDao: ReceiptDao,
    private val categoryDao: CategoryDao,
    private val currencyDao: CurrencyDao,
) {
    fun observeCurrencies(): Flow<List<CurrencyEntity>> = currencyDao.observeAll()

    suspend fun addCurrency(code: String) =
        currencyDao.insert(CurrencyEntity(code = code, position = currencyDao.nextPosition()))

    suspend fun setDefaultCurrency(code: String) = currencyDao.setDefault(code)

    suspend fun setMainCurrency(code: String) = currencyDao.setMain(code)

    suspend fun setCurrencyShown(code: String, shown: Boolean) = currencyDao.setShown(code, shown)

    suspend fun removeCurrency(code: String) = currencyDao.deleteIfNotDefault(code)

    fun observeReceiptList(): Flow<List<ReceiptListRow>> = receiptDao.observeReceiptList(trash = false)

    fun observeCategoryReceipts(categoryId: Long): Flow<List<ReceiptListRow>> =
        receiptDao.observeCategoryReceipts(categoryId)

    fun observeAccountReceipts(accountId: Long): Flow<List<ReceiptListRow>> =
        receiptDao.observeAccountReceipts(accountId)

    suspend fun loadForEdit(id: Long): Pair<ReceiptEntity, List<ItemEntity>>? =
        receiptDao.receiptById(id)?.let { it to receiptDao.itemsOf(id) }

    suspend fun updateExpense(
        id: Long, at: Long, note: String?, accountId: Long?, amount: Long?, currency: String?, categoryId: Long?,
        auto: dev.anton.finance.data.db.AutoItem? = null,
    ) = receiptDao.updateExpense(id, at, note, accountId, amount, currency, categoryId, auto)

    suspend fun confirmRecognized(id: Long) = receiptDao.confirmNoQr(id)

    fun observeTrash(): Flow<List<ReceiptListRow>> = receiptDao.observeReceiptList(trash = true)

    /** Soft delete. Nothing is erased: the receipt can be restored from the trash. */
    suspend fun moveToTrash(id: Long) = receiptDao.moveToTrash(id, System.currentTimeMillis())

    suspend fun moveToTrash(ids: List<Long>) = receiptDao.moveToTrash(ids, System.currentTimeMillis())

    suspend fun restore(id: Long) = receiptDao.restore(id)

    fun observeCategories(): Flow<List<CategoryEntity>> = categoryDao.observeActive()

    /** Manual expense = a receipt with a single item, so statistics treat everything the same way. */
    suspend fun addManualExpense(
        amount: Long,
        currency: String,
        categoryId: Long?,
        categoryName: String?,
        occurredAt: Long,
        note: String?,
        accountId: Long? = null,
        /** "Auto": the category was guessed from the name (or is left to automatic categorisation if null). */
        auto: Boolean = false,
    ): Long {
        require(amount > 0) { "Amount must be positive" }
        val receipt = ReceiptEntity(
            source = ReceiptSource.MANUAL,
            type = ReceiptType.SALE,
            status = ReceiptStatus.MANUAL,
            issuedAt = occurredAt,
            totalAmount = amount,
            currency = currency,
            note = note,
            createdAt = System.currentTimeMillis(),
            accountId = accountId,
        )
        val item = ItemEntity(
            receiptId = 0,
            position = 0,
            name = note ?: categoryName ?: "Expense",
            // With Auto the name is matched like a receipt item (rules, dictionary, AI).
            normalizedName = if (auto) note?.let { dev.anton.finance.fiscal.ItemNames.normalize(it) } else null,
            quantity = 1000,
            unitPrice = amount,
            totalAmount = amount,
            categoryId = categoryId,
            categorySource = when {
                categoryId == null -> null
                auto -> CategorySource.AUTO
                else -> CategorySource.MANUAL
            },
        )
        return receiptDao.insertManual(receipt, item)
    }
}
