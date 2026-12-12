package dev.anton.finance.ui.manual

import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.anton.finance.accounts.AccountRepository
import dev.anton.finance.data.CategoryRepository
import dev.anton.finance.data.ReceiptRepository
import dev.anton.finance.data.db.CategorySource
import dev.anton.finance.data.db.FinanceDatabase
import dev.anton.finance.data.db.ItemEntity
import dev.anton.finance.data.db.Seed
import dev.anton.finance.util.DraftStore
import dev.anton.finance.wallet.AppSettings
import dev.anton.finance.wallet.PaymentReminders
import dev.anton.finance.wallet.WalletRepository
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Editing an expense: "✨ Auto" is there as for a new one, and changing only the amount needs no category. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class EditWithAutoTest {
    private val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()
    private lateinit var db: FinanceDatabase
    private lateinit var receipts: ReceiptRepository
    private var later = 0

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ctx, FinanceDatabase::class.java).allowMainThreadQueries().build()
        Seed.seedAll(db.openHelper.writableDatabase)
        receipts = ReceiptRepository(db.receiptDao(), db.categoryDao(), db.currencyDao())
    }

    @After
    fun tearDown() = db.close()

    private fun waitFor(what: String, done: () -> Boolean) {
        repeat(200) {
            shadowOf(Looper.getMainLooper()).idle()
            if (done()) return
            Thread.sleep(10)
        }
        throw AssertionError("Timed out: $what")
    }

    private fun edit(id: Long): ManualEntryViewModel {
        val settings = AppSettings(ctx)
        val wallet = WalletRepository(db.walletDao(), db.receiptDao(), PaymentReminders(ctx, settings), settings, closeNotification = {})
        val vm = ManualEntryViewModel(
            receipts, CategoryRepository(db.categoryDao(), db.categorizeDao()), wallet,
            AccountRepository(db.accountDao(), { emptyFlow() }), null, DraftStore(ctx), id, categorizeLater = { later++ },
        )
        waitFor("loaded") { vm.form.value.amountText.isNotEmpty() }
        return vm
    }

    private fun key(k: String) = runBlocking { db.categorizeDao().categoryByKey(k)!! }
    private fun add(name: String, category: Long?, auto: Boolean) =
        runBlocking { receipts.addManualExpense(2_000_00, "RSD", category, null, 1, name, auto = auto) }
    private fun item(id: Long): ItemEntity = runBlocking { db.receiptDao().itemsOf(id).single() }

    private fun save(vm: ManualEntryViewModel) {
        vm.save()
        waitFor("saved") { vm.form.value.saved }
    }

    @Test
    fun withoutACategory_onlyTheAmountChanges() {
        val id = add("Server request", null, auto = true)
        val vm = edit(id)
        assertTrue(vm.form.value.auto)
        vm.setAmount("20000")
        save(vm)
        assertEquals(20_000_00L, item(id).totalAmount)
        assertNull(item(id).categoryId)
        assertEquals("server request", item(id).normalizedName)
        assertEquals(1, later) // the catalog and the AI get their turn
    }

    @Test
    fun automaticCategoryStaysAutomatic() {
        val id = add("Server request", key("subscriptions"), auto = true)
        val vm = edit(id)
        assertTrue(vm.form.value.auto)
        vm.setAmount("20000")
        save(vm)
        assertEquals(key("subscriptions"), item(id).categoryId)
        assertEquals(CategorySource.AUTO, item(id).categorySource)
    }

    @Test
    fun myCategoryStaysUntilIChooseAuto() {
        val id = add("Coca cola", key("gifts"), auto = false)
        val vm = edit(id)
        assertFalse(vm.form.value.auto)
        assertEquals(key("gifts"), vm.form.value.categoryId)
        vm.setAuto()
        save(vm)
        assertEquals(key("groceries.drinks"), item(id).categoryId)
        assertEquals(CategorySource.AUTO, item(id).categorySource)
    }

    /** A name typed for a photographed receipt must not become a "product name" that is shared. */
    @Test
    fun photoWithoutAProductName_asksForACategory() {
        val id = add("Gift for a friend", key("gifts"), auto = false)
        db.openHelper.writableDatabase.execSQL("UPDATE receipts SET source = 'GALLERY' WHERE id = $id")
        val vm = edit(id)
        vm.setAuto()
        vm.save()
        waitFor("error") { vm.form.value.showErrors }
        assertFalse(vm.form.value.saved)
        assertNull(item(id).normalizedName)
        assertEquals(key("gifts"), item(id).categoryId)
    }
}
