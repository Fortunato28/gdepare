package dev.anton.finance.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * v1 -> v2:
 * - new table `currencies` (RSD default, EUR, USD);
 * - manual receipts get status MANUAL instead of FETCHED;
 * - more starter categories; "Other" moves to the end.
 */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `currencies` (`code` TEXT NOT NULL, " +
                "`position` INTEGER NOT NULL DEFAULT 0, `isDefault` INTEGER NOT NULL DEFAULT 0, " +
                "PRIMARY KEY(`code`))",
        )
        Seed.insertCurrencies(db)

        db.execSQL("UPDATE receipts SET status = 'MANUAL' WHERE source = 'MANUAL' AND status = 'FETCHED'")

        // Add only the categories the user doesn't already have (matched by name).
        val existing = mutableSetOf<String>()
        db.query("SELECT name FROM categories").use { c ->
            while (c.moveToNext()) existing += c.getString(0)
        }
        Seed.insertCategories(db, Seed.categoriesV2.filter { it.name !in existing })

        db.execSQL(
            "UPDATE categories SET position = ? WHERE name = 'Other' AND parentId IS NULL",
            arrayOf<Any>(Seed.positionOf("Other")),
        )
    }
}

/** v4 -> v5: data only — emoji icons for the starter categories (where no icon is set). */
val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) = Seed.setStarterIcons(db)
}

/** v5 -> v6: data only — Subscriptions icon (🛜), "Sex" category, starter subcategories. */
val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) = Seed.applyV6(db)
}

/** v6 -> v7 data step: EUR is in the currency list and is the main (display) currency. */
class Migration6To7 : androidx.room.migration.AutoMigrationSpec {
    override fun onPostMigrate(db: SupportSQLiteDatabase) = Seed.ensureMainCurrency(db)
}

/** v7 -> v8 data step: RSD is the main currency, EUR stays visible as a second one, THB in the list. */
class Migration7To8 : androidx.room.migration.AutoMigrationSpec {
    override fun onPostMigrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "INSERT OR IGNORE INTO currencies (code, position, isDefault, isMain, isShown) " +
                "VALUES ('THB', (SELECT COALESCE(MAX(position), -1) + 1 FROM currencies), 0, 0, 0)",
        )
        db.execSQL("UPDATE currencies SET isMain = (code = 'RSD')")
        db.execSQL("UPDATE currencies SET isShown = (code IN ('RSD', 'EUR'))")
    }
}

/** v10 -> v11 data step: one default "Cash" account in the currency of new expenses. Old receipts stay unassigned. */
class Migration10To11 : androidx.room.migration.AutoMigrationSpec {
    override fun onPostMigrate(db: SupportSQLiteDatabase) = Seed.insertCashAccount(db)
}

/** v13 -> v14 data step: stable keys for starter categories; Sports nutrition under Training. */
class Migration13To14 : androidx.room.migration.AutoMigrationSpec {
    override fun onPostMigrate(db: SupportSQLiteDatabase) = Seed.applyV14(db)
}

/**
 * v16 -> v17 data step: AI answers given for a product bought at a restaurant, cafe or bar (they were
 * kept by name only) get that kind of place, so they are not used for the same product in a shop.
 */
class Migration16To17 : androidx.room.migration.AutoMigrationSpec {
    override fun onPostMigrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "UPDATE products SET place = CASE " +
                "WHEN categoryKey = 'cafes_restaurants.fast_food' THEN 'fast_food' " +
                "WHEN categoryKey = 'cafes_restaurants.coffee' THEN 'cafe' " +
                "WHEN categoryKey = 'cafes_restaurants.food_delivery' THEN 'delivery' " +
                "WHEN categoryKey LIKE 'entertainment.bars%' THEN 'bar' " +
                "ELSE 'restaurant' END " +
                "WHERE source = 'AI' AND (categoryKey LIKE 'cafes_restaurants.%' OR categoryKey LIKE 'entertainment.bars%')",
        )
    }
}

/** Manual migrations; 2->3 and 3->4 are AutoMigrations declared on the database. */
val ALL_MIGRATIONS = arrayOf(MIGRATION_1_2, MIGRATION_4_5, MIGRATION_5_6)
