package dev.anton.finance.autocat

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Asks an AI which category each product name belongs to. Only product names are sent (no amounts or
 * dates; the shop's kind as a hint, and its name only if the user switched that on). Plain HTTP to each provider's public API: one small client for all of them.
 */
class AiCategorizer(
    private val settings: AiSettings,
    // Thinking models can take a while before the first byte: the default 10 s read timeout is too short.
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS).readTimeout(90, TimeUnit.SECONDS).callTimeout(120, TimeUnit.SECONDS).build(),
) {
    class AiException(message: String, val code: Int = 0) : Exception(message)

    /** Index of each name -> category key (null = not sure). Throws [AiException] / IOException on failure. */
    fun categorize(
        names: List<String>,
        categories: List<Pair<String, String>>,
        /** My own earlier choices (product name -> key): the AI follows them for similar products. */
        examples: List<Pair<String, String>> = emptyList(),
    ): Map<Int, String?> {
        val allowed = categories.map { it.first }.toSet()
        val user = buildString {
            append("Categories (key — name):\n")
            categories.forEach { (k, label) -> append(k).append(" — ").append(label).append('\n') }
            val shown = examples.filter { it.second in allowed }
            if (shown.isNotEmpty()) {
                append("\nThe user's own earlier choices (follow them for the same or similar products):\n")
                shown.forEach { (n, k) -> append(n).append(" -> ").append(k).append('\n') }
            }
            append("\nProducts:\n")
            names.forEachIndexed { i, n -> append(i).append(". ").append(n).append('\n') }
        }
        val text = send(SYSTEM, user)
        val json = text.substring(text.indexOf('{').coerceAtLeast(0), text.lastIndexOf('}') + 1)
            .ifEmpty { throw AiException("No JSON in the answer") }
        val results = Json.parseToJsonElement(json).jsonObject["results"]?.jsonArray
            ?: throw AiException("No results in the answer")
        return results.mapNotNull { r ->
            val o = r as? JsonObject ?: return@mapNotNull null
            val i = o["i"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
            if (i !in names.indices) return@mapNotNull null
            i to (o["key"] as? JsonPrimitive)?.contentOrNull?.takeIf { it in allowed }
        }.toMap()
    }

    /**
     * What kind of place each shop is, by its name (only when the user allowed sending shop names).
     * Index -> kind, or null for anything else (a supermarket, a clothes shop) or when not sure.
     */
    fun classifyShops(names: List<String>): Map<Int, ShopKind?> {
        val user = buildString {
            append("Kinds: ").append(ShopKind.entries.joinToString(", ") { it.name.lowercase() }).append(", other\n\nShops:\n")
            names.forEachIndexed { i, n -> append(i).append(". ").append(n).append('\n') }
        }
        val text = send(SHOPS, user)
        val json = text.substring(text.indexOf('{').coerceAtLeast(0), text.lastIndexOf('}') + 1)
            .ifEmpty { throw AiException("No JSON in the answer") }
        val results = Json.parseToJsonElement(json).jsonObject["results"]?.jsonArray
            ?: throw AiException("No results in the answer")
        return results.mapNotNull { r ->
            val o = r as? JsonObject ?: return@mapNotNull null
            val i = o["i"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
            if (i !in names.indices) return@mapNotNull null
            val kind = (o["kind"] as? JsonPrimitive)?.contentOrNull?.uppercase()
            i to ShopKind.entries.firstOrNull { it.name == kind }
        }.toMap()
    }

    /** The model that answered last (shown after Test in "auto" mode). */
    @Volatile var lastModel: String? = null

    private var autoCandidates: List<String>? = null

    /**
     * "auto": free models chosen by themselves. Gemini — its Flash models (free tier), newest first;
     * OpenRouter — models marked ":free". The one that worked last is tried first. When a model is busy
     * (503), over its free quota (429) or gone (404), the next one is tried.
     */
    private fun candidates(): List<String> {
        val model = settings.model
        if (model != AiProvider.AUTO) return listOf(model)
        val list = autoCandidates ?: run {
            val all = listModels()
            val picked = when (settings.provider) {
                AiProvider.GEMINI -> all.filter {
                    it.startsWith("gemini-") && "flash" in it &&
                        listOf("image", "tts", "live", "audio", "embedding", "exp").none { bad -> bad in it }
                }.sortedWith(compareBy<String>({ "preview" in it }, { "lite" in it }).thenByDescending { version(it) })
                AiProvider.OPENROUTER -> all.filter { it.endsWith(":free") }
                else -> all
            }
            picked.take(6).also { autoCandidates = it }
        }
        val last = settings.autoModel
        return (listOfNotNull(last?.takeIf { it in list }) + list).distinct().ifEmpty { throw AiException("No free models available") }
    }

    private fun version(id: String): Double =
        Regex("""(\d+(?:\.\d+)?)""").find(id)?.value?.toDoubleOrNull() ?: 0.0

    private fun send(system: String, user: String): String {
        var last: AiException? = null
        for (model in candidates()) {
            repeat(2) { attempt ->
                try {
                    return sendTo(model, system, user).also {
                        lastModel = model
                        if (settings.model == AiProvider.AUTO) settings.autoModel = model
                    }
                } catch (e: AiException) {
                    last = e
                    if (e.code !in RETRY_NEXT) throw e
                    if (e.code == 503 && attempt == 0) Thread.sleep(2_000) else return@repeat
                }
            }
        }
        throw last ?: AiException("No model answered")
    }

    private fun sendTo(model: String, system: String, user: String): String {
        val provider = settings.provider ?: throw AiException("AI is off")
        val key = settings.apiKey.orEmpty()
        val base = settings.baseUrl()
        val request = when (provider) {
            AiProvider.ANTHROPIC -> Request.Builder().url("$base/v1/messages")
                .header("x-api-key", key)
                .header("anthropic-version", "2023-06-01")
                .post(
                    buildJsonObject {
                        put("model", model)
                        put("max_tokens", 8000)
                        put("system", system)
                        put("output_config", buildJsonObject { put("effort", "low") })
                        put("messages", buildJsonArray { add(message("user", user)) })
                    }.body(),
                )
            AiProvider.GEMINI -> Request.Builder().url("$base/v1beta/models/$model:generateContent")
                .header("x-goog-api-key", key)
                .post(
                    buildJsonObject {
                        put("systemInstruction", buildJsonObject { put("parts", buildJsonArray { add(buildJsonObject { put("text", system) }) }) })
                        put("contents", buildJsonArray {
                            add(buildJsonObject {
                                put("role", "user")
                                put("parts", buildJsonArray { add(buildJsonObject { put("text", user) }) })
                            })
                        })
                        put("generationConfig", buildJsonObject {
                            put("responseMimeType", "application/json")
                            // Gemini 3+: little thinking is enough for sorting products (faster, cheaper).
                            if (model.startsWith("gemini-") && (model.removePrefix("gemini-").substringBefore('.').toIntOrNull() ?: 0) >= 3) {
                                put("thinkingConfig", buildJsonObject { put("thinkingLevel", "low") })
                            }
                        })
                    }.body(),
                )
            else -> Request.Builder().url("$base/chat/completions")
                .apply { if (key.isNotBlank()) header("Authorization", "Bearer $key") }
                .post(
                    buildJsonObject {
                        put("model", model)
                        put("messages", buildJsonArray { add(message("system", system)); add(message("user", user)) })
                        put("response_format", buildJsonObject { put("type", "json_object") })
                    }.body(),
                )
        }.build()
        client.newCall(request).execute().use { r ->
            val body = r.body.string()
            if (!r.isSuccessful) throw AiException("HTTP ${r.code}: " + errorText(body), r.code)
            val json = Json.parseToJsonElement(body).jsonObject
            return when (provider) {
                AiProvider.ANTHROPIC -> {
                    if (json["stop_reason"]?.jsonPrimitive?.contentOrNull == "refusal") throw AiException("The model declined")
                    json["content"]?.jsonArray?.firstOrNull { it.jsonObject["type"]?.jsonPrimitive?.contentOrNull == "text" }
                        ?.jsonObject?.get("text")?.jsonPrimitive?.contentOrNull
                }
                AiProvider.GEMINI -> json["candidates"]?.jsonArray?.firstOrNull()?.jsonObject?.get("content")?.jsonObject
                    ?.get("parts")?.jsonArray?.firstOrNull()?.jsonObject?.get("text")?.jsonPrimitive?.contentOrNull
                else -> json["choices"]?.jsonArray?.firstOrNull()?.jsonObject?.get("message")?.jsonObject
                    ?.get("content")?.jsonPrimitive?.contentOrNull
            } ?: throw AiException("Empty answer")
        }
    }

    /** Models the provider offers for this key (newest providers rename models often). */
    fun listModels(): List<String> {
        val provider = settings.provider ?: return emptyList()
        val key = settings.apiKey.orEmpty()
        val base = settings.baseUrl()
        val request = when (provider) {
            AiProvider.ANTHROPIC -> Request.Builder().url("$base/v1/models?limit=100")
                .header("x-api-key", key).header("anthropic-version", "2023-06-01")
            AiProvider.GEMINI -> Request.Builder().url("$base/v1beta/models?pageSize=200").header("x-goog-api-key", key)
            else -> Request.Builder().url("$base/models").apply { if (key.isNotBlank()) header("Authorization", "Bearer $key") }
        }.build()
        client.newCall(request).execute().use { r ->
            val body = r.body.string()
            if (!r.isSuccessful) throw AiException("HTTP ${r.code}: " + errorText(body))
            val json = Json.parseToJsonElement(body).jsonObject
            return if (provider == AiProvider.GEMINI) {
                json["models"]?.jsonArray.orEmpty().mapNotNull { m ->
                    val o = m.jsonObject
                    val methods = o["supportedGenerationMethods"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
                    o["name"]?.jsonPrimitive?.contentOrNull?.removePrefix("models/")?.takeIf { "generateContent" in methods }
                }
            } else {
                json["data"]?.jsonArray.orEmpty().mapNotNull { it.jsonObject["id"]?.jsonPrimitive?.contentOrNull }
            }.sorted()
        }
    }

    /** A short test with one well-known product: returns the category key it chose. */
    fun test(categories: List<Pair<String, String>>): String? =
        categorize(listOf("Dimljeni losos slajs 100g"), categories)[0]

    private fun message(role: String, text: String) = buildJsonObject { put("role", role); put("content", text) }

    private fun JsonElement.body() = toString().toRequestBody("application/json".toMediaType())

    private fun errorText(body: String): String = runCatching {
        val e = Json.parseToJsonElement(body).jsonObject["error"]
        when (e) {
            is JsonObject -> e["message"]?.jsonPrimitive?.contentOrNull
            is JsonPrimitive -> e.contentOrNull
            is JsonArray, JsonNull, null -> null
        }
    }.getOrNull() ?: body.take(200)

    companion object {
        const val BATCH = 40

        /**
         * How long to leave the AI alone after a failure. Over the limit (429): as long as the provider
         * says ("Please retry in 15h4m49s"), else an hour; other errors: 15 minutes.
         */
        fun pauseAfter(e: Throwable): Long {
            if (e is AiException && e.code == 429) {
                val m = Regex("""retry in\s+(?:(\d+)h)?\s*(?:(\d+)m)?\s*(?:([\d.]+)s)?""", RegexOption.IGNORE_CASE).find(e.message.orEmpty())
                val ms = m?.let {
                    (it.groupValues[1].toLongOrNull() ?: 0) * 3_600_000 + (it.groupValues[2].toLongOrNull() ?: 0) * 60_000 +
                        ((it.groupValues[3].toDoubleOrNull() ?: 0.0) * 1000).toLong()
                }?.takeIf { it > 0 }
                return (ms ?: 3_600_000L).coerceIn(60_000L, 24 * 3_600_000L)
            }
            return 15 * 60_000L
        }
        private val RETRY_NEXT = setOf(404, 429, 500, 502, 503, 504)

        val SYSTEM = """
            You sort products from shop receipts into spending categories. Receipts are mostly from Serbia:
            names may be in Serbian Latin or Cyrillic, abbreviated ("cok." = čokolada, "Tunj." = tunjevina,
            "kom." = komadi), with brands, weights and packaging ("/KOM", "500g").
            For every product choose the single most specific category key from the list, judging by what
            the product is. Some products say where they were bought, e.g. "(bought at a pharmacy)": use it
            when the product alone is unclear (a cream bought at a pharmacy is a pharmacy or personal care
            purchase; food and drinks bought at a restaurant, cafe or bar belong to that place's category).
            If you are not reasonably sure, use null.
            Answer with JSON only: {"results":[{"i":<product number>,"key":"<key>" or null}]}
        """.trimIndent()

        val SHOPS = """
            You tell what kind of place a shop is, from the name on a card payment or a receipt (mostly
            Serbia; names may be cut short, in capitals, with a branch or street: "PIETRA VRACAR", "BENU 23").
            Kinds: restaurant (also pizzeria, bistro, kafana), fast_food (burgers, gyros, ćevapi, pljeskavica),
            cafe (coffee place), delivery (Wolt, Glovo, Mr. D), bar (bar, pub, club), pharmacy (apoteka),
            other (supermarket, bakery / pekara, drugstore / drogerie, any other shop, a service, or not sure).
            Choose a kind other than "other" only when the name clearly says it or it is a well-known place.
            Answer with JSON only: {"results":[{"i":<shop number>,"kind":"<kind>"}]}
        """.trimIndent()
    }
}

/** IOException is also a failure worth showing. */
fun Throwable.aiMessage(): String = when (this) {
    is AiCategorizer.AiException -> message.orEmpty()
    is IOException -> "No connection: ${message.orEmpty()}"
    else -> this::class.simpleName + ": " + message.orEmpty()
}
