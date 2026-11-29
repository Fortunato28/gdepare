package dev.anton.finance.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

data class ReceiptMoment(val occurredAt: Long, val currency: String)

@Dao
interface RatesDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(rates: List<ExchangeRateEntity>)

    @Query("SELECT * FROM exchange_rates")
    fun observeAll(): Flow<List<ExchangeRateEntity>>

    @Query("SELECT DISTINCT date FROM exchange_rates")
    suspend fun dates(): List<String>

    /** Dates that have a rate for every one of [count] codes. */
    @Query("SELECT date FROM exchange_rates WHERE code IN (:codes) GROUP BY date HAVING COUNT(DISTINCT code) = :count")
    suspend fun completeDates(codes: List<String>, count: Int): List<String>

    @Query("SELECT MAX(fetchedAt) FROM exchange_rates")
    fun observeLastFetch(): Flow<Long?>

    @Query("SELECT MAX(date) FROM exchange_rates")
    fun observeLatestDate(): Flow<String?>

    /** Codes rates are kept for: the currency list plus every currency used by a receipt. */
    @Query("SELECT code FROM currencies UNION SELECT DISTINCT currency FROM receipts")
    suspend fun codesOfInterest(): List<String>

    @Query("SELECT code FROM currencies WHERE isMain = 1")
    suspend fun mainCurrency(): String?

    @Query("SELECT code FROM currencies WHERE isMain = 1 OR isShown = 1")
    suspend fun shownCurrencies(): List<String>

    @Query("SELECT COALESCE(issuedAt, createdAt) AS occurredAt, currency FROM receipts WHERE deletedAt IS NULL")
    suspend fun receiptMoments(): List<ReceiptMoment>
}
