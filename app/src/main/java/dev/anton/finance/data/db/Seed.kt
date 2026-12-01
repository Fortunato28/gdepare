package dev.anton.finance.data.db

import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Starter data. A fresh install gets everything via [seedAll]; existing installs receive
 * additions through migrations, which reuse the lists below. Never edit or reorder existing
 * entries here: migrations reference them by name.
 */
internal object Seed {
    data class StarterCategory(val name: String, val color: Long)

    /** Present since schema version 1. */
    val categoriesV1 = listOf(
        StarterCategory("Groceries", 0xFF66BB6A),
        StarterCategory("Household supplies", 0xFF26C6DA),
        StarterCategory("Cafes & restaurants", 0xFFFFA726),
        StarterCategory("Transport", 0xFF42A5F5),
        StarterCategory("Pharmacy", 0xFFEF5350),
        StarterCategory("Home", 0xFF8D6E63),
        StarterCategory("Clothing", 0xFFAB47BC),
        StarterCategory("Entertainment", 0xFFEC407A),
        StarterCategory("Subscriptions", 0xFF5C6BC0),
        StarterCategory("Other", 0xFF9E9E9E),
    )

    /** Added in schema version 2. */
    val categoriesV2 = listOf(
        StarterCategory("Training", 0xFFD4E157),
        StarterCategory("Rent", 0xFF78909C),
        StarterCategory("Utilities", 0xFF29B6F6),
        StarterCategory("Phone & internet", 0xFF7E57C2),
        StarterCategory("Health", 0xFFE57373),
        StarterCategory("Personal care", 0xFFF48FB1),
        StarterCategory("Education", 0xFF4DB6AC),
        StarterCategory("Travel", 0xFF26A69A),
        StarterCategory("Gifts", 0xFFFF7043),
        StarterCategory("Pets", 0xFFA1887F),
        StarterCategory("Electronics", 0xFF90A4AE),
        StarterCategory("Fees & taxes", 0xFFBDBDBD),
    )

    /** Emoji icons for starter categories (added in schema version 5). */
    val starterIcons: Map<String, String> = mapOf(
        "Groceries" to "🛒",
        "Household supplies" to "🧴",
        "Cafes & restaurants" to "🍽️",
        "Transport" to "🚌",
        "Pharmacy" to "💊",
        "Home" to "🏠",
        "Clothing" to "👕",
        "Entertainment" to "🎬",
        "Subscriptions" to "🛜",
        "Other" to "📦",
        "Training" to "🏋️",
        "Rent" to "🔑",
        "Utilities" to "💡",
        "Phone & internet" to "📱",
        "Health" to "🩺",
        "Personal care" to "💇",
        "Education" to "📚",
        "Travel" to "✈️",
        "Gifts" to "🎁",
        "Pets" to "🐾",
        "Electronics" to "💻",
        "Fees & taxes" to "🧾",
    )

    /** Display order for all starter categories; "Other" stays last. */
    private val order: List<String> =
        (categoriesV1 + categoriesV2).map { it.name }.filter { it != "Other" } + "Other"

    fun positionOf(name: String): Int = order.indexOf(name)

    /** Added in schema version 2. First one is the default. */
    val currenciesV2 = listOf("RSD", "EUR", "USD")

    fun insertCategories(db: SupportSQLiteDatabase, categories: List<StarterCategory>) {
        categories.forEach { c ->
            db.execSQL(
                "INSERT INTO categories (name, parentId, color, icon, archived, position) " +
                    "VALUES (?, NULL, ?, ?, 0, ?)",
                arrayOf<Any?>(c.name, c.color, starterIcons[c.name], positionOf(c.name)),
            )
        }
    }

    fun insertCurrencies(db: SupportSQLiteDatabase) {
        currenciesV2.forEachIndexed { index, code ->
            db.execSQL(
                "INSERT OR IGNORE INTO currencies (code, position, isDefault) VALUES (?, ?, ?)",
                arrayOf<Any>(code, index, if (index == 0) 1 else 0),
            )
        }
    }

    /** Fresh install: the database is created directly at the latest version. */
    data class StarterSub(val name: String, val icon: String)

