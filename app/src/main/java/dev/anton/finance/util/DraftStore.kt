package dev.anton.finance.util

import android.content.Context
import org.json.JSONObject

/**
 * Unsaved form contents ("drafts"), so nothing typed is lost on back, app switch or process death.
 * Written on every change, cleared after a successful save. Keys: "manual:new", "recurring:new", ...
 */
class DraftStore(context: Context) {
    private val prefs = context.getSharedPreferences("drafts", Context.MODE_PRIVATE)

    fun get(key: String): JSONObject? = prefs.getString(key, null)?.let { runCatching { JSONObject(it) }.getOrNull() }

    fun put(key: String, value: JSONObject) = prefs.edit().putString(key, value.toString()).apply()

    fun clear(key: String) = prefs.edit().remove(key).apply()
}

fun JSONObject.optStringOrNull(name: String): String? = if (isNull(name) || !has(name)) null else optString(name)
fun JSONObject.optLongOrNull(name: String): Long? = if (isNull(name) || !has(name)) null else optLong(name)
