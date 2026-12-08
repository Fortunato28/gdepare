package dev.anton.finance.accounts

import dev.anton.finance.data.db.AccountKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The balance typed in the account's edit dialog. */
class AccountEditTest {
    private fun edit(id: Long?, text: String, negative: Boolean = false) =
        AccountEdit(id, "TBC", null, null, "EUR", AccountKind.BANK, null, false, false, startBalance = text, negative = negative)

    @Test
    fun typedBalance() {
        assertEquals(125_050L, edit(1, "1 250,50 €").balance())
        assertEquals(-30_000L, edit(1, "300", negative = true).balance())
        assertEquals(-30_000L, edit(1, "-300").balance())
        // New account, nothing typed: starts at 0; an existing one keeps its balance.
        assertEquals(0L, edit(null, "").balance())
        assertNull(edit(1, "").balance())
        assertNull(edit(1, "abc").balance())
    }
}