    /** Added in schema version 6: subcategories by parent name. */
    val subcategoriesV6: Map<String, List<StarterSub>> = linkedMapOf(
        "Groceries" to listOf(
            StarterSub("Meat", "🥩"),
            StarterSub("Fish & seafood", "🐟"),
            StarterSub("Dairy & eggs", "🧀"),
            StarterSub("Fruits", "🍎"),
            StarterSub("Vegetables", "🥦"),
            StarterSub("Bread & bakery", "🥖"),
            StarterSub("Sweets & snacks", "🍫"),
            StarterSub("Drinks", "🥤"),
            StarterSub("Alcohol", "🍷"),
            StarterSub("Grains & pasta", "🍝"),
            StarterSub("Sauces & canned", "🥫"),
            StarterSub("Spices & oils", "🧂"),
            StarterSub("Frozen food", "🧊"),
            StarterSub("Sports nutrition", "💪"),
        ),
        "Cafes & restaurants" to listOf(
            StarterSub("Coffee", "☕"),
            StarterSub("Restaurants", "🍽️"),
            StarterSub("Fast food", "🍔"),
            StarterSub("Food delivery", "🛵"),
        ),
        "Transport" to listOf(
            StarterSub("Public transport", "🚇"),
            StarterSub("Taxi", "🚕"),
            StarterSub("Fuel", "⛽"),
            StarterSub("Parking", "🅿️"),
            StarterSub("Car service", "🔧"),
        ),
        "Household supplies" to listOf(
            StarterSub("Cleaning", "🧹"),
            StarterSub("Paper & disposables", "🧻"),
            StarterSub("Laundry", "🧺"),
        ),
        "Home" to listOf(
            StarterSub("Furniture", "🛋️"),
            StarterSub("Repairs", "🔨"),
            StarterSub("Plants", "🪴"),
        ),
        "Utilities" to listOf(
            StarterSub("Electricity", "⚡"),
            StarterSub("Water", "💧"),
            StarterSub("Heating", "🔥"),
        ),
        "Health" to listOf(
            StarterSub("Doctor", "🩺"),
            StarterSub("Dentist", "🦷"),
        ),
        "Personal care" to listOf(
            StarterSub("Cosmetics", "💄"),
            StarterSub("Hairdresser", "💇"),
        ),
        "Entertainment" to listOf(
            StarterSub("Cinema", "🎬"),
            StarterSub("Concerts & events", "🎟️"),
            StarterSub("Games", "🎮"),
            StarterSub("Bars & nightlife", "🍸"),
        ),
    )

    /**
     * v6 data: better Subscriptions icon, a "Sex" category and starter subcategories.
     * Adds only what is missing (matched by name under the same parent).
     */
    fun applyV6(db: SupportSQLiteDatabase) {
        db.execSQL("UPDATE categories SET icon = '🛜' WHERE name = 'Subscriptions' AND icon = '🔁'")

        fun nextPosition(): Int = db.query("SELECT COALESCE(MAX(position), -1) + 1 FROM categories").use {
            it.moveToFirst(); it.getInt(0)
        }
        fun topLevelId(name: String): Long? =
            db.query("SELECT id FROM categories WHERE name = ? AND parentId IS NULL", arrayOf(name)).use {
                if (it.moveToFirst()) it.getLong(0) else null
            }
        fun childExists(parentId: Long, name: String): Boolean =
            db.query("SELECT 1 FROM categories WHERE name = ? AND parentId = ?", arrayOf<Any>(name, parentId)).use {
                it.moveToFirst()
            }

        if (topLevelId("Sex") == null) {
            db.execSQL(
                "INSERT INTO categories (name, parentId, color, icon, archived, position) VALUES ('Sex', NULL, ?, '💋', 0, ?)",
                arrayOf<Any>(0xFFEC407A, nextPosition()),
            )
        }
        subcategoriesV6.forEach { (parentName, subs) ->
            val parentId = topLevelId(parentName) ?: return@forEach
            val parentColor = db.query("SELECT color FROM categories WHERE id = ?", arrayOf<Any>(parentId)).use {
                if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null
            }
            subs.forEach { sub ->
                if (!childExists(parentId, sub.name)) {
                    db.execSQL(
                        "INSERT INTO categories (name, parentId, color, icon, archived, position) VALUES (?, ?, ?, ?, 0, ?)",
                        arrayOf<Any?>(sub.name, parentId, parentColor, sub.icon, nextPosition()),
                    )
                }
            }
        }
        // "Other" stays last among top-level categories.
        db.execSQL("UPDATE categories SET position = ? WHERE name = 'Other' AND parentId IS NULL", arrayOf<Any>(nextPosition()))
    }

    fun setStarterIcons(db: SupportSQLiteDatabase) {
        starterIcons.forEach { (name, icon) ->
            db.execSQL("UPDATE categories SET icon = ? WHERE name = ? AND icon IS NULL", arrayOf<Any>(icon, name))
        }
    }

    /** EUR in the list and marked as main (schema version 7). */
    fun ensureMainCurrency(db: SupportSQLiteDatabase) {
        db.execSQL(
            "INSERT OR IGNORE INTO currencies (code, position, isDefault) " +
                "VALUES ('EUR', (SELECT COALESCE(MAX(position), -1) + 1 FROM currencies), 0)",
        )
        db.execSQL("UPDATE currencies SET isMain = (code = 'EUR')")
    }

