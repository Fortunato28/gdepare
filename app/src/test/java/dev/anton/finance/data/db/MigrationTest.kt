package dev.anton.finance.data.db

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Runs on the PC (Robolectric). Uses exported schemas from app/schemas. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class MigrationTest {
    private val dbName = "migration-test.db"

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        FinanceDatabase::class.java,
    )

    @Test
    fun migrate1To2_keepsDataAndAddsCurrenciesAndCategories() {
        helper.createDatabase(dbName, 1).apply {
            // State as on the phone at v1: seeded categories + a manual receipt.
            Seed.categoriesV1.forEachIndexed { i, c ->
                execSQL(
                    "INSERT INTO categories (name, parentId, color, icon, archived, position) VALUES (?, NULL, ?, NULL, 0, ?)",
                    arrayOf<Any>(c.name, c.color, i),
                )
            }
            // A user category that happens to have the same name as a new starter one.
            execSQL("INSERT INTO categories (name, archived, position) VALUES ('Rent', 0, 50)")
            execSQL(
                "INSERT INTO receipts (source, type, status, totalAmount, currency, issuedAt, note, createdAt) " +
                    "VALUES ('MANUAL', 'SALE', 'FETCHED', 45000, 'RSD', 1000, 'Notre', 1000)",
            )
            execSQL(
                "INSERT INTO items (receiptId, position, name, quantity, unitPrice, totalAmount, categoryId, categorySource) " +
                    "VALUES (1, 0, 'Notre', 1000, 45000, 45000, 1, 'MANUAL')",
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(dbName, 2, true, MIGRATION_1_2)

        db.query("SELECT status, totalAmount, note FROM receipts").use {
            it.moveToFirst()
            assertEquals("MANUAL", it.getString(0))
            assertEquals(45000L, it.getLong(1))
            assertEquals("Notre", it.getString(2))
        }
        db.query("SELECT COUNT(*) FROM items WHERE categoryId = 1").use {
            it.moveToFirst(); assertEquals(1, it.getInt(0))
        }
        db.query("SELECT code FROM currencies WHERE isDefault = 1").use {
            it.moveToFirst(); assertEquals("RSD", it.getString(0))
        }
        db.query("SELECT COUNT(*) FROM currencies").use {
            it.moveToFirst(); assertEquals(3, it.getInt(0))
        }
        db.query("SELECT COUNT(*) FROM categories WHERE name = 'Rent'").use {
            it.moveToFirst(); assertEquals("existing name is not duplicated", 1, it.getInt(0))
        }
        db.query("SELECT COUNT(*) FROM categories").use {
            it.moveToFirst(); assertEquals(Seed.categoriesV1.size + Seed.categoriesV2.size, it.getInt(0))
        }
        db.query("SELECT name FROM categories ORDER BY position DESC LIMIT 1").use {
            it.moveToFirst(); assertEquals("Rent", it.getString(0)) // user's own position 50 stays
        }
        db.query("SELECT position FROM categories WHERE name = 'Other'").use {
            it.moveToFirst(); assertEquals(Seed.positionOf("Other"), it.getInt(0))
        }
        db.close()
    }

    @Test
    fun migrate2To3_keepsDataAndAddsColumns() {
        helper.createDatabase(dbName, 2).apply {
            execSQL("INSERT INTO categories (name, archived, position) VALUES ('Groceries', 0, 0)")
            execSQL(
                "INSERT INTO receipts (source, type, status, totalAmount, currency, issuedAt, note, createdAt) " +
                    "VALUES ('CAMERA', 'SALE', 'PENDING', NULL, 'RSD', NULL, NULL, 5)",
            )
            execSQL("INSERT INTO raw_receipts (receiptId, qrUrl) VALUES (1, 'https://suf.purs.gov.rs/v/?vl=x')")
            execSQL(
                "INSERT INTO items (receiptId, position, name, quantity, unitPrice, totalAmount) " +
                    "VALUES (1, 0, 'Milk', 1000, 100, 100)",
            )
            close()
        }
        val db = helper.runMigrationsAndValidate(dbName, 3, true)
        db.query("SELECT attempts, errorMessage, qrUrl FROM raw_receipts").use {
            it.moveToFirst()
            assertEquals(0, it.getInt(0))
            assertEquals(true, it.isNull(1))
            assertEquals("https://suf.purs.gov.rs/v/?vl=x", it.getString(2))
        }
        db.query("SELECT gtin, name FROM items").use {
            it.moveToFirst(); assertEquals(true, it.isNull(0)); assertEquals("Milk", it.getString(1))
        }
        db.query("SELECT invoiceType, status FROM receipts").use {
            it.moveToFirst(); assertEquals(true, it.isNull(0)); assertEquals("PENDING", it.getString(1))
        }
        db.close()
    }

    @Test
    fun migrate3To4_receiptsNotDeleted() {
        helper.createDatabase(dbName, 3).apply {
            execSQL("INSERT INTO receipts (source, type, status, currency, createdAt) VALUES ('MANUAL', 'SALE', 'MANUAL', 'RSD', 1)")
            close()
        }
        val db = helper.runMigrationsAndValidate(dbName, 4, true)
        db.query("SELECT deletedAt, status FROM receipts").use {
            it.moveToFirst(); assertEquals(true, it.isNull(0)); assertEquals("MANUAL", it.getString(1))
        }
        db.close()
    }

    @Test
    fun migrate4To5_setsStarterIconsButKeepsOwn() {
        helper.createDatabase(dbName, 4).apply {
            execSQL("INSERT INTO categories (name, archived, position) VALUES ('Groceries', 0, 0)")
            execSQL("INSERT INTO categories (name, icon, archived, position) VALUES ('Rent', 'X', 0, 1)")
            execSQL("INSERT INTO categories (name, archived, position) VALUES ('My own', 0, 2)")
            close()
        }
        val db = helper.runMigrationsAndValidate(dbName, 5, true, MIGRATION_4_5)
        db.query("SELECT name, icon FROM categories ORDER BY position").use {
            it.moveToNext(); assertEquals("🛒", it.getString(1))
            it.moveToNext(); assertEquals("X", it.getString(1))
            it.moveToNext(); assertEquals(true, it.isNull(1))
        }
        db.close()
    }

    @Test
    fun migrate5To6_subcategoriesAndSex() {
        helper.createDatabase(dbName, 5).apply {
            Seed.categoriesV1.forEachIndexed { i, c ->
                execSQL("INSERT INTO categories (name, color, icon, archived, position) VALUES (?, ?, ?, 0, ?)",
                    arrayOf<Any?>(c.name, c.color, if (c.name == "Subscriptions") "🔁" else null, i))
            }
            // user already made a "Meat" under Groceries
            execSQL("INSERT INTO categories (name, parentId, archived, position) VALUES ('Meat', 1, 0, 99)")
            close()
        }
        val db = helper.runMigrationsAndValidate(dbName, 6, true, MIGRATION_5_6)
        db.query("SELECT icon FROM categories WHERE name = 'Subscriptions'").use {
            it.moveToFirst(); assertEquals("🛜", it.getString(0))
        }
        db.query("SELECT COUNT(*) FROM categories WHERE name = 'Meat' AND parentId = 1").use {
            it.moveToFirst(); assertEquals(1, it.getInt(0))
        }
        db.query("SELECT COUNT(*) FROM categories WHERE parentId = 1").use {
            it.moveToFirst(); assertEquals(Seed.subcategoriesV6.getValue("Groceries").size, it.getInt(0))
        }
        db.query("SELECT COUNT(*) FROM categories WHERE name = 'Sex' AND parentId IS NULL").use {
            it.moveToFirst(); assertEquals(1, it.getInt(0))
        }
        db.query("SELECT name FROM categories WHERE parentId IS NULL ORDER BY position DESC LIMIT 1").use {
            it.moveToFirst(); assertEquals("Other", it.getString(0))
        }
        db.close()
    }

    @Test
    fun migrate6To7_eurBecomesMain() {
        helper.createDatabase(dbName, 6).apply {
            execSQL("INSERT INTO currencies (code, position, isDefault) VALUES ('RSD', 0, 1), ('USD', 1, 0)")
            close()
        }
        val db = helper.runMigrationsAndValidate(dbName, 7, true)
        db.query("SELECT code, isDefault, isMain FROM currencies ORDER BY position").use {
            it.moveToNext(); assertEquals("RSD", it.getString(0)); assertEquals(1, it.getInt(1)); assertEquals(0, it.getInt(2))
            it.moveToNext(); assertEquals("USD", it.getString(0)); assertEquals(0, it.getInt(2))
            it.moveToNext(); assertEquals("EUR", it.getString(0)); assertEquals(1, it.getInt(2))
        }
        db.close()
    }

    @Test
    fun migrate7To8_rsdMainEurShownThbAdded() {
        helper.createDatabase(dbName, 7).apply {
            execSQL("INSERT INTO currencies (code, position, isDefault, isMain) VALUES ('RSD',0,1,0),('USD',1,0,0),('EUR',2,0,1)")
            close()
        }
        val db = helper.runMigrationsAndValidate(dbName, 8, true)
        val rows = mutableMapOf<String, Pair<Int, Int>>()
        db.query("SELECT code, isMain, isShown FROM currencies").use {
            while (it.moveToNext()) rows[it.getString(0)] = it.getInt(1) to it.getInt(2)
        }
        assertEquals(1 to 1, rows["RSD"])
        assertEquals(0 to 1, rows["EUR"])
        assertEquals(0 to 0, rows["USD"])
        assertEquals(0 to 0, rows["THB"])
        db.close()
    }

    @Test
    fun migrate8To9_addsWalletPayments() {
        helper.createDatabase(dbName, 8).apply {
            execSQL("INSERT INTO receipts (source, type, status, currency, createdAt) VALUES ('MANUAL','SALE','MANUAL','RSD',1)")
            close()
        }
        val db = helper.runMigrationsAndValidate(dbName, 9, true)
        db.query("SELECT COUNT(*) FROM wallet_payments").use { it.moveToFirst(); assertEquals(0, it.getInt(0)) }
        db.query("SELECT COUNT(*) FROM receipts").use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
        db.close()
    }

    @Test
    fun migrate9To10_keepsPayments() {
        helper.createDatabase(dbName, 9).apply {
            execSQL(
                "INSERT INTO wallet_payments (packageName, postedAt, title, text, bigText, merchant, amount, currency, card, status, createdAt) " +
                    "VALUES ('w', 1, 'MAXI', 'RSD 1.00', NULL, 'MAXI', 100, 'RSD', NULL, 'UNMATCHED', 1)",
            )
            close()
        }
        val db = helper.runMigrationsAndValidate(dbName, 10, true)
        db.query("SELECT notificationKey, amount FROM wallet_payments").use {
            it.moveToFirst(); assertEquals(true, it.isNull(0)); assertEquals(100, it.getInt(1))
        }
        db.close()
    }

    @Test
    fun migrate10To11_cashAccountReceiptsUnassigned() {
        helper.createDatabase(dbName, 10).apply {
            execSQL("INSERT INTO currencies (code, position, isDefault, isMain, isShown) VALUES ('EUR',0,1,0,1),('RSD',1,0,1,1)")
            execSQL("INSERT INTO receipts (source, type, status, totalAmount, currency, createdAt) VALUES ('MANUAL','SALE','MANUAL',100,'RSD',1)")
            close()
        }
        val db = helper.runMigrationsAndValidate(dbName, 11, true)
        db.query("SELECT name, currency, kind, isDefault FROM accounts").use {
            it.moveToFirst()
            assertEquals("Cash", it.getString(0))
            assertEquals("EUR", it.getString(1)) // currency of new expenses
            assertEquals("CASH", it.getString(2))
            assertEquals(1, it.getInt(3))
        }
        db.query("SELECT accountId, totalAmount FROM receipts").use {
            it.moveToFirst(); assertEquals(true, it.isNull(0)); assertEquals(100, it.getInt(1))
        }
        db.close()
    }

    @Test
    fun migrate11To12_recurring() {
        helper.createDatabase(dbName, 11).apply {
            execSQL("INSERT INTO receipts (source, type, status, totalAmount, currency, createdAt) VALUES ('MANUAL','SALE','MANUAL',100,'RSD',1)")
            close()
        }
        val db = helper.runMigrationsAndValidate(dbName, 12, true)
        db.query("SELECT recurringId, totalAmount FROM receipts").use {
            it.moveToFirst(); assertEquals(true, it.isNull(0)); assertEquals(100, it.getInt(1))
        }
        db.query("SELECT COUNT(*) FROM recurring_expenses").use { it.moveToFirst(); assertEquals(0, it.getInt(0)) }
        db.close()
    }

    @Test
    fun migrate12To13_ocrResults() {
        helper.createDatabase(dbName, 12).apply {
            execSQL("INSERT INTO receipts (source, type, status, currency, createdAt) VALUES ('CAMERA','SALE','NO_QR','RSD',1)")
            close()
        }
        val db = helper.runMigrationsAndValidate(dbName, 13, true)
        db.query("SELECT COUNT(*) FROM ocr_results").use { it.moveToFirst(); assertEquals(0, it.getInt(0)) }
        db.query("SELECT status FROM receipts").use { it.moveToFirst(); assertEquals("NO_QR", it.getString(0)) }
        db.close()
    }

    @Test
    fun migrate13To14_keysAndSportsNutritionMoves() {
        helper.createDatabase(dbName, 13).apply {
            execSQL("INSERT INTO categories (id, name, parentId, color, icon, archived, position) VALUES (1,'Groceries',NULL,1,NULL,0,0),(2,'Training',NULL,2,NULL,0,1),(3,'Sports nutrition',1,1,NULL,0,2),(4,'Fish & seafood',1,1,NULL,0,3),(5,'My stuff',NULL,3,NULL,0,4)")
            execSQL("INSERT INTO receipts (id, source, type, status, currency, createdAt) VALUES (1,'MANUAL','SALE','MANUAL','RSD',1)")
            execSQL("INSERT INTO items (receiptId, position, name, quantity, unitPrice, totalAmount, categoryId, categorySource) VALUES (1,0,'Creatine',1000,100,100,3,'MANUAL')")
            close()
        }
        val db = helper.runMigrationsAndValidate(dbName, 14, true)
        db.query("SELECT parentId, color, stableKey FROM categories WHERE id = 3").use {
            it.moveToFirst(); assertEquals(2, it.getInt(0)); assertEquals(2, it.getInt(1)); assertEquals("training.sports_nutrition", it.getString(2))
        }
        db.query("SELECT stableKey FROM categories ORDER BY id").use {
            val keys = generateSequence { if (it.moveToNext()) it.getString(0) else null }.toList()
            assertEquals(listOf("groceries", "training", "training.sports_nutrition", "groceries.fish_seafood"), keys)
        }
        db.query("SELECT categoryId FROM items").use { it.moveToFirst(); assertEquals(3, it.getInt(0)) } // my item keeps its category
        db.close()
    }

    @Test
    fun migrate14To15_products() {
        helper.createDatabase(dbName, 14).apply {
            execSQL("INSERT INTO receipts (source, type, status, currency, createdAt) VALUES ('CAMERA','SALE','FETCHED','RSD',1)")
            close()
        }
        val db = helper.runMigrationsAndValidate(dbName, 15, true)
        db.query("SELECT COUNT(*) FROM products").use { it.moveToFirst(); assertEquals(0, it.getInt(0)) }
        db.query("SELECT COUNT(*) FROM receipts").use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
        db.close()
    }

    @Test
    fun migrate15To16_outbox() {
        helper.createDatabase(dbName, 15).apply {
            execSQL("INSERT INTO products (source, categoryKey, updatedAt) VALUES ('OFF', 'groceries', 1)")
            close()
        }
        val db = helper.runMigrationsAndValidate(dbName, 16, true)
        db.query("SELECT COUNT(*) FROM catalog_outbox").use { it.moveToFirst(); assertEquals(0, it.getInt(0)) }
        db.query("SELECT COUNT(*) FROM products").use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
        db.close()
    }

    @Test
    fun migrate16To17_placeOfAiAnswers() {
        helper.createDatabase(dbName, 16).apply {
            execSQL("INSERT INTO products (normalizedName, source, categoryKey, updatedAt) VALUES ('coca cola zero 0.25', 'AI', 'cafes_restaurants.drinks', 1)")
            execSQL("INSERT INTO products (normalizedName, source, categoryKey, updatedAt) VALUES ('espresso', 'AI', 'cafes_restaurants.coffee', 1)")
            execSQL("INSERT INTO products (normalizedName, source, categoryKey, updatedAt) VALUES ('dukat mleko', 'AI', 'groceries.dairy_eggs', 1)")
            execSQL("INSERT INTO products (normalizedName, source, categoryKey, updatedAt) VALUES ('x', 'CATALOG', 'cafes_restaurants.drinks', 1)")
            execSQL("INSERT INTO catalog_outbox (normalizedName, categoryKey, origin, createdAt) VALUES ('kafa', 'groceries.coffee_tea', 'ai', 1)")
            close()
        }
        val db = helper.runMigrationsAndValidate(dbName, 17, true)
        db.query("SELECT normalizedName, place FROM products ORDER BY id").use { c ->
            val got = buildList { while (c.moveToNext()) add(c.getString(0) to c.getString(1)) }
            assertEquals(listOf("coca cola zero 0.25" to "restaurant", "espresso" to "cafe", "dukat mleko" to "", "x" to ""), got)
        }
        db.query("SELECT place FROM catalog_outbox").use { it.moveToFirst(); assertEquals("", it.getString(0)) }
        db.close()
    }

    @Test
    fun migrate17To18_notMine() {
        helper.createDatabase(dbName, 17).apply {
            execSQL("INSERT INTO receipts (id, source, type, status, currency, createdAt) VALUES (1, 'CAMERA','SALE','FETCHED','RSD',1)")
            execSQL("INSERT INTO items (receiptId, position, name, quantity, unitPrice, totalAmount) VALUES (1, 0, 'Pad thai', 1000, 9000, 9000)")
            close()
        }
        val db = helper.runMigrationsAndValidate(dbName, 18, true)
        db.query("SELECT notMine FROM items").use { it.moveToFirst(); assertEquals(0, it.getInt(0)) }
        db.close()
    }

    @Test
    fun migrateAll1ToLatest() {
        helper.createDatabase(dbName, 1).close()
        helper.runMigrationsAndValidate(dbName, 18, true, *ALL_MIGRATIONS).close()
    }

    @Test
    fun freshInstall_seedsEverything() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = Room.inMemoryDatabaseBuilder(context, FinanceDatabase::class.java)
            .addCallback(object : androidx.room.RoomDatabase.Callback() {
                override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) = Seed.seedAll(db)
            })
            .allowMainThreadQueries()
            .build()
        db.openHelper.writableDatabase.query("SELECT COUNT(*) FROM categories").use {
            it.moveToFirst(); assertEquals(Seed.categoriesV1.size + Seed.categoriesV2.size + 1 + Seed.subcategoriesV6.values.sumOf { it.size } + 3 /* Cafes › Drinks, Travel › Accommodation, Transport › Car rental */, it.getInt(0))
        }
        db.openHelper.writableDatabase.query("SELECT code FROM currencies WHERE isDefault = 1").use {
            it.moveToFirst(); assertEquals("RSD", it.getString(0))
        }
        db.close()
    }
}
