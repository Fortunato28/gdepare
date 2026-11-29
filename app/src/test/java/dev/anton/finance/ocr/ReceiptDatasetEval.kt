package dev.anton.finance.ocr

import java.io.File
import java.time.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test

/**
 * Accuracy of ReceiptTextParser on public receipt sets, using cached Tesseract output (same settings as the
 * phone). Runs only with DATASET_DIR set (data is not in the repo):
 *   DATASET_DIR=/path ./gradlew testDebugUnitTest --tests '*ReceiptDatasetEval*' -i
 * SROIE (English, Malaysia, ICDAR 2019) and cdek-ocr/receipt-ocr-ru (Russian, MIT).
 */
class ReceiptDatasetEval {
    private val dir = System.getenv("DATASET_DIR")?.let(::File)
    private val today = LocalDate.of(2026, 11, 29)

    private fun norm(s: String) = s.lowercase().replace(Regex("""[^\p{L}\d]+"""), " ").trim()
    private fun shopMatches(found: String?, truth: String): Boolean {
        val f = norm(found ?: return false)
        val words = norm(truth).split(" ").filter { it.length >= 3 && it !in setOf("ооо", "sdn", "bhd", "ltd") }.take(2)
        return words.isNotEmpty() && words.all { f.contains(it) }
    }

    private fun parseDate(s: String): LocalDate? {
        val m = Regex("""(\d{1,2})[./-](\d{1,2})[./-](\d{2,4})""").find(s) ?: return null
        val (d, mo, y) = m.destructured
        return runCatching { LocalDate.of(if (y.length == 2) 2000 + y.toInt() else y.toInt(), mo.toInt(), d.toInt()) }.getOrNull()
    }

    private fun report(name: String, n: Int, total: Int, date: Int, shop: Int) {
        fun pct(x: Int) = if (n == 0) 0 else x * 100 / n
        println("EVAL $name: n=$n total=${pct(total)}% ($total) date=${pct(date)}% ($date) shop=${pct(shop)}% ($shop)")
    }

    @Test
    fun sroie() {
        val d = dir ?: return
        var n = 0; var t = 0; var dt = 0; var sh = 0
        File(d, "sroie_txt").listFiles().orEmpty().sortedBy { it.name }.forEach { txt ->
            val key = File(d, "sroie/key/${txt.nameWithoutExtension}.json").takeIf { it.exists() } ?: return@forEach
            val gt = Json.parseToJsonElement(key.readText()).jsonObject
            val draft = ReceiptTextParser.parse(txt.readText().split("\n\n----\n\n"), today)
            n++
            val gtTotal = gt["total"]?.jsonPrimitive?.content?.let(ReceiptTextParser::amount)
            if (gtTotal != null && draft.total == gtTotal) t++
            if (draft.date != null && draft.date == gt["date"]?.jsonPrimitive?.content?.let(::parseDate)) dt++
            if (shopMatches(draft.shop, gt["company"]?.jsonPrimitive?.content.orEmpty())) sh++
        }
        report("SROIE (English)", n, t, dt, sh)
    }

    @Test
    fun russian() {
        val d = dir ?: return
        var n = 0; var t = 0; var dt = 0; var sh = 0
        File(d, "ru_test.jsonl").takeIf { it.exists() }?.readLines()?.forEach { line ->
            val gt = Json.parseToJsonElement(line).jsonObject
            val id = gt["image_id"]!!.jsonPrimitive.content
            val txt = File(d, "ru_txt/$id.txt").takeIf { it.exists() } ?: return@forEach
            val draft = ReceiptTextParser.parse(txt.readText().split("\n\n----\n\n"), today)
            fun field(k: String) = (gt[k] as? kotlinx.serialization.json.JsonObject)?.get("text")?.jsonPrimitive?.content
            n++
            if (field("total")?.let(ReceiptTextParser::amount)?.let { it == draft.total } == true) t++
            if (draft.date != null && draft.date == field("date")?.let(::parseDate)) dt++
            if (shopMatches(draft.shop, field("seller").orEmpty())) sh++
        }
        report("cdek receipt-ocr-ru (Russian)", n, t, dt, sh)
    }

    @Test
    fun serbian() {
        // My real Serbian receipts (in the repo): total, date.
        fun t(name: String) = javaClass.classLoader!!.getResource("ocr/$name")!!.readText()
        val cases = listOf(
            Triple(listOf("gym_pass1.txt", "gym_pass2.txt"), 385000L, LocalDate.of(2026, 11, 28)),
            Triple(listOf("sport_pass1.txt", "sport_pass2.txt"), 219000L, LocalDate.of(2026, 11, 28)),
            Triple(listOf("gym_phone.txt"), 385000L, LocalDate.of(2026, 11, 28)),
            Triple(listOf("sport_phone.txt"), 219000L, LocalDate.of(2026, 11, 28)),
            Triple(listOf("maxi_pass1.txt"), 307888L, LocalDate.of(2026, 11, 28)),
        )
        var tot = 0; var dt = 0
        cases.forEach { (files, total, date) ->
            val draft = ReceiptTextParser.parse(files.map(::t), today)
            if (draft.total == total) tot++
            if (draft.date == date) dt++
        }
        report("Serbian (mine)", cases.size, tot, dt, 0)
    }
}
