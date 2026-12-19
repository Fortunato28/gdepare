package dev.anton.finance.data.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Schema changes: bump [version], add an AutoMigration or a manual Migration,
 * commit the new JSON from app/schemas/ and add a MigrationTestHelper test.
 * Never use fallbackToDestructiveMigration.
 */
@Database(
    entities = [
        MerchantEntity::class,
        StoreEntity::class,
        ReceiptEntity::class,
        ReceiptPhotoEntity::class,
        RawReceiptEntity::class,
        ItemEntity::class,
        CategoryEntity::class,
        CategoryRuleEntity::class,
        CurrencyEntity::class,
        ExchangeRateEntity::class,
        WalletPaymentEntity::class,
        AccountEntity::class,
        AccountAdjustmentEntity::class,
        RecurringEntity::class,
        OcrResultEntity::class,
        ProductEntity::class,
        CatalogOutboxEntity::class,
    ],
    version = 18,
    exportSchema = true,
    autoMigrations = [
        // v3: receipts.invoiceType, raw_receipts.errorMessage/attempts, items.gtin, stores index.
        AutoMigration(from = 2, to = 3),
        // v4: receipts.deletedAt (trash).
        AutoMigration(from = 3, to = 4),
        // v7: currencies.isMain, exchange_rates table; EUR becomes the main currency.
        AutoMigration(from = 6, to = 7, spec = Migration6To7::class),
        // v8: currencies.isShown; RSD main, EUR also shown, THB added.
        AutoMigration(from = 7, to = 8, spec = Migration7To8::class),
        // v9: wallet_payments (card payments from Google Wallet notifications).
        AutoMigration(from = 8, to = 9),
        // v10: wallet_payments.notificationKey.
        AutoMigration(from = 9, to = 10),
        // v11: accounts, account_adjustments, receipts.accountId; a default "Cash" account.
        AutoMigration(from = 10, to = 11, spec = Migration10To11::class),
        // v12: recurring_expenses, receipts.recurringId.
        AutoMigration(from = 11, to = 12),
        // v13: ocr_results (recognised text of receipts without QR).
        AutoMigration(from = 12, to = 13),
        // v14: categories.stableKey; Sports nutrition moves from Groceries to Training.
        AutoMigration(from = 13, to = 14, spec = Migration13To14::class),
        // v15: products (cache of Open Food Facts / AI / catalog answers).
        AutoMigration(from = 14, to = 15),
        // v16: catalog_outbox (corrections waiting to be shared).
        AutoMigration(from = 15, to = 16),
        // v17: products.place, catalog_outbox.place (answers that depend on the kind of place).
        AutoMigration(from = 16, to = 17, spec = Migration16To17::class),
        // v18: items.notMine (paid for someone else; a mark for later analyses).
        AutoMigration(from = 17, to = 18),
    ],
)
abstract class FinanceDatabase : RoomDatabase() {
    abstract fun receiptDao(): ReceiptDao
    abstract fun categoryDao(): CategoryDao
    abstract fun currencyDao(): CurrencyDao
    abstract fun captureDao(): CaptureDao
    abstract fun fetchDao(): FetchDao
    abstract fun categorizeDao(): CategorizeDao
    abstract fun ratesDao(): RatesDao
    abstract fun walletDao(): WalletDao
    abstract fun accountDao(): AccountDao
    abstract fun recurringDao(): RecurringDao
    abstract fun statsDao(): StatsDao
    abstract fun photoDao(): PhotoDao
    abstract fun ocrDao(): OcrDao
    abstract fun productDao(): ProductDao

    companion object {
        const val FILE_NAME = "finance.db"

        fun create(context: Context): FinanceDatabase =
            Room.databaseBuilder(context, FinanceDatabase::class.java, FILE_NAME)
                .addMigrations(*ALL_MIGRATIONS)
                .addCallback(SeedCallback)
                .build()
    }
}

/** Runs only once, when the database file is first created (fresh install). */
private object SeedCallback : RoomDatabase.Callback() {
    override fun onCreate(db: SupportSQLiteDatabase) = Seed.seedAll(db)
}
