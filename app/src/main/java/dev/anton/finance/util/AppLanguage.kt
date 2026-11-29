package dev.anton.finance.util

import android.app.LocaleManager
import android.content.Context
import android.os.LocaleList

/** Per-app language (Android 13+): empty = as on the phone. The activity is recreated by the system. */
object AppLanguage {
    /** Language tags offered in Settings, with their own names. */
    val choices: List<Pair<String, String>> = listOf(
        "en" to "English",
        "ru" to "Русский",
        "sr" to "Српски (ћирилица)",
        "sr-Latn" to "Srpski (latinica)",
    )

    fun current(context: Context): String =
        context.getSystemService(LocaleManager::class.java).applicationLocales.toLanguageTags()

    fun set(context: Context, tag: String) {
        context.getSystemService(LocaleManager::class.java).applicationLocales =
            if (tag.isEmpty()) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(tag)
    }
}