    fun insertCashAccount(db: SupportSQLiteDatabase) {
        db.execSQL(
            "INSERT INTO accounts (name, icon, color, currency, kind, cardMatch, isDefault, archived, position, createdAt) " +
                "VALUES ('Cash', '💵', 4284922730, " +
                "COALESCE((SELECT code FROM currencies WHERE isDefault = 1 LIMIT 1), 'RSD'), " +
                "'CASH', NULL, 1, 0, 0, ?)",
            arrayOf<Any>(System.currentTimeMillis()),
        )
    }

    /** "Fish & seafood" -> "fish_seafood". Never change: keys are stored and shared. */
    fun slug(name: String): String =
        name.lowercase(java.util.Locale.ROOT).replace(Regex("[^a-z0-9]+"), "_").trim('_')

    /**
     * v14 data: Sports nutrition moves from Groceries to Training (with Training's color), then every
     * starter category still called by its starter name gets its stable key.
     */
    fun applyV14(db: SupportSQLiteDatabase) {
        fun topId(name: String): Long? =
            db.query("SELECT id FROM categories WHERE name = ? AND parentId IS NULL", arrayOf(name)).use {
                if (it.moveToFirst()) it.getLong(0) else null
            }
        val training = topId("Training")
        val groceries = topId("Groceries")
        if (training != null && groceries != null) {
            db.execSQL(
                "UPDATE categories SET parentId = ?, color = (SELECT color FROM categories WHERE id = ?) " +
                    "WHERE name = 'Sports nutrition' AND parentId = ?",
                arrayOf<Any>(training, training, groceries),
            )
        }
        val tops = (categoriesV1 + categoriesV2).map { it.name } + "Sex"
        tops.forEach { name ->
            db.execSQL(
                "UPDATE categories SET stableKey = ? WHERE name = ? AND parentId IS NULL AND stableKey IS NULL",
                arrayOf<Any>(slug(name), name),
            )
        }
        val subs = subcategoriesV6.mapValues { (_, v) -> v.map { it.name } }.toMutableMap()
        subs["Groceries"] = subs["Groceries"].orEmpty() - "Sports nutrition"
        subs["Training"] = subs["Training"].orEmpty() + "Sports nutrition"
        subs.forEach { (parent, names) ->
            val parentId = topId(parent) ?: return@forEach
            names.forEach { name ->
                db.execSQL(
                    "UPDATE categories SET stableKey = ? WHERE name = ? AND parentId = ? AND stableKey IS NULL",
                    arrayOf<Any>(slug(parent) + "." + slug(name), name, parentId),
                )
            }
        }
    }

    /**
     * Starter subcategories added after release, found by their parent's stable key (names follow
     * the language). Added once if missing; the name is set by [dev.anton.finance.data.StarterNames].
     */
    private val laterSubcategories = listOf(
        Triple("cafes_restaurants", "drinks", "🍹"),
        Triple("travel", "accommodation", "🏨"),
        Triple("transport", "car_rental", "🚗"),
    )

    fun ensureLaterStarters(db: SupportSQLiteDatabase) {
        laterSubcategories.forEach { (parentKey, key, icon) ->
            val full = "$parentKey.$key"
            val exists = db.query("SELECT 1 FROM categories WHERE stableKey = ?", arrayOf(full)).use { it.moveToFirst() }
            if (exists) return@forEach
            val parent = db.query("SELECT id, color FROM categories WHERE stableKey = ?", arrayOf(parentKey)).use {
                if (it.moveToFirst()) it.getLong(0) to (if (it.isNull(1)) null else it.getLong(1)) else null
            } ?: return@forEach
            val position = db.query("SELECT COALESCE(MAX(position), 0) + 1 FROM categories").use { it.moveToFirst(); it.getInt(0) }
            db.execSQL(
                "INSERT INTO categories (name, parentId, color, icon, archived, position, stableKey) VALUES (?, ?, ?, ?, 0, ?, ?)",
                arrayOf<Any?>(dev.anton.finance.data.StarterNames.name(full, dev.anton.finance.data.StarterNames.Lang.EN) ?: key.replaceFirstChar { it.uppercase() }, parent.first, parent.second, icon, position, full),
            )
        }
    }

    fun seedAll(db: SupportSQLiteDatabase) {
        insertCategories(db, categoriesV1 + categoriesV2)
        insertCurrencies(db)
        ensureMainCurrency(db)
        // Fresh install (schema 8+): totals in RSD only; other currencies can be switched on in Settings.
        db.execSQL("UPDATE currencies SET isMain = (code = 'RSD'), isShown = (code = 'RSD')")
        insertCashAccount(db)
        applyV6(db)
        applyV14(db)
        ensureLaterStarters(db)
    }
}
