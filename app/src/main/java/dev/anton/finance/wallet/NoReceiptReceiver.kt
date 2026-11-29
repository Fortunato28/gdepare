package dev.anton.finance.wallet

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import dev.anton.finance.FinanceApp
import kotlinx.coroutines.launch

/** "I have no receipt" button on the payment reminder: adds the payment as an expense in a guessed category. */
class NoReceiptReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val paymentId = intent.getLongExtra(EXTRA_PAYMENT_ID, -1)
        if (paymentId <= 0) return
        val container = (context.applicationContext as FinanceApp).container
        val pending = goAsync()
        container.appScope.launch {
            try {
                container.walletRepository.addWithoutReceipt(paymentId)?.let { container.paymentReminders.showAdded(it) }
            } catch (e: Exception) {
                Log.e("NoReceipt", "Could not add payment $paymentId", e)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val EXTRA_PAYMENT_ID = "paymentId"
    }
}
