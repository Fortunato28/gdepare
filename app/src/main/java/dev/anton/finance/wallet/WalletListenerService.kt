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
        // Payment emails that arrived while GdePare wasn't listening (after an update or a restart).
        runCatching { activeNotifications }.getOrNull()?.forEach { if (it.packageName in BookingEmailParser.PACKAGES) onEmail(it) }
    }

    override fun onListenerDisconnected() {
        if (instance === this) instance = null
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName in BookingEmailParser.PACKAGES) return onEmail(sbn)
        if (!WalletRepository.isWallet(sbn)) return
        if (!(application as FinanceApp).container.appSettings.readWallet) return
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

    /** A mail notification: only a Booking.com payment email is used; anything else is not even kept. */
    private fun onEmail(sbn: StatusBarNotification) {
        val n = sbn.notification
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val extras = n.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString()
        // Cheap check here, so other emails never leave this method.
        if (title?.contains("booking", ignoreCase = true) != true && text?.contains("booking.com", ignoreCase = true) != true) return
        val at = n.`when`.takeIf { it > 0 && it <= sbn.postTime } ?: sbn.postTime
        val container = (application as FinanceApp).container
        container.appScope.launch {
            try {
                container.walletRepository.onPaymentEmail(at, title, text)?.let { Log.i(TAG, "Expense $it added from a payment email") }
            } catch (e: Exception) {
                Log.e(TAG, "Could not save a payment email", e)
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
