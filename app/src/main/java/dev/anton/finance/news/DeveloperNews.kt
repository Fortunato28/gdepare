package dev.anton.finance.news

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
import dev.anton.finance.BuildConfig
import dev.anton.finance.MainActivity
import dev.anton.finance.R
import dev.anton.finance.util.SerbianScript
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** One message from the developer, already in the app's language. */
data class NewsMessage(val id: String, val date: String, val title: String, val text: String, val link: String?)

/**
 * Messages from the developer to everyone who has GdePare (news, important fixes).
 * No server and no push service: a JSON file in the public catalog repository
 * (github.com/Fortunato28/gdepare-catalog, news/v1/messages.json) that the app downloads once a day.
 * Nothing is sent: it is a plain file download. New messages show a notification (can be switched off)
 * and a card in Inbox. Every message ever received is kept on the phone (an archive), even if it is
 * later removed from the file; Settings → News and the 📣 button in Inbox show them all.
 *
 * File format 1:
 * {"format":1,"messages":[{"id":"2026-11-29-hello","date":"2026-11-29",
 *   "title":{"en":"…","ru":"…","sr":"…"},"text":{…},"link":"https://…",   // link is optional
 *   "minVersion":5,"maxVersion":9}]}                                        // versionCode range, optional
 * Serbian is written in Cyrillic; the Latin version is made by the app. Missing language falls back to English.
 */
