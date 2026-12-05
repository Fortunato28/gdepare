package dev.anton.finance.wallet

import android.app.Notification
import android.content.ComponentName
import android.content.Context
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
        Log.i(TAG, "Listener connected")
        // Payments and emails that came while GdePare wasn't listening (after an update, a restart or
        // Android unbinding the listener) and are still on screen.
        runCatching { activeNotifications }.getOrNull()?.forEach {
            if (it.packageName in AppPayments.packages) onAppNotification(it)
            else onWalletNotification(it, catchUp = true)
        }
    }

    override fun onListenerDisconnected() {
        if (instance === this) instance = null
        Log.w(TAG, "Listener disconnected")
        // Android (Samsung especially) may unbind the listener and not bind it again by itself; then no
        // notification reaches GdePare though its access is on. Ask to be bound again.
        rebind(this)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName in AppPayments.packages) return onAppNotification(sbn)
        onWalletNotification(sbn, catchUp = false)
    }

    /** [catchUp]: seen again on reconnecting; skipped if it is already stored. */
    private fun onWalletNotification(sbn: StatusBarNotification, catchUp: Boolean) {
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
                container.walletRepository.onNotification(sbn.packageName, sbn.postTime, title, text, bigText, key, catchUp)
            } catch (e: Exception) {
                Log.e(TAG, "Could not save Wallet notification", e)
            }
        }
    }

    /**
     * A notification of a mail app or another app that may tell about a payment (see [AppPayments]).
     * Only a recognised payment is used; anything else (other emails) is not kept.
     */
    private fun onAppNotification(sbn: StatusBarNotification) {
        val n = sbn.notification
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val extras = n.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString()
        val at = n.`when`.takeIf { it > 0 && it <= sbn.postTime } ?: sbn.postTime
        val container = (application as FinanceApp).container
        container.appScope.launch {
            try {
                container.walletRepository.onAppNotification(sbn.packageName, at, title, text, sbn.key)
                    ?.let { Log.i(TAG, "Expense $it added from a ${sbn.packageName} notification") }
            } catch (e: Exception) {
                Log.e(TAG, "Could not save an app payment", e)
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

        fun rebind(context: Context) {
            runCatching { requestRebind(ComponentName(context, WalletListenerService::class.java)) }
                .onFailure { Log.w(TAG, "Could not ask to rebind the listener", it) }
        }

        /**
         * On every start of the app (and so after each periodic worker): access is on but the listener is
         * not connected -> ask Android to bind it again. Without this a dropped listener stays dropped.
         */
        fun ensureConnected(context: Context) {
            if (instance == null && hasNotificationAccess(context)) {
                Log.i(TAG, "Listener not connected, asking to rebind")
                rebind(context)
            }
        }
    }
}
