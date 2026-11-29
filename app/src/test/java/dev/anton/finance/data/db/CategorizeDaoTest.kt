package dev.anton.finance.data.db

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.anton.finance.fiscal.FiscalReceiptParser
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class CategorizeDaoTest {
    private lateinit var db: FinanceDatabase
    private var groceries = 0L
    private var home = 0L

    @Before
    fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), FinanceDatabase::class.java)
            .allowMainThreadQueries().build()
        groceries = db.categoryDao().insert(CategoryEntity(name = "Groceries"))
        home = db.categoryDao().insert(CategoryEntity(name = "Home"))
    }

    @After
    fun tearDown() = db.close()

    private fun receiptWithItems(vararg names: String): List<Long> = runBlocking {
        val id = db.captureDao().insertReceipt(
            ReceiptEntity(source = ReceiptSource.CAMERA, status = ReceiptStatus.FETCHED, createdAt = 1),
        )
        names.mapIndexed { i, n ->
            db.receiptDao().insertItem(
                ItemEntity(receiptId = id, position = i, name = n, normalizedName = n.lowercase(),
                    quantity = 1000, unitPrice = 100, totalAmount = 100),
            )
        }
    }

    private fun categoryOf(itemId: Long): Pair<Long?, String?> =
        db.openHelper.readableDatabase.query("SELECT categoryId, categorySource FROM items WHERE id = $itemId").use {
            it.moveToFirst()
            (if (it.isNull(0)) null else it.getLong(0)) to it.getString(1)
        }

    @Test
    fun manualCategoryCreatesRuleAndLabelsSameNames() = runBlocking {
        val (milk1, bread) = receiptWithItems("Milk", "Bread")
        val (milk2) = receiptWithItems("Milk")

        db.categorizeDao().setItemCategory(milk1, groceries, 5)

        assertEquals(groceries to "MANUAL", categoryOf(milk1))
        assertEquals(groceries to "RULE", categoryOf(milk2))
        assertEquals(null to null, categoryOf(bread))
        assertEquals(1, db.categorizeDao().observeRules().first().size)
        assertEquals(listOf("bread"), db.categorizeDao().observeUncategorized().first().map { it.normalizedName })
    }

    @Test
    fun changingRuleNeverOverridesManualItems() = runBlocking {
        val (milk1) = receiptWithItems("Milk")
        val (milk2) = receiptWithItems("Milk")
        db.categorizeDao().setItemCategory(milk1, groceries, 5)
        db.categorizeDao().setItemCategory(milk2, home, 6)

        assertEquals(groceries to "MANUAL", categoryOf(milk1))
        assertEquals(home to "MANUAL", categoryOf(milk2))
        assertEquals(home, db.categorizeDao().ruleFor("milk"))
    }

    @Test
    fun uncategorizedScreenLabelsAllAtOnce() = runBlocking {
        val (a) = receiptWithItems("Soap")
        val (b) = receiptWithItems("Soap")
        db.categorizeDao().categorizeName("soap", home, 5)
        assertEquals(home to "RULE", categoryOf(a))
        assertEquals(home to "RULE", categoryOf(b))
        assertEquals(0, db.categorizeDao().observeUncategorizedCount().first())
    }

    @Test
    fun downloadedReceiptGetsCategoriesFromRules() = runBlocking {
        val maxi = javaClass.classLoader!!.getResource("receipts/maxi_sample.json")!!.readText()
        val parsed = FiscalReceiptParser.parse(maxi)
        db.categorizeDao().categorizeName("dimljeni losos slajs 100g/kom", groceries, 1)

        val id = db.captureDao().insertReceipt(
            ReceiptEntity(source = ReceiptSource.CAMERA, status = ReceiptStatus.PENDING, createdAt = 1),
        )
        val rawId = db.captureDao().insertRaw(RawReceiptEntity(receiptId = id, qrUrl = "https://suf.purs.gov.rs/v/?vl=x"))
        db.fetchDao().applyFetched(id, rawId, 200, maxi, parsed, 1, 2)

        val cats = db.captureDao().observeItems(id).first().map { it.categoryId }
        assertEquals(groceries, cats[0])
        assertEquals(7, cats.count { it == null })
    }

    @Test
    fun subcategoryUsageCountsForParent() = runBlocking {
        val meat = db.categoryDao().insert(CategoryEntity(name = "Meat", parentId = groceries))
        val (a) = receiptWithItems("Steak")
        db.categorizeDao().setItemCategory(a, meat, 1)
        val usage = db.categoryDao().observeByUsage().first()
        assertEquals(1, usage.first { it.id == groceries }.usage)
        assertEquals(1, usage.first { it.id == meat }.usage)
    }

    @Test
    fun deleteCategoryMovesItemsAndRules() = runBlocking {
        val meat = db.categoryDao().insert(CategoryEntity(name = "Meat", parentId = groceries))
        val (a) = receiptWithItems("Steak")
        db.categorizeDao().setItemCategory(a, meat, 1)

        db.categoryDao().delete(meat, groceries)

        assertEquals(groceries to "MANUAL", categoryOf(a))
        assertEquals(groceries, db.categorizeDao().ruleFor("steak"))
        assertEquals(null, db.categoryDao().observeAllForSettings().first().firstOrNull { it.id == meat })
    }

    @Test(expected = IllegalStateException::class)
    fun cannotDeleteCategoryWithSubcategories() = runBlocking {
        db.categoryDao().insert(CategoryEntity(name = "Meat", parentId = groceries))
        db.categoryDao().delete(groceries, home)
    }

    @Test
    fun usageOrderIgnoresTrash() = runBlocking {
        val (a) = receiptWithItems("Lamp")
        db.categorizeDao().setItemCategory(a, home, 1)
        assertEquals("Home", db.categoryDao().observeByUsage().first().first().name)
        db.receiptDao().moveToTrash(1, 9)
        assertEquals(0, db.categoryDao().observeByUsage().first().first { it.name == "Home" }.usage)
    }
}
