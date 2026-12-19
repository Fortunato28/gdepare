package dev.anton.finance.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

// Conventions:
// - Money: Long in minor units, always 1/100 of the currency unit (1 RSD = 100 para).
//   Never Float/Double.
// - Quantity: Long in thousandths (1 pc = 1000).
// - Time: UTC epoch millis. Shown in the phone's time zone.

/** A company, identified by its tax number (PIB). */
@Entity(
    tableName = "merchants",
    indices = [Index(value = ["pib"], unique = true)],
)
data class MerchantEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val pib: String,
    val name: String,
)

/** A point of sale belonging to a merchant. */
@Entity(
    tableName = "stores",
    foreignKeys = [
        ForeignKey(
            entity = MerchantEntity::class,
            parentColumns = ["id"],
            childColumns = ["merchantId"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [Index("merchantId"), Index(value = ["merchantId", "locationCode"])],
)
data class StoreEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val merchantId: Long,
    val name: String,
    val address: String? = null,
    /** Point-of-sale code from the fiscal receipt, if present. */
    val locationCode: String? = null,
)

@Entity(
    tableName = "receipts",
    foreignKeys = [
        ForeignKey(
            entity = StoreEntity::class,
            parentColumns = ["id"],
            childColumns = ["storeId"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [
        Index("accountId"),
        // Unique fiscal receipt number: a re-scan of the same receipt must not create a duplicate.
        // SQLite allows many NULLs in a unique index, so manual / no-QR receipts are fine.
        Index(value = ["pfrNumber"], unique = true),
        Index("storeId"),
        Index("issuedAt"),
    ],
)
data class ReceiptEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val source: ReceiptSource,
    val type: ReceiptType = ReceiptType.SALE,
    val status: ReceiptStatus,
    /** Fiscal receipt number (PFR). Null for manual receipts and until downloaded. */
    val pfrNumber: String? = null,
    /** When the purchase happened (UTC millis). Null until known (e.g. not downloaded yet). */
    val issuedAt: Long? = null,
    /** Total in para. Null until known. */
    val totalAmount: Long? = null,
    @ColumnInfo(defaultValue = "RSD") val currency: String = "RSD",
    val paymentMethod: String? = null,
    val storeId: Long? = null,
    val note: String? = null,
    /** TaxCore invoice type (0 normal, 1 pro forma, 2 copy, 3 training, 4 advance). Null if not fiscal. */
    val invoiceType: Int? = null,
    /** When the record was created in the app (UTC millis). */
    val createdAt: Long,
    /** Soft delete: set when moved to the trash. Data and photos are kept and can be restored. */
    val deletedAt: Long? = null,
    /** Account the money was spent from (no FK: added in v11 as a plain column). Null = not assigned. */
    val accountId: Long? = null,
    /** Recurring expense that created this receipt (plain column, v12). */
    val recurringId: Long? = null,
)

@Entity(
    tableName = "receipt_photos",
    foreignKeys = [
        ForeignKey(
            entity = ReceiptEntity::class,
            parentColumns = ["id"],
            childColumns = ["receiptId"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [Index("receiptId")],
)
data class ReceiptPhotoEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val receiptId: Long,
    /** Path relative to filesDir, e.g. "receipts/123_1.jpg". */
    val relativePath: String,
    val takenAt: Long,
    val position: Int,
)

/** Raw data for re-parsing: QR URL and the full server response. */
@Entity(
    tableName = "raw_receipts",
    foreignKeys = [
        ForeignKey(
            entity = ReceiptEntity::class,
            parentColumns = ["id"],
            childColumns = ["receiptId"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [Index("receiptId")],
)
data class RawReceiptEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val receiptId: Long,
    val qrUrl: String,
    val httpStatus: Int? = null,
    val responseBody: String? = null,
    val fetchedAt: Long? = null,
    val parserVersion: Int? = null,
    /** Last download/parse error, null after success. */
    val errorMessage: String? = null,
    @ColumnInfo(defaultValue = "0") val attempts: Int = 0,
)

@Entity(
    tableName = "items",
    foreignKeys = [
        ForeignKey(
            entity = ReceiptEntity::class,
            parentColumns = ["id"],
            childColumns = ["receiptId"],
            onDelete = ForeignKey.RESTRICT,
        ),
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["categoryId"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [Index("receiptId"), Index("categoryId"), Index("normalizedName")],
)
data class ItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val receiptId: Long,
    val position: Int,
    /** Name exactly as printed on the receipt. */
    val name: String,
    val normalizedName: String? = null,
    /** Quantity in thousandths. */
    val quantity: Long,
    /** Unit price in para. */
    val unitPrice: Long,
    /** Line total in para. */
    val totalAmount: Long,
    /** Barcode (EAN) from the fiscal receipt, if present. */
    val gtin: String? = null,
    /** VAT label as printed on the receipt (e.g. "Ђ", "Е"). */
    val vatLabel: String? = null,
    /** VAT rate in basis points (20% = 2000). */
    val vatRateBp: Int? = null,
    val categoryId: Long? = null,
    val categorySource: CategorySource? = null,
    /**
     * Paid for someone else (a friend's dish): only a mark. Spending and statistics count it as usual;
     * analyses of what I eat or use (nutrition later) skip it.
     */
    @androidx.room.ColumnInfo(defaultValue = "0") val notMine: Boolean = false,
)

@Entity(
    tableName = "categories",
    foreignKeys = [
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["parentId"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [Index("parentId")],
)
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val parentId: Long? = null,
    /** ARGB color. */
    val color: Long? = null,
    val icon: String? = null,
    @ColumnInfo(defaultValue = "0") val archived: Boolean = false,
    @ColumnInfo(defaultValue = "0") val position: Int = 0,
    /**
     * Stable key of a starter category ("groceries.fish_seafood"), the same on every phone whatever
     * the category is called; used by automatic categorisation and the shared product catalog.
     * Null for my own categories.
     */
    val stableKey: String? = null,
)

/** Normalized item name pattern -> category. */
@Entity(
    tableName = "category_rules",
    foreignKeys = [
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["categoryId"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [Index(value = ["pattern"], unique = true), Index("categoryId")],
)
data class CategoryRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val pattern: String,
    val categoryId: Long,
    val createdAt: Long,
)

/**
 * A card payment caught from a Google Wallet notification. The raw notification text is always kept.
 * Insurance for receipts I forgot to scan: matched to receipts by amount, currency and time.
 */
@Entity(
    tableName = "wallet_payments",
    foreignKeys = [
        ForeignKey(
            entity = ReceiptEntity::class,
            parentColumns = ["id"],
            childColumns = ["receiptId"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [
        Index("receiptId"),
        // The same notification can be posted again (updates): keep one row.
        Index(value = ["packageName", "postedAt", "text"], unique = true),
    ],
)
data class WalletPaymentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val packageName: String,
    /** Notification time (UTC millis). */
    val postedAt: Long,
    val title: String?,
    val text: String?,
    val bigText: String?,
    /** Merchant name as the payment terminal sends it (differs from the fiscal receipt). */
    val merchant: String?,
    /** Minor units (1/100). */
    val amount: Long?,
    val currency: String?,
    /** E.g. "TBC CARD VISA GOLD ••4821". */
    val card: String?,
    /** StatusBarNotification key, to close the Wallet notification later (when its receipt arrives). */
    val notificationKey: String? = null,
    val status: PaymentStatus = PaymentStatus.UNMATCHED,
    val receiptId: Long? = null,
    val createdAt: Long,
)

/**
 * A subscription / rent / any regular payment: an expense is created automatically on every due date.
 * Due dates are computed from [startDate] (monthly on the same day of month, clamped to short months).
 */
@Entity(tableName = "recurring_expenses")
data class RecurringEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** Minor units. */
    val amount: Long,
    val currency: String,
    val categoryId: Long,
    /** Null = default account at creation time. */
    val accountId: Long? = null,
    val frequency: Frequency,
    /** Every [interval] months/weeks/years/days. */
    @ColumnInfo(defaultValue = "1") val interval: Int = 1,
    /** ISO date of the first payment. */
    val startDate: String,
    /** ISO date after which nothing is created; null = no end. */
    val endDate: String? = null,
    @ColumnInfo(defaultValue = "0") val paused: Boolean = false,
    /** Due date of the last expense created (ISO); null = none yet. */
    val lastCreatedDate: String? = null,
    val createdAt: Long,
)

/** Where money is spent from: a bank account / card, cash, ... */
@Entity(tableName = "accounts")
data class AccountEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val icon: String?,
    val color: Long?,
    val currency: String,
    val kind: AccountKind = AccountKind.BANK,
    /**
     * Text that identifies this card in Google Wallet notifications, e.g. "4821" or "TBC".
     * A payment whose card text contains it is charged to this account.
     */
    val cardMatch: String? = null,
    @ColumnInfo(defaultValue = "0") val isDefault: Boolean = false,
    @ColumnInfo(defaultValue = "0") val archived: Boolean = false,
    @ColumnInfo(defaultValue = "0") val position: Int = 0,
    val createdAt: Long,
)

/**
 * Manual balance correction ("I actually have 12,000 RSD"): stored as the difference, so the history
 * of expenses is never rewritten. Balance = sum(adjustments) - expenses + refunds.
 */
@Entity(
    tableName = "account_adjustments",
    foreignKeys = [
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["id"],
            childColumns = ["accountId"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [Index("accountId")],
)
data class AccountAdjustmentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val accountId: Long,
    /** Minor units in the account currency, signed. */
    val amount: Long,
    val at: Long,
    val note: String? = null,
)

/**
 * Text recognised on the photos of a receipt without QR (stage 12). The raw text is always kept,
 * so better extraction rules can be re-run later. The extracted values are only a draft until confirmed.
 */
@Entity(
    tableName = "ocr_results",
    foreignKeys = [
        ForeignKey(
            entity = ReceiptEntity::class,
            parentColumns = ["id"],
            childColumns = ["receiptId"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [Index("receiptId")],
)
data class OcrResultEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val receiptId: Long,
    val text: String,
    val engine: String,
    val languages: String,
    /** Draft values (minor units, UTC millis). */
    val total: Long? = null,
    val currency: String? = null,
    val date: Long? = null,
    val shop: String? = null,
    val createdAt: Long,
)

/** Currencies available in the app. Exactly one is the default (initially RSD). */
@Entity(tableName = "currencies")
data class CurrencyEntity(
    /** ISO 4217 code, e.g. "RSD". */
    @PrimaryKey val code: String,
    @ColumnInfo(defaultValue = "0") val position: Int = 0,
    @ColumnInfo(defaultValue = "0") val isDefault: Boolean = false,
    /** Currency that totals are converted to and shown in (RSD by default). Exactly one; always shown. */
    @ColumnInfo(defaultValue = "0") val isMain: Boolean = false,
    /** Also show converted amounts in this currency ("≈ 26.18 EUR"). Unchecked = never shown. */
    @ColumnInfo(defaultValue = "0") val isShown: Boolean = false,
)

/**
 * Daily exchange rate: how many units of [code] one euro buys on [date] (EUR is the pivot).
 * Stored as a decimal string, never Double. Converting A -> B = amount * perEur(B) / perEur(A).
 */
@Entity(tableName = "exchange_rates", primaryKeys = ["date", "code"])
data class ExchangeRateEntity(
    /** ISO date "2026-11-28" (the rate source's date). */
    val date: String,
    /** ISO 4217 code, upper case. */
    val code: String,
    val perEur: String,
    val source: String,
    val fetchedAt: Long,
)

/**
 * What is known about a product from outside sources (Open Food Facts, AI, later the shared catalog),
 * cached so that the same product is never looked up twice. Keyed by barcode and/or normalized name.
 * [categoryKey] null = looked up, nothing found. [payload] keeps the source's raw answer (JSON) so that
 * more can be extracted later (e.g. nutrition) without asking again.
 */
@Entity(
    tableName = "products",
    indices = [Index("gtin"), Index("normalizedName")],
)
data class ProductEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val gtin: String? = null,
    val normalizedName: String? = null,
    /** OFF, AI, CATALOG. */
    val source: String,
    val categoryKey: String? = null,
    /** Product name from the source ("Tunjevina" for "Tunj.kom. sop.soku"). */
    val productName: String? = null,
    val payload: String? = null,
    val updatedAt: Long,
    /**
     * Kind of place the answer is for, when it depends on it ([dev.anton.finance.autocat.ShopKind.place]):
     * "restaurant", "cafe", ... A cola is a restaurant drink in a restaurant and groceries in a shop.
     * "" = an ordinary shop (and every answer that doesn't depend on the place).
     */
    @ColumnInfo(defaultValue = "") val place: String = "",
)

/** My corrections (and AI answers) waiting to be sent to the shared catalog's collector. */
@Entity(tableName = "catalog_outbox")
data class CatalogOutboxEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val normalizedName: String,
    val gtin: String? = null,
    val categoryKey: String,
    /** manual | ai */
    val origin: String,
    val createdAt: Long,
    /** Kind of place it was bought at ("" = a shop), as in [ProductEntity.place]. */
    @ColumnInfo(defaultValue = "") val place: String = "",
)
