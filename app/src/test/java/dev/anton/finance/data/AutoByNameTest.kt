package dev.anton.finance.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.anton.finance.data.db.FinanceDatabase
import dev.anton.finance.data.db.Seed
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** "✨ Auto" on a manual expense: the category from the name, and the item stays private (not shared). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class AutoByNameTest {
    @Test
    fun guessesFromRuleDictionaryAndShopName() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()
        val db = Room.inMemoryDatabaseBuilder(ctx, FinanceDatabase::class.java).allowMainThreadQueries().build()
        Seed.seedAll(db.openHelper.writableDatabase)
        val repo = CategoryRepository(db.categoryDao(), db.categorizeDao())
        val dao = db.categorizeDao()
        assertEquals(dao.categoryByKey("groceries.drinks"), repo.guessByName("Coca cola"))
        assertEquals(dao.categoryByKey("cafes_restaurants.restaurants"), repo.guessByName("Pietra Pizzeria"))
        assertNull(repo.guessByName("Gift for a friend"))
        assertNull(repo.guessByName("  "))

        // A manual expense saved with Auto keeps its name matchable, but is never offered to the shared catalog.
        val receipts = ReceiptRepository(db.receiptDao(), db.categoryDao(), db.currencyDao())
        val id = receipts.addManualExpense(500_00, "RSD", null, null, 1, "Gift for a friend", auto = true)
        val item = db.receiptDao().itemsOf(id).single()
        assertEquals("gift for a friend", item.normalizedName)
        assertNull(item.categoryId)
        db.categorizeDao().setAuto(item.id, dao.categoryByKey("gifts")!!)
        assertNull(db.productDao().shareableItem(item.id))

        // A receipt read off a photo has real product names: shared, before and after I confirm it.
        val w = db.openHelper.writableDatabase
        w.execSQL("INSERT INTO receipts (id, source, type, status, currency, createdAt) VALUES (90, 'CAMERA', 'SALE', 'RECOGNIZED', 'RSD', 0)")
        w.execSQL("INSERT INTO items (id, receiptId, position, name, normalizedName, quantity, unitPrice, totalAmount, categoryId) " +
            "VALUES (90, 90, 0, 'Stark smoki 50g', 'stark smoki 50g', 1000, 100, 100, ${dao.categoryByKey("groceries")})")
        assertEquals("stark smoki 50g", db.productDao().shareableItem(90)?.normalizedName)
        w.execSQL("UPDATE receipts SET status = 'MANUAL' WHERE id = 90")
        assertEquals("groceries", db.productDao().shareableItem(90)?.categoryKey)
        db.close()
    }
}
