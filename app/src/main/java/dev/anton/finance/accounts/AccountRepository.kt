package dev.anton.finance.accounts

import dev.anton.finance.data.db.AccountAdjustmentEntity
import dev.anton.finance.data.db.AccountDao
import dev.anton.finance.data.db.AccountEntity
import dev.anton.finance.data.db.AccountKind
import dev.anton.finance.data.db.ReceiptType
import dev.anton.finance.rates.CurrencyConverter
import dev.anton.finance.util.Time
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first

data class AccountWithBalance(
    val account: AccountEntity,
    /** Minor units in the account currency. */
    val balance: Long,
    /** Some expenses were in another currency and converted at the daily rate. */
    val approximate: Boolean,
    /** False if some expense could not be converted (no rate yet): balance excludes it. */
    val complete: Boolean,
)

class AccountRepository(
    private val dao: AccountDao,
    private val converter: () -> Flow<CurrencyConverter>,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    fun observeAccounts(): Flow<List<AccountWithBalance>> = combine(
        dao.observeAll(),
        dao.observeAdjustments(),
        dao.observeSpends(),
        converter(),
    ) { accounts, adjustments, spends, conv ->
        val adjByAccount = adjustments.groupBy { it.accountId }
        val spendByAccount = spends.groupBy { it.accountId }
        accounts.map { a ->
            var balance = adjByAccount[a.id].orEmpty().sumOf { it.amount }
            var approximate = false
            var complete = true
            spendByAccount[a.id].orEmpty().forEach { s ->
                val amount = if (s.currency == a.currency) {
                    s.totalAmount
                } else {
                    approximate = true
                    conv.convert(s.totalAmount, s.currency, a.currency, Time.localDate(s.occurredAt))
                        ?: run { complete = false; 0L }
                }
                balance += if (s.type == ReceiptType.REFUND) amount else -amount
            }
            AccountWithBalance(a, balance, approximate, complete)
        }
    }

    fun observeAdjustments(): Flow<List<AccountAdjustmentEntity>> = dao.observeAdjustments()

    suspend fun add(
        name: String, icon: String?, color: Long?, currency: String, kind: AccountKind, cardMatch: String?,
        startBalance: Long,
    ): Long {
        val id = dao.insert(
            AccountEntity(
                name = name.trim(), icon = icon, color = color, currency = currency, kind = kind,
                cardMatch = cardMatch?.trim()?.ifEmpty { null }, position = dao.nextPosition(), createdAt = clock(),
            ),
        )
        if (dao.defaultId() == null) dao.setDefault(id)
        if (startBalance != 0L) dao.insertAdjustment(AccountAdjustmentEntity(accountId = id, amount = startBalance, at = clock(), note = "Start"))
        return id
    }

    suspend fun update(
        id: Long, name: String, icon: String?, color: Long?, currency: String, kind: AccountKind,
        cardMatch: String?, archived: Boolean,
    ) = dao.update(id, name.trim(), icon, color, currency, kind, cardMatch?.trim()?.ifEmpty { null }, archived)

    suspend fun setDefault(id: Long) = dao.setDefault(id)

    suspend fun delete(id: Long, moveTo: Long) = dao.delete(id, moveTo)

    /** "I actually have [target]": stores the difference as a correction. */
    suspend fun setBalance(id: Long, target: Long) {
        val current = observeAccounts().first().firstOrNull { it.account.id == id }?.balance ?: 0L
        val diff = target - current
        if (diff != 0L) dao.insertAdjustment(AccountAdjustmentEntity(accountId = id, amount = diff, at = clock(), note = "Balance set"))
    }

    suspend fun defaultAccountId(): Long? = dao.defaultId()

    suspend fun setReceiptAccount(receiptId: Long, accountId: Long?) = dao.setReceiptAccount(receiptId, accountId)

    /** Downloaded fiscal receipt without an account: cash payment -> cash account, otherwise the default one. */
    suspend fun assignAfterDownload(receiptId: Long) {
        val method = dao.paymentMethodOf(receiptId).orEmpty()
        // Paid in cash: the cash account, even if the default (card) account was set when it was scanned.
        if (method == "CASH") dao.cashId()?.let { dao.setReceiptAccount(receiptId, it); return }
        if (dao.accountOf(receiptId) == null) dao.defaultId()?.let { dao.setReceiptAccount(receiptId, it) }
    }

    /** A card payment was linked to the receipt: the card tells the account (overrides the default guess). */
    suspend fun assignFromCard(receiptId: Long, card: String?) {
        val account = accountForCard(card)
        if (account != null) {
            dao.setReceiptAccount(receiptId, account)
        } else if (dao.accountOf(receiptId) == null) {
            dao.defaultId()?.let { dao.setReceiptAccount(receiptId, it) }
        }
    }

    internal suspend fun accountForCard(card: String?): Long? {
        if (card.isNullOrBlank()) return null
        return dao.active().firstOrNull { a ->
            val m = a.cardMatch?.trim()
            !m.isNullOrEmpty() && card.contains(m, ignoreCase = true)
        }?.id
    }
}
