package dev.anton.finance.autocat

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.anton.finance.data.db.FinanceDatabase
import dev.anton.finance.data.db.ProductEntity
import dev.anton.finance.data.db.Seed
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** What the catalog or the AI said about a product at a restaurant is not used for it in a shop, and back. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class PlaceTest {
    private lateinit var db: FinanceDatabase
    private lateinit var settings: AiSettings

    @Before
    fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, FinanceDatabase::class.java).allowMainThreadQueries().build()
        Seed.seedAll(db.openHelper.writableDatabase)
        settings = AiSettings(ctx).apply { provider = null; pausedUntil = 0; sendShopNames = false }
        val w = db.openHelper.writableDatabase
        w.execSQL("INSERT INTO merchants (id, pib, name) VALUES (1, '100000001', 'SHOP DOO'), (2, '100000002', 'PIETRA DOO')")
        w.execSQL("INSERT INTO stores (id, merchantId, name) VALUES (1, 1, '1234567-Corner shop'), (2, 2, '7654321-Pietra Pizzeria')")
        w.execSQL("INSERT INTO receipts (id, source, type, status, currency, storeId, createdAt) VALUES (1, 'CAMERA', 'SALE', 'FETCHED', 'RSD', 1, 0)")
        w.execSQL("INSERT INTO receipts (id, source, type, status, currency, storeId, createdAt) VALUES (2, 'CAMERA', 'SALE', 'FETCHED', 'RSD', 2, 0)")
        // A product no dictionary knows, in a shop and in a pizzeria.
        w.execSQL("INSERT INTO items (id, receiptId, position, name, normalizedName, quantity, unitPrice, totalAmount) VALUES (1, 1, 0, 'Kvrzla mrzla 7', 'kvrzla mrzla 7', 1000, 100, 100)")
        w.execSQL("INSERT INTO items (id, receiptId, position, name, normalizedName, quantity, unitPrice, totalAmount) VALUES (2, 2, 0, 'Kvrzla mrzla 7', 'kvrzla mrzla 7', 1000, 100, 100)")
    }

    @After
    fun tearDown() = db.close()

    private fun keyOf(itemId: Long): String? =
        db.openHelper.readableDatabase.query("SELECT c.stableKey FROM items i JOIN categories c ON c.id = i.categoryId WHERE i.id = $itemId")
            .use { if (it.moveToFirst()) it.getString(0) else null }

    private fun categorizer() = AutoCategorizer(
        db.categorizeDao(), db.productDao(), OpenFoodFacts(), AiCategorizer(settings, OkHttpClient()), settings,
    )

    @Test
    fun catalogEntryForRestaurantsStaysInRestaurants() = runBlocking {
        db.productDao().insert(ProductEntity(normalizedName = "kvrzla mrzla 7", source = "CATALOG", categoryKey = "household_supplies", updatedAt = 1, place = "restaurant"))
        categorizer().run(online = false)
        // In the shop the restaurant entry is not used.
        assertNull(keyOf(1))
        // In the pizzeria (no AI): the place decides, as before.
        assertEquals("cafes_restaurants.restaurants", keyOf(2))

        db.productDao().insert(ProductEntity(normalizedName = "kvrzla mrzla 7", source = "CATALOG", categoryKey = "home", updatedAt = 2))
        categorizer().run(online = false)
        assertEquals("home", keyOf(1))
    }

    @Test
    fun aiAnswerIsKeptPerPlace() = runBlocking {
        assertEquals("restaurant", categorizer().placeOf(2))
        assertEquals("", categorizer().placeOf(1))
        db.productDao().insert(ProductEntity(normalizedName = "kvrzla mrzla 7", source = "AI", categoryKey = "cafes_restaurants.restaurants", updatedAt = 1, place = "restaurant"))
        assertNull(db.productDao().byName("kvrzla mrzla 7", "AI"))
        assertEquals("cafes_restaurants.restaurants", db.productDao().byName("kvrzla mrzla 7", "AI", "restaurant")?.categoryKey)
    }

    @Test
    fun aiAnswerForDeliveryIsNotReplacedByTheShopRule() = runBlocking {
        val w = db.openHelper.writableDatabase
        w.execSQL("INSERT INTO merchants (id, pib, name) VALUES (3, '100000003', 'Wolt doo')")
        w.execSQL("INSERT INTO stores (id, merchantId, name) VALUES (3, 3, '7777777-Zlatna ruka')")
        w.execSQL("INSERT INTO receipts (id, source, type, status, currency, storeId, createdAt) VALUES (3, 'CAMERA', 'SALE', 'FETCHED', 'RSD', 3, 0)")
        val dairy = db.openHelper.readableDatabase.query("SELECT id FROM categories WHERE stableKey = 'groceries.dairy_eggs'").use { it.moveToFirst(); it.getLong(0) }
        w.execSQL("INSERT INTO items (id, receiptId, position, name, normalizedName, quantity, unitPrice, totalAmount, categoryId, categorySource) VALUES (3, 3, 0, 'Kvrzla mrzla 8', 'kvrzla mrzla 8', 1000, 100, 100, $dairy, 'AUTO')")
        db.productDao().insert(ProductEntity(normalizedName = "kvrzla mrzla 8", source = "AI", categoryKey = "groceries.dairy_eggs", updatedAt = 1, place = "delivery"))
        assertEquals("delivery", categorizer().placeOf(3))
        categorizer().run(online = false)
        assertEquals("groceries.dairy_eggs", keyOf(3))
    }
}