class DeveloperNews(
    private val context: Context,
    /** Show a notification for new messages (Settings → Notifications). */
    private val notifyEnabled: () -> Boolean,
    private val client: OkHttpClient = OkHttpClient.Builder().callTimeout(30, TimeUnit.SECONDS).build(),
) {
    private val prefs = context.getSharedPreferences("news", Context.MODE_PRIVATE)
    private val _messages = MutableStateFlow<List<NewsMessage>>(emptyList())
    private val _unread = MutableStateFlow(0)
    val messages: StateFlow<List<NewsMessage>> = _messages
    val unread: StateFlow<Int> = _unread

    private var lang = language(context)

    init { publish() }

    /** The activity knows the app language for sure (per-app locale); rebuild the texts in it. */
    fun relocalize(language: String) {
        if (language == lang) return
        lang = language
        publish()
    }

    suspend fun refreshIfOld() {
        if (System.currentTimeMillis() - prefs.getLong("fetched", 0) > 12 * 3600_000L) refresh()
    }

    /** Download the file; returns true if it was read. New messages are notified once. */
    suspend fun refresh(): Boolean = withContext(Dispatchers.IO) {
        val body = SOURCES.firstNotNullOfOrNull { url ->
            runCatching {
                client.newCall(Request.Builder().url(url).header("User-Agent", USER_AGENT).build()).execute().use { r ->
                    if (r.isSuccessful) r.body.string().takeIf { parse(it, "en") != null } else null
                }
            }.getOrNull()
        } ?: return@withContext false
        prefs.edit().putString("file", merge(prefs.getString("file", null), body)).putLong("fetched", System.currentTimeMillis()).apply()
        publish()
        notifyNew()
        true
    }

    fun markAllRead() {
        prefs.edit().putStringSet("read", _messages.value.map { it.id }.toSet() + readIds()).apply()
        _unread.value = 0
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_TAG, 0)
    }

    /** Messages not read yet (to mark them "New" on the screen that marks them read). */
    fun unreadIds(): Set<String> = _messages.value.map { it.id }.toSet() - readIds()

    private fun readIds(): Set<String> = prefs.getStringSet("read", emptySet()).orEmpty()

    private fun publish() {
        val list = parse(prefs.getString("file", null), lang).orEmpty()
        _messages.value = list
        _unread.value = list.count { it.id !in readIds() }
    }

    private fun notifyNew() {
        val notified = prefs.getStringSet("notified", emptySet()).orEmpty()
        val fresh = _messages.value.filter { it.id !in notified && it.id !in readIds() }
        prefs.edit().putStringSet("notified", notified + _messages.value.map { it.id }).apply()
        // First download after install: don't announce old news, just show them in Inbox.
        val firstTime = !prefs.getBoolean("seeded", false)
        prefs.edit().putBoolean("seeded", true).apply()
        if (fresh.isEmpty() || firstTime || !notifyEnabled()) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.news), NotificationManager.IMPORTANCE_DEFAULT))
        }
        val open = PendingIntent.getActivity(
            context, 5_000_000,
            Intent(context, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_DESTINATION, MainActivity.DEST_NEWS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val first = fresh.first()
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFF006B58.toInt()) // app green: tints the peach in the notification header
            .setContentTitle(if (fresh.size == 1) first.title else context.getString(R.string.news_count, fresh.size))
            .setContentText(if (fresh.size == 1) first.text else fresh.joinToString(" · ") { it.title })
            .setStyle(NotificationCompat.BigTextStyle().bigText(if (fresh.size == 1) first.text else fresh.joinToString("\n") { it.title }))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(NOTIFICATION_TAG, 0, n) }
    }

    companion object {
        private const val CHANNEL = "developer_news"
        private const val NOTIFICATION_TAG = "news"
        private const val USER_AGENT = "GdePare/1.0 (Android; open-source expense tracker)"
        private val SOURCES = listOf(
            "https://raw.githubusercontent.com/Fortunato28/gdepare-catalog/main/news/v1/messages.json",
            "https://cdn.jsdelivr.net/gh/Fortunato28/gdepare-catalog@main/news/v1/messages.json",
        )

        /** "en", "ru", "sr" (Cyrillic) or "sr-Latn", from the app's current language. */
        fun language(context: Context): String {
            val locale = context.resources.configuration.locales[0]
            return when (locale.language) {
                "ru" -> "ru"
                "sr" -> if (locale.script == "Latn") "sr-Latn" else "sr"
                else -> "en"
            }
        }

        /**
         * The stored archive plus a freshly downloaded file: same id -> the file's version (a fix of
         * a typo), ids that are gone from the file stay. Returns a file in the same format.
         */
        fun merge(archive: String?, file: String): String {
            fun objects(json: String?): List<JsonObject> = runCatching {
                ((Json.parseToJsonElement(json ?: return emptyList()) as JsonObject)["messages"] as JsonArray).filterIsInstance<JsonObject>()
            }.getOrDefault(emptyList())
            val byId = LinkedHashMap<String, JsonObject>()
            (objects(archive) + objects(file)).forEach { m -> m.str("id")?.let { byId[it] = m } }
            return JsonObject(mapOf("format" to JsonPrimitive(1), "messages" to JsonArray(byId.values.toList()))).toString()
        }

        /** Newest first; messages for other app versions are left out. Null if the file is not readable. */
        fun parse(json: String?, lang: String, versionCode: Int = BuildConfig.VERSION_CODE): List<NewsMessage>? {
            val root = runCatching { Json.parseToJsonElement(json ?: return null) as? JsonObject }.getOrNull() ?: return null
            val list = root["messages"] as? JsonArray ?: return null
            return list.mapNotNull { e ->
                val m = e as? JsonObject ?: return@mapNotNull null
                val id = m.str("id") ?: return@mapNotNull null
                m.int("minVersion")?.let { if (versionCode < it) return@mapNotNull null }
                m.int("maxVersion")?.let { if (versionCode > it) return@mapNotNull null }
                val title = m.text("title", lang) ?: return@mapNotNull null
                NewsMessage(id, m.str("date").orEmpty(), title, m.text("text", lang).orEmpty(), m.str("link")?.takeIf { it.startsWith("https://") })
            }.sortedByDescending { it.date }
        }

        private fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
        private fun JsonObject.int(key: String) = (this[key] as? JsonPrimitive)?.intOrNull
        private fun JsonObject.text(key: String, lang: String): String? {
            val t = this[key] as? JsonObject ?: return (this[key] as? JsonPrimitive)?.contentOrNull
            fun get(l: String) = (t[l] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
            return when (lang) {
                "sr-Latn" -> get("sr-Latn") ?: get("sr")?.let(SerbianScript::toLatin)
                else -> get(lang)
            } ?: get("en")
        }
    }
}
