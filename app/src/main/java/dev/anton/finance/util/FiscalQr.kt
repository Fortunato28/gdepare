package dev.anton.finance.util

import java.net.URI

/** Serbian fiscal receipt QR: a link to the tax office verification page. */
object FiscalQr {
    private const val HOST = "suf.purs.gov.rs"

    /** Returns the normalized URL if [raw] is a fiscal receipt link, else null. */
    fun parse(raw: String?): String? {
        val s = raw?.trim() ?: return null
        val uri = runCatching { URI(s) }.getOrNull() ?: return null
        if (uri.scheme?.lowercase() !in setOf("https", "http")) return null
        if (uri.host?.lowercase() != HOST) return null
        if (uri.rawPath?.startsWith("/v") != true) return null
        if (uri.rawQuery.isNullOrEmpty()) return null
        return s
    }
}
