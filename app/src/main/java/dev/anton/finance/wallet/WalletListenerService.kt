package dev.anton.finance.wallet

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import dev.anton.finance.FinanceApp
import kotlinx.coroutines.launch

/**
 * Catches Google Wallet payment notifications, stores them and (optionally) removes them.
 * Needs "Notification access" for GdePare in Android settings.
 */
class WalletListenerService : NotificationListenerService() {
    override fun onListenerConnected() {
        instance = this
    }

    override fun onListenerDisconnected() {
        if (instance === this) instance = null
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (!WalletRepository.isWallet(sbn)) return
        val n = sbn.notification
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val extras = n.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
        val container = (application as FinanceApp).container
        val key = sbn.key
        container.appScope.launch {
            try {
                // Closing (if any) happens inside, only after the payment is safely stored.
                container.walletRepository.onNotification(sbn.packageName, sbn.postTime, title, text, bigText, key)
            } catch (e: Exception) {
                Log.e(TAG, "Could not save Wallet notification", e)
            }
        }
    }

    companion object {
        private const val TAG = "WalletListener"

        @Volatile private var instance: WalletListenerService? = null

        /** Closes a notification by key if the listener is connected; otherwise does nothing. */
        fun close(key: String) {
            runCatching { instance?.cancelNotification(key) }
        }
    }
}
