package dev.anton.finance.feedback

import android.content.Intent
import android.net.Uri
import android.os.Build
import dev.anton.finance.BuildConfig
import java.time.LocalDate
import java.time.ZoneId

/** Feedback goes out through the user's own email app; GdePare never sees an email account or password. */
object Feedback {
    const val ADDRESS = "gdepare.feedback@gmail.com"
    const val MONTHLY_LIMIT = 50

    /** Month key like "2026-11" (Belgrade time). */
    fun monthKey(today: LocalDate = LocalDate.now(ZoneId.of("Europe/Belgrade"))): String =
        "%04d-%02d".format(today.year, today.monthValue)

    /** How many are left this month, given the stored month and count. */
    fun left(storedMonth: String?, storedCount: Int, month: String = monthKey()): Int =
        (MONTHLY_LIMIT - if (storedMonth == month) storedCount else 0).coerceAtLeast(0)

    /** The text plus what helps to reproduce a problem: app version, phone, Android, language. No personal data. */
    fun body(text: String, language: String): String = buildString {
        append(text.trim())
        append("\n\n---\n")
        append("GdePare ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})\n")
        append("${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})\n")
        append("Language: ${language.ifEmpty { java.util.Locale.getDefault().toLanguageTag() }}")
    }

    /** mailto: with address, subject and body both in the URI and in extras (email apps read one or the other). */
    fun intent(subject: String, body: String): Intent {
        val uri = Uri.parse("mailto:$ADDRESS?subject=${Uri.encode(subject)}&body=${Uri.encode(body)}")
        return Intent(Intent.ACTION_SENDTO, uri)
            .putExtra(Intent.EXTRA_EMAIL, arrayOf(ADDRESS))
            .putExtra(Intent.EXTRA_SUBJECT, subject)
            .putExtra(Intent.EXTRA_TEXT, body)
    }
}
