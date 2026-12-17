package dev.anton.finance.wallet

import android.content.Context

/** Small switches (not financial data) in SharedPreferences. */
class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** Close the Google Wallet notification when the receipt for that payment is already in the app. */
    var closeWalletWhenMatched: Boolean
        get() = prefs.getBoolean(KEY_CLOSE_MATCHED, true)
        set(v) = prefs.edit().putBoolean(KEY_CLOSE_MATCHED, v).apply()

    /** Close every Google Wallet payment notification once it is saved (GdePare's reminder replaces it). */
    var closeWalletAlways: Boolean
        get() = prefs.getBoolean(KEY_CLOSE_ALWAYS, false)
        set(v) = prefs.edit().putBoolean(KEY_CLOSE_ALWAYS, v).apply()

    /** Show our own "scan the receipt" notification for a payment without a receipt. */
    var remindUnmatched: Boolean
        get() = prefs.getBoolean(KEY_REMIND, true)
        set(v) = prefs.edit().putBoolean(KEY_REMIND, v).apply()

    /** Notification when a recurring expense was added automatically. */
    var notifyRecurring: Boolean
        get() = prefs.getBoolean(KEY_NOTIFY_RECURRING, true)
        set(v) = prefs.edit().putBoolean(KEY_NOTIFY_RECURRING, v).apply()

    /** Short confirmation after "I have no receipt". */
    var notifyNoReceiptAdded: Boolean
        get() = prefs.getBoolean(KEY_NOTIFY_NO_RECEIPT, true)
        set(v) = prefs.edit().putBoolean(KEY_NOTIFY_NO_RECEIPT, v).apply()

    /** Keep receipt photos this many months (photos of downloaded receipts only); 0 = forever. */
    var photoRetentionMonths: Int
        get() = prefs.getInt(KEY_PHOTO_MONTHS, 0)
        set(v) = prefs.edit().putInt(KEY_PHOTO_MONTHS, v).apply()

    /** Month ("2026-11") of the last automatic photo cleanup. */
    var lastPhotoCleanup: String?
        get() = prefs.getString(KEY_PHOTO_LAST, null)
        set(v) = prefs.edit().putString(KEY_PHOTO_LAST, v).apply()

    /** Open the app on the camera instead of the expense list. */
    var startOnCamera: Boolean
        get() = prefs.getBoolean(KEY_START_CAMERA, false)
        set(v) = prefs.edit().putBoolean(KEY_START_CAMERA, v).apply()

    var themeMode: dev.anton.finance.ui.theme.ThemeMode
        get() = runCatching { dev.anton.finance.ui.theme.ThemeMode.valueOf(prefs.getString(KEY_THEME, null)!!) }
            .getOrDefault(dev.anton.finance.ui.theme.ThemeMode.SYSTEM)
        set(v) = prefs.edit().putString(KEY_THEME, v.name).apply()

    /** Display size: zoom of the whole interface (text, cards, spacing), 1.0 = phone default. */
    var uiScale: Float
        get() = prefs.getFloat(KEY_UI_SCALE, 1f)
        set(v) = prefs.edit().putFloat(KEY_UI_SCALE, v).apply()

    /** Privacy mode: all amounts are blurred in the app and hidden in notifications. */
    var privacyMode: Boolean
        get() = prefs.getBoolean(KEY_PRIVACY, false)
        set(v) = prefs.edit().putBoolean(KEY_PRIVACY, v).apply()

    /** "+" (manual expense) button on Expenses. */
    var showAddButtons: Boolean
        get() = prefs.getBoolean("show_add_buttons", true)
        set(v) = prefs.edit().putBoolean("show_add_buttons", v).apply()

    /** Gallery import button on Expenses. */
    var showGalleryButton: Boolean
        get() = prefs.getBoolean("show_gallery_button", prefs.getBoolean("show_add_buttons", true))
        set(v) = prefs.edit().putBoolean("show_gallery_button", v).apply()

    /** The first-run tips were shown (or skipped). */
    var introShown: Boolean
        get() = prefs.getBoolean("intro_shown", false)
        set(v) = prefs.edit().putBoolean("intro_shown", v).apply()

    /** Notification when the developer posts a message (news, important fixes). */
    var notifyNews: Boolean
        get() = prefs.getBoolean("notify_news", true)
        set(v) = prefs.edit().putBoolean("notify_news", v).apply()

    /** Feedback limit: month ("2026-11") and how many were sent in it. */
    var feedbackMonth: String?
        get() = prefs.getString(KEY_FEEDBACK_MONTH, null)
        set(v) = prefs.edit().putString(KEY_FEEDBACK_MONTH, v).apply()

    var feedbackCount: Int
        get() = prefs.getInt(KEY_FEEDBACK_COUNT, 0)
        set(v) = prefs.edit().putInt(KEY_FEEDBACK_COUNT, v).apply()

    /** Google Wallet payment notifications are caught (Settings → Payments from other apps). */
    var readWallet: Boolean
        get() = prefs.getBoolean(KEY_READ_WALLET, true)
        set(v) = prefs.edit().putBoolean(KEY_READ_WALLET, v).apply()

    /** Booking.com payment emails (in mail app notifications) become expenses by themselves. */
    var readBookingEmails: Boolean
        get() = prefs.getBoolean(KEY_READ_BOOKING, true)
        set(v) = prefs.edit().putBoolean(KEY_READ_BOOKING, v).apply()

    /** Close another app's payment notification (AnyGo, a Booking.com email) once its expense is added. */
    var closeAppNotifications: Boolean
        get() = prefs.getBoolean(KEY_CLOSE_APP, true)
        set(v) = prefs.edit().putBoolean(KEY_CLOSE_APP, v).apply()

    /** AnyGo car sharing: a finished rental becomes an expense. */
    var readAnyGo: Boolean
        get() = prefs.getBoolean(KEY_READ_ANYGO, true)
        set(v) = prefs.edit().putBoolean(KEY_READ_ANYGO, v).apply()

    /** Wolt "order delivered" emails become expenses. */
    var readWoltEmails: Boolean
        get() = prefs.getBoolean(KEY_READ_WOLT, true)
        set(v) = prefs.edit().putBoolean(KEY_READ_WOLT, v).apply()

    /** Grab e-receipt emails (rides, food) become expenses. */
    var readGrabEmails: Boolean
        get() = prefs.getBoolean(KEY_READ_GRAB, true)
        set(v) = prefs.edit().putBoolean(KEY_READ_GRAB, v).apply()

    /** Grab's own "your card has been charged" notifications become expenses. */
    var readGrabApp: Boolean
        get() = prefs.getBoolean(KEY_READ_GRAB_APP, true)
        set(v) = prefs.edit().putBoolean(KEY_READ_GRAB_APP, v).apply()

    /** Notification when a card payment was linked to its receipt in an unusual way (part paid otherwise, hours apart). */
    var notifyUnusualLink: Boolean
        get() = prefs.getBoolean(KEY_NOTIFY_UNUSUAL, true)
        set(v) = prefs.edit().putBoolean(KEY_NOTIFY_UNUSUAL, v).apply()

    /** Notification when an expense was added from another app's notification (an email, AnyGo...). */
    var notifyEmailAdded: Boolean
        get() = prefs.getBoolean(KEY_NOTIFY_EMAIL, true)
        set(v) = prefs.edit().putBoolean(KEY_NOTIFY_EMAIL, v).apply()

    private companion object {
        const val KEY_READ_WALLET = "read_wallet"
        const val KEY_CLOSE_APP = "close_app_notifications"
        const val KEY_READ_ANYGO = "read_anygo"
        const val KEY_READ_WOLT = "read_wolt_emails"
        const val KEY_READ_GRAB = "read_grab_emails"
        const val KEY_READ_GRAB_APP = "read_grab_app"
        const val KEY_READ_BOOKING = "read_booking_emails"
        const val KEY_NOTIFY_EMAIL = "notify_email_added"
        const val KEY_NOTIFY_UNUSUAL = "notify_unusual_link"
        const val KEY_FEEDBACK_MONTH = "feedback_month"
        const val KEY_FEEDBACK_COUNT = "feedback_count"
        const val KEY_PRIVACY = "privacy_mode"
        const val KEY_START_CAMERA = "start_on_camera"
        const val KEY_UI_SCALE = "ui_scale"
        const val KEY_THEME = "theme_mode"
        const val KEY_PHOTO_MONTHS = "photo_retention_months"
        const val KEY_PHOTO_LAST = "photo_last_cleanup"
        const val KEY_NOTIFY_RECURRING = "notify_recurring"
        const val KEY_NOTIFY_NO_RECEIPT = "notify_no_receipt_added"
        const val KEY_CLOSE_MATCHED = "wallet_close_when_matched"
        const val KEY_CLOSE_ALWAYS = "wallet_close_always"
        const val KEY_REMIND = "wallet_remind_unmatched"
    }
}
