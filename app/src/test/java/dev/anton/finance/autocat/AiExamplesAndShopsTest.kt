package dev.anton.finance.autocat

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.anton.finance.data.db.FinanceDatabase
import dev.anton.finance.data.db.Seed
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * What goes to the AI: my own choices as examples (only real product names), and the shop's name
 * only when I allowed it; then an unknown shop's kind from the AI sorts its products.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class AiExamplesAndShopsTest {
    private lateinit var db: FinanceDatabase
    private lateinit var settings: AiSettings
    private val sent = mutableListOf<String>()
    /** Answers by what is asked: shop kinds, or product categories. */
    private var shopAnswer = """{"results":[{"i":0,"kind":"restaurant"}]}"""
    private var productAnswer = """{"results":[]}"""

    private val fake = Interceptor { chain ->
        val body = Buffer().also { chain.request().body!!.writeTo(it) }.readUtf8()
        sent += body
        val content = if ("Kinds:" in body) shopAnswer else productAnswer
        val json = """{"choices":[{"message":{"content":${kotlinx.serialization.json.JsonPrimitive(content)}}}]}"""
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
            .body(json.toResponseBody("application/json".toMediaType())).build()
    }

    @Before
    fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, FinanceDatabase::class.java).allowMainThreadQueries().build()
        Seed.seedAll(db.openHelper.writableDatabase)
        settings = AiSettings(ctx).apply {
            provider = AiProvider.CUSTOM
            customBaseUrl = "http://ai.test/v1"
            model = "test-model"
            pausedUntil = 0
            sendShopNames = false
        }
        val w = db.openHelper.writableDatabase
        w.execSQL("INSERT INTO merchants (id, pib, name) VALUES (1, '100000001', 'PIETRA DOO')")
        w.execSQL("INSERT INTO stores (id, merchantId, name) VALUES (1, 1, '1234567-Pietra')")
        // A tax-office receipt from a shop no dictionary knows, and a manual expense with a private name.
        w.execSQL("INSERT INTO receipts (id, source, type, status, currency, storeId, createdAt) VALUES (1, 'CAMERA', 'SALE', 'FETCHED', 'RSD', 1, 0)")
        w.execSQL("INSERT INTO receipts (id, source, type, status, currency, createdAt) VALUES (2, 'MANUAL', 'SALE', 'MANUAL', 'RSD', 0)")
        w.execSQL("INSERT INTO items (id, receiptId, position, name, normalizedName, quantity, unitPrice, totalAmount) VALUES (1, 1, 0, 'Specijalitet kuce', 'specijalitet kuce', 1000, 1500, 1500)")
        w.execSQL("INSERT INTO items (id, receiptId, position, name, normalizedName, quantity, unitPrice, totalAmount) VALUES (2, 1, 1, 'Dukat mleko 2.8%', 'dukat mleko 2.8%', 1000, 150, 150)")
        w.execSQL("INSERT INTO items (id, receiptId, position, name, normalizedName, quantity, unitPrice, totalAmount) VALUES (3, 2, 0, 'Rent to Marko', 'rent to marko', 1000, 100000, 100000)")
        // My choices: one for a real product, one for a manual expense's name, one for a card merchant.
        val dairy = db.openHelper.readableDatabase.query("SELECT id FROM categories WHERE stableKey = 'groceries.dairy_eggs'").use { it.moveToFirst(); it.getLong(0) }
        val rent = db.openHelper.readableDatabase.query("SELECT id FROM categories WHERE stableKey = 'rent'").use { it.moveToFirst(); it.getLong(0) }
        w.execSQL("INSERT INTO category_rules (pattern, categoryId, createdAt) VALUES ('dukat mleko 2.8%', $dairy, 1)")
        w.execSQL("INSERT INTO category_rules (pattern, categoryId, createdAt) VALUES ('rent to marko', $rent, 2)")
        w.execSQL("INSERT INTO category_rules (pattern, categoryId, createdAt) VALUES ('wallet:pietra vracar', $rent, 3)")
        w.execSQL("UPDATE items SET categoryId = $dairy, categorySource = 'RULE' WHERE id = 2")
        w.execSQL("UPDATE items SET categoryId = $rent, categorySource = 'RULE' WHERE id = 3")
    }

    @After
    fun tearDown() {
        settings.sendShopNames = false
        settings.provider = null
        db.close()
    }

    private fun categorizer() = AutoCategorizer(
        db.categorizeDao(), db.productDao(), OpenFoodFacts(), AiCategorizer(settings, OkHttpClient.Builder().addInterceptor(fake).build()), settings,
    )

    private fun keyOf(itemId: Long): String? =
        db.openHelper.readableDatabase.query("SELECT c.stableKey FROM items i JOIN categories c ON c.id = i.categoryId WHERE i.id = $itemId")
            .use { if (it.moveToFirst()) it.getString(0) else null }

    @Test
    fun examplesAreMyProductChoicesOnly_andNoShopNameByDefault() = runBlocking {
        categorizer().run()
        val request = sent.single()
        assertTrue(request, "dukat mleko 2.8% -> groceries.dairy_eggs" in request)
        assertFalse(request, "marko" in request.lowercase())
        assertFalse(request, "wallet:" in request)
        assertFalse(request, "Pietra" in request)
        assertFalse(request, "Kinds:" in request)
    }

    @Test
    fun withShopNamesTheAiTellsTheKindOfPlaceOnceAndItSortsTheProducts() = runBlocking {
        settings.sendShopNames = true
        productAnswer = """{"results":[{"i":0,"key":"cafes_restaurants.restaurants"}]}"""
        categorizer().run()
        val shopRequest = sent.first { "Kinds:" in it }
        assertTrue(shopRequest, "0. Pietra" in shopRequest)
        val productRequest = sent.first { "Products:" in it }
        assertTrue(productRequest, "(bought at \\\"Pietra\\\", a restaurant)" in productRequest)
        assertEquals("cafes_restaurants.restaurants", keyOf(1))
        // My rule stays.
        assertEquals("groceries.dairy_eggs", keyOf(2))

        // Next time the shop's kind comes from the cache: no new question about it.
        db.openHelper.writableDatabase.execSQL("UPDATE items SET categoryId = NULL, categorySource = NULL WHERE id = 1")
        db.openHelper.writableDatabase.execSQL("DELETE FROM products WHERE source = 'AI'")
        sent.clear()
        categorizer().run()
        assertTrue(sent.none { "Kinds:" in it })
        assertEquals("cafes_restaurants.restaurants", keyOf(1))
    }

    @Test
    fun aShopTheAiCallsOrdinaryChangesNothing() = runBlocking {
        settings.sendShopNames = true
        shopAnswer = """{"results":[{"i":0,"kind":"other"}]}"""
        productAnswer = """{"results":[{"i":0,"key":"groceries.meat"}]}"""
        categorizer().run()
        val productRequest = sent.first { "Products:" in it }
        assertTrue(productRequest, "(bought at \\\"Pietra\\\")" in productRequest)
        assertEquals("groceries.meat", keyOf(1))
    }
}
