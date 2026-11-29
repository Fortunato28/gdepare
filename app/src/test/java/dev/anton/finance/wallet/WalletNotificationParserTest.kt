package dev.anton.finance.wallet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WalletNotificationParserTest {
    @Test
    fun realWalletNotifications() {
        val a = WalletNotificationParser.parse("PROTEINI.SI SHOP USCE", "RSD 2,190.00 with TBC CARD VISA GOLD ••4821")!!
        assertEquals(ParsedPayment("PROTEINI.SI SHOP USCE", 219000, "RSD", "TBC CARD VISA GOLD ••4821"), a)

        val b = WalletNotificationParser.parse("SPORTSKA AKADEMIJA KOCOV", "RSD 3,850.00 with TBC CARD VISA GOLD ••4821")!!
        assertEquals(385000L, b.amount)
        assertEquals("RSD", b.currency)
    }

    @Test
    fun otherFormats() {
        assertEquals(1250L to "EUR", WalletNotificationParser.parse("Cafe", "€12.50 with Visa ••1234")!!.let { it.amount to it.currency })
        assertEquals(1250L to "EUR", WalletNotificationParser.parse("Cafe", "12,50 € with Visa")!!.let { it.amount to it.currency })
        assertEquals(125000L to "THB", WalletNotificationParser.parse("7-Eleven", "THB 1,250.00 with Visa")!!.let { it.amount to it.currency })
        assertEquals(125000L to "THB", WalletNotificationParser.parse("7-Eleven", "฿1,250.00 with Visa")!!.let { it.amount to it.currency })
    }

    @Test
    fun notPayments() {
        assertNull(WalletNotificationParser.parse("Card added", "Your Visa is ready to use"))
        assertNull(WalletNotificationParser.parse("Google Wallet", null))
    }
}
