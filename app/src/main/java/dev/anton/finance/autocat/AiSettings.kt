package dev.anton.finance.autocat

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** AI providers the app can talk to. All but Anthropic and Gemini use the OpenAI-style chat API. */
enum class AiProvider(val title: String, val defaultModel: String, val baseUrl: String, val keyUrl: String) {
    ANTHROPIC("Anthropic (Claude)", "claude-haiku-5-5", "https://api.anthropic.com", "https://console.anthropic.com/settings/keys"),
    OPENAI("OpenAI (ChatGPT)", "gpt-5-mini", "https://api.openai.com/v1", "https://platform.openai.com/api-keys"),
    GEMINI("Google Gemini (free tier)", "auto", "https://generativelanguage.googleapis.com", "https://aistudio.google.com/apikey"),
    MISTRAL("Mistral", "mistral-small-latest", "https://api.mistral.ai/v1", "https://console.mistral.ai/api-keys"),
    DEEPSEEK("DeepSeek", "deepseek-chat", "https://api.deepseek.com", "https://platform.deepseek.com/api_keys"),
    OPENROUTER("OpenRouter (many models, some free)", "auto", "https://openrouter.ai/api/v1", "https://openrouter.ai/keys"),
    CUSTOM("Other (OpenAI-compatible)", "", "", ""),
    ;

    companion object {
        /** Model "auto": free models picked and switched by the app. */
        const val AUTO = "auto"
    }
}

/**
 * AI settings. Off by default. The API key is encrypted with a key that never leaves the phone's
 * Android Keystore (and the app has backups disabled), so it is not stored in plain text anywhere.
 */
class AiSettings(context: Context) {
    private val prefs = context.getSharedPreferences("ai", Context.MODE_PRIVATE)

    var provider: AiProvider?
        get() = prefs.getString("provider", null)?.let { runCatching { AiProvider.valueOf(it) }.getOrNull() }
        set(v) = prefs.edit().putString("provider", v?.name).apply()

    var model: String
        get() = prefs.getString("model", null)?.takeIf { it.isNotBlank() } ?: provider?.defaultModel.orEmpty()
        set(v) = prefs.edit().putString("model", v.trim()).apply()

    /** Only for [AiProvider.CUSTOM]: e.g. "http://192.168.1.5:11434/v1" for a local Ollama. */
    var customBaseUrl: String
        get() = prefs.getString("baseUrl", "").orEmpty()
        set(v) = prefs.edit().putString("baseUrl", v.trim().trimEnd('/')).apply()

    var apiKey: String?
        get() = prefs.getString("key", null)?.let { runCatching { decrypt(it) }.getOrNull() }
        set(v) {
            if (v.isNullOrBlank()) prefs.edit().remove("key").apply()
            else prefs.edit().putString("key", encrypt(v.trim())).apply()
        }

    /** In "auto" mode: the model that worked last, tried first next time. */
    var autoModel: String?
        get() = prefs.getString("autoModel", null)
        set(v) = prefs.edit().putString("autoModel", v).apply()

    /** Last result, shown in the AI settings ("12 products categorised" / the error). */
    /** After a failure the AI is not asked again automatically until then (epoch millis). */
    var pausedUntil: Long
        get() = prefs.getLong("paused_until", 0)
        set(v) = prefs.edit().putLong("paused_until", v).apply()

    /**
     * Off by default: also send the shop's name, so the AI can tell what kind of place an unknown shop
     * is ("Pietra Vracar" -> restaurant) and sort its products by it.
     */
    var sendShopNames: Boolean
        get() = prefs.getBoolean("send_shop_names", false)
        set(v) = prefs.edit().putBoolean("send_shop_names", v).apply()

    /**
     * Off by default: a receipt whose QR code can't be read is read by the AI from its photos (the
     * whole photo is sent). Much better than the phone's own text recognition on crumpled or faded paper.
     */
    var readPhotos: Boolean
        get() = prefs.getBoolean("read_photos", false)
        set(v) = prefs.edit().putBoolean("read_photos", v).apply()

    var lastStatus: String?
        get() = prefs.getString("status", null)
        set(v) = prefs.edit().putString("status", v).apply()

    val enabled: Boolean
        get() = provider != null && model.isNotBlank() && (provider == AiProvider.CUSTOM || !apiKey.isNullOrBlank()) &&
            (provider != AiProvider.CUSTOM || customBaseUrl.isNotBlank())

    fun baseUrl(): String = if (provider == AiProvider.CUSTOM) customBaseUrl else provider?.baseUrl.orEmpty()

    private fun secretKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build(),
        )
        return generator.generateKey()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, secretKey()) }
        val out = cipher.iv + cipher.doFinal(plain.toByteArray())
        return Base64.encodeToString(out, Base64.NO_WRAP)
    }

    private fun decrypt(stored: String): String {
        val bytes = Base64.decode(stored, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, bytes, 0, 12))
        return String(cipher.doFinal(bytes, 12, bytes.size - 12))
    }

    private companion object {
        const val ALIAS = "gdepare_ai_key"
    }
}
