package dev.anton.finance.autocat

import android.content.Context
import dev.anton.finance.data.db.CatalogOutboxEntity
import dev.anton.finance.data.db.ProductDao
import dev.anton.finance.data.db.ProductEntity
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * The shared GdePare product catalog (github.com/Fortunato28/gdepare-catalog).
 * Reading: the whole catalog is downloaded (at most once a day) and searched on the phone, so no
 * request reveals which product I bought. Writing: my corrections go anonymously to the collector
 * (a Cloudflare Worker); entries enough installs agree on are published in the catalog daily.
 */
class SharedCatalog(
    context: Context,
    private val products: ProductDao,
    private val client: OkHttpClient = OkHttpClient.Builder().callTimeout(30, TimeUnit.SECONDS).build(),
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val prefs = context.getSharedPreferences("catalog", Context.MODE_PRIVATE)

    /** Send my corrections to the shared catalog (on by default). */
    var share: Boolean
        get() = prefs.getBoolean("share", true)
        set(v) = prefs.edit().putBoolean("share", v).apply()

    var lastStatus: String?
        get() = prefs.getString("status", null)
        set(v) = prefs.edit().putString("status", v).apply()

    /** Random, not linked to me; the collector stores only its hash. */
    private val installId: String
        get() = prefs.getString("install", null) ?: UUID.randomUUID().toString().also {
            prefs.edit().putString("install", it).apply()
        }

    /** [place]: kind of place it was bought at ("" = a shop), see [ShopKind.place]. */
    suspend fun queue(normalizedName: String?, gtin: String?, categoryKey: String?, origin: String, place: String = "") {
        if (!share || normalizedName.isNullOrBlank() || categoryKey == null) return
        products.queue(CatalogOutboxEntity(normalizedName = normalizedName, gtin = gtin, categoryKey = categoryKey, origin = origin, createdAt = now(), place = place))
    }

    /**
     * Once: categories already set on receipts read off a photo (they were not shared before) go to the
     * outbox: mine as corrections, automatic ones as AI answers.
     */
    suspend fun sharePhotoReceiptsOnce(placeOf: suspend (receiptId: Long) -> String) {
        if (!share || prefs.getBoolean("photo_shared", false)) return
        products.photoItemChoices().distinctBy { it.normalizedName }.forEach {
            queue(it.normalizedName, it.gtin, it.categoryKey, if (it.categorySource == "AUTO") "ai" else "manual", placeOf(it.receiptId))
        }
        prefs.edit().putBoolean("photo_shared", true).apply()
    }

    /** Download the catalog if the copy on the phone is older than a day. Blocking; call off the main thread. */
    suspend fun refreshIfOld() {
        // A copy downloaded before entries had a place (restaurant, cafe...) is replaced right away.
        val fresh = prefs.getInt("copyVersion", 1) >= COPY_VERSION
        if (fresh && now() - prefs.getLong("fetchedAt", 0) < DAY) return
        for (url in URLS) {
            val list = try {
                download(url)
            } catch (e: IOException) {
                null
            } catch (e: RuntimeException) {
                null
            } ?: continue
            products.replaceCatalog(list)
            prefs.edit().putLong("fetchedAt", now()).putInt("copyVersion", COPY_VERSION).apply()
            return
        }
    }

    private fun download(url: String): List<ProductEntity>? {
        client.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) return null
            val json = Json.parseToJsonElement(r.body.string()) as? JsonObject ?: return null
            val items = json["products"] as? JsonArray ?: return null
            val t = now()
            return items.mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                val key = o["category"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                ProductEntity(
                    gtin = o["gtin"]?.jsonPrimitive?.contentOrNull,
                    normalizedName = o["name"]?.jsonPrimitive?.contentOrNull,
                    source = "CATALOG", categoryKey = key, payload = o.toString(), updatedAt = t,
                    place = o["place"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                )
            }
        }
    }

    /** Send what is waiting (up to 100 at a time). */
    suspend fun sendQueued() {
        if (!share) return
        while (true) {
            val batch = products.outbox(100)
            if (batch.isEmpty()) return
            val body = buildJsonObject {
                put("install", installId)
                put("items", buildJsonArray {
                    batch.forEach { b ->
                        add(buildJsonObject {
                            put("name", b.normalizedName)
                            b.gtin?.let { put("gtin", it) }
                            put("category", b.categoryKey)
                            put("origin", b.origin)
                            if (b.place.isNotEmpty()) put("place", b.place)
                        })
                    }
                })
            }.toString().toRequestBody("application/json".toMediaType())
            val ok = try {
                client.newCall(Request.Builder().url("$COLLECTOR/submit").post(body).build()).execute().use { it.isSuccessful }
            } catch (e: IOException) {
                false
            }
            if (!ok) { lastStatus = "Waiting to send ${batch.size}+ correction(s)"; return }
            products.sent(batch.last().id)
            lastStatus = "Sent corrections to the shared catalog"
        }
    }

    companion object {
        private const val DAY = 24 * 60 * 60 * 1000L
        /** 3: entries keep their place (2 could have got a stale copy from jsDelivr). */
        private const val COPY_VERSION = 3
        const val COLLECTOR = "https://gdepare-catalog.gdepare.workers.dev"
        // GitHub first: it serves a new version within minutes; jsDelivr may keep an old copy for hours.
        private val URLS = listOf(
            "https://raw.githubusercontent.com/Fortunato28/gdepare-catalog/main/v1/products.json",
            "https://cdn.jsdelivr.net/gh/Fortunato28/gdepare-catalog@main/v1/products.json",
        )
    }
}
