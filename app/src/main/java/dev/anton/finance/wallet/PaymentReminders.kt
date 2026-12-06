package dev.anton.finance.wallet

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dev.anton.finance.MainActivity
import dev.anton.finance.R
import dev.anton.finance.data.db.WalletPaymentEntity
import dev.anton.finance.util.Money

/** Our own "you paid, scan the receipt" notification that replaces the Wallet one. */
class PaymentReminders(private val context: Context, private val settings: AppSettings) {

    fun show(p: WalletPaymentEntity) {
        if (!settings.remindUnmatched) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return
        ensureChannel()
        // Privacy mode: no amounts on the lock screen either.
        val amount = if (p.amount != null && p.currency != null && !settings.privacyMode) Money.format(p.amount, p.currency) else ""
        val open = PendingIntent.getActivity(
            context,
            p.id.toInt(),
            Intent(context, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_DESTINATION, MainActivity.DEST_CAMERA)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val list = PendingIntent.getActivity(
            context,
            1_000_000 + p.id.toInt(),
            Intent(context, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_DESTINATION, MainActivity.DEST_PAYMENTS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFF006B58.toInt()) // app green: tints the peach in the notification header
            .setContentTitle(context.getString(R.string.reminder_title, amount, p.merchant.orEmpty()).trim())
            .setContentText(context.getString(R.string.reminder_text))
            .setContentIntent(open)
            .addAction(0, context.getString(R.string.scan_receipt), open)
            .addAction(0, context.getString(R.string.no_receipt_action), noReceipt(p.id))
            .addAction(0, context.getString(R.string.card_payments), list)
            .setAutoCancel(true)
            .setWhen(p.postedAt)
            .setShowWhen(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(TAG, p.id.toInt(), n) }
    }

    private fun noReceipt(paymentId: Long): PendingIntent = PendingIntent.getBroadcast(
        context,
        2_000_000 + paymentId.toInt(),
        Intent(context, NoReceiptReceiver::class.java).putExtra(NoReceiptReceiver.EXTRA_PAYMENT_ID, paymentId),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** Short confirmation after "I have no receipt"; disappears by itself. */
    fun showAdded(r: WalletRepository.NoReceiptResult) {
        if (!settings.notifyNoReceiptAdded) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return
        ensureChannel()
        val amount = if (settings.privacyMode) "" else Money.format(r.amount, r.currency)
        val open = PendingIntent.getActivity(
            context,
            3_000_000 + r.receiptId.toInt(),
            Intent(context, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_DESTINATION, MainActivity.DEST_RECEIPT_PREFIX + r.receiptId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFF006B58.toInt()) // app green: tints the peach in the notification header
            .setContentTitle(context.getString(R.string.added_without_receipt, amount, r.categoryName).trim())
            .setContentText(context.getString(R.string.added_without_receipt_hint))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setTimeoutAfter(15_000)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify("added", r.receiptId.toInt(), n) }
    }

    /** "Added automatically: Netflix 1,299 RSD". */
    fun showRecurringAdded(name: String, amount: Long, currency: String, receiptId: Long) {
        if (!settings.notifyRecurring) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_RECURRING) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_RECURRING, context.getString(R.string.recurring), NotificationManager.IMPORTANCE_LOW),
            )
        }
        val shown = if (settings.privacyMode) "" else Money.format(amount, currency)
        val open = PendingIntent.getActivity(
            context,
            4_000_000 + receiptId.toInt(),
            Intent(context, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_DESTINATION, MainActivity.DEST_RECEIPT_PREFIX + receiptId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, CHANNEL_RECURRING)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFF006B58.toInt()) // app green: tints the peach in the notification header
            .setContentTitle(context.getString(R.string.recurring_added, name, shown).trim())
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify("recurring", receiptId.toInt(), n) }
    }

    /** "Added automatically: SJ Phuket Hotel THB 62,325". */
    fun showAppPaymentAdded(receiptId: Long, name: String, amount: Long, currency: String) {
        if (!settings.notifyEmailAdded) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return
        ensureChannel()
        val shown = if (settings.privacyMode) "" else Money.format(amount, currency)
        val open = PendingIntent.getActivity(
            context,
            5_000_000 + receiptId.toInt(),
            Intent(context, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_DESTINATION, MainActivity.DEST_RECEIPT_PREFIX + receiptId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFF006B58.toInt()) // app green: tints the peach in the notification header
            .setContentTitle(context.getString(R.string.app_payment_added, name, shown).trim())
            .setContentText(context.getString(R.string.app_payment_added_hint))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify("app-payment", receiptId.toInt(), n) }
    }

    /** A card payment linked to its receipt by itself in an unusual way (part paid otherwise, or hours apart). */
    fun showUnusualLink(receiptId: Long, name: String, u: UnusualLink) {
        if (!settings.notifyUnusualLink) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return
        ensureChannel()
        val hidden = settings.privacyMode
        fun money(v: Long) = if (hidden) "•••" else Money.format(v, u.currency)
        val lines = listOfNotNull(
            u.rest.takeIf { it > 0 }?.let { context.getString(R.string.unusual_link_split, money(u.card), money(it), money(u.total)) },
            u.minutesApart?.let { m ->
                val time = if (m >= 60) context.getString(R.string.hours_minutes, m / 60, m % 60) else context.getString(R.string.minutes_short, m)
                context.getString(R.string.unusual_link_late, time)
            },
            context.getString(R.string.unusual_link_check),
        )
        val open = PendingIntent.getActivity(
            context,
            6_000_000 + receiptId.toInt(),
            Intent(context, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_DESTINATION, MainActivity.DEST_RECEIPT_PREFIX + receiptId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFF006B58.toInt())
            .setContentTitle(context.getString(R.string.unusual_link_title, name))
            .setContentText(lines.first())
            .setStyle(NotificationCompat.BigTextStyle().bigText(lines.joinToString("\n")))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify("unusual-link", receiptId.toInt(), n) }
    }

    fun cancel(paymentId: Long) = NotificationManagerCompat.from(context).cancel(TAG, paymentId.toInt())

    private fun ensureChannel() {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, context.getString(R.string.card_payments), NotificationManager.IMPORTANCE_DEFAULT),
            )
        }
    }

    private companion object {
        const val CHANNEL = "card_payments"
        const val CHANNEL_RECURRING = "recurring"
        const val TAG = "payment"
    }
}
