package dev.anton.finance.ocr

import java.time.LocalDate
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale

/** One recognised product line. Amounts in minor units, quantity in thousandths. */
data class DraftItem(val name: String, val quantity: Long, val unitPrice: Long, val total: Long)

/** What could be read off a receipt photo: a draft, applied automatically and corrected by me later. */
data class ReceiptDraft(
    val total: Long?,
    val currency: String?,
    val date: LocalDate?,
    val shop: String?,
    val items: List<DraftItem> = emptyList(),
    /** Time of the purchase, when known (the AI reads it; the text parser doesn't). */
    val time: java.time.LocalTime? = null,
    /** The tax office's receipt number (ПФР број рачуна), when the AI could read it: tells two photos of one receipt apart from two purchases. */
    val invoiceNumber: String? = null,
)

/**
 * Extracts total, date, shop, currency and products from recognised receipt text (several OCR passes /
 * engines). Tuned on real Tesseract output: my Serbian receipts (fixtures) and public receipt sets
 * (SROIE, English; cdek receipt-ocr-ru, Russian) measured by ReceiptDatasetEval.
 */
object ReceiptTextParser {
    // 3.850,00 · 3,850.00 · 2190,00 · 3070.66 · 3 850,00
    private val money = Regex("""(?<![\d.,])(\d{1,3}(?:[.\s ]\d{3})+[,.]\d{2}|\d+[,.]\d{2})(?![\d])""")
    private val totalWords = Regex(
        """(?iu)(укупан\s*износ|укупно|ukupan\s*iznos|ukupno|за\s*уплату|итого|итог|к\s*оплате|сумма\s*чека|""" +
            """grand\s*total|total\s*amount|amount\s*due|nett?\s*total|total|jumlah)""",
    )
    private val taxWords = Regex("""(?iu)(порез|пдв|pdv|ндс|стопа|tax|gst|vat|sst|rate|%|округ|rounding|change|сдача|cash\s*tendered|наличн)""")
    private val numericDate = Regex("""\b(\d{1,2})[./-](\d{1,2})[./-](\d{4}|\d{2})\b""")
    private val isoDate = Regex("""\b(\d{4})[-/.](\d{2})[-/.](\d{2})\b""")
    private val monthDate = Regex("""\b(\d{1,2})[ -]([A-Za-zА-Яа-я]{3})[a-zа-я]*[ -](\d{2,4})\b""")

    fun parse(texts: List<String>, today: LocalDate = LocalDate.now()): ReceiptDraft {
        val fixed = texts.map(::repairNumbers)
        val all = fixed.joinToString("\n")
        val currency = currency(all)
        val shop = shop(fixed, serbian = serbianMarkers(all) >= 2)?.let(dev.anton.finance.util.SerbianScript::toLatin)
        return ReceiptDraft(total(fixed), currency, date(all, today), shop, items(fixed))
    }

    /** OCR misreads inside amounts: "3.B50,00" -> "3.850,00", "3. 850,00" -> "3.850,00", "641, 67" -> "641,67". */
    fun repairNumbers(text: String): String {
        val candidate = Regex("""(?<![\p{L}\d])[\dBOoSIl|]{1,3}(?:\s?[.,]\s?[\dBOoSIl|]{3})*\s?[.,]\s?[\dBOoSIl|]{2}(?![\p{L}\d])""")
        return candidate.replace(text) { m ->
            val v = m.value
            if (v.count(Char::isDigit) < 3) return@replace v
            v.replace(Regex("""\s*([.,])\s*"""), "$1")
                .map { c ->
                    when (c) {
                        'B' -> '8'; 'O', 'o' -> '0'; 'S' -> '5'; 'I', 'l', '|' -> '1'; else -> c
                    }
                }.joinToString("")
        }
    }

    fun amount(raw: String): Long? {
        val s = raw.replace(" ", "").replace(" ", "")
        val norm = when {
            Regex("""^\d{1,3}(\.\d{3})+,\d{2}$""").matches(s) -> s.replace(".", "").replace(',', '.')
            Regex("""^\d{1,3}(,\d{3})+\.\d{2}$""").matches(s) -> s.replace(",", "")
            else -> s.replace(',', '.')
        }
        return norm.toBigDecimalOrNull()?.movePointRight(2)?.toLong()
    }

    private fun amountsIn(line: String) = money.findAll(line).mapNotNull { amount(it.value) }.filter { it > 0 }.toList()

    /** Lines that mention "total" but are not the amount paid. */
    private val notTheTotal = Regex(
        """(?iu)(sub\s*-?\s*total|excl|exclud|без\s*ндс|qty|quantity|items|кол\.|кол-во|""" +
            """cash|change|tendered|сдача|наличн|получено|оплачено\s*наличн|rounding\s*adj|округлен)""",
    )
    private val taxOnly = Regex("""(?iu)(порез|пдв|pdv|ндс|стопа|tax|gst|vat|sst)""")
    private val inclusive = Regex("""(?iu)(incl|inclusive|с\s*ндс|са\s*пдв)""")

    private fun isTotalLine(l: String) =
        totalWords.containsMatchIn(l) && !notTheTotal.containsMatchIn(l) &&
            (!taxOnly.containsMatchIn(l) || inclusive.containsMatchIn(l))

    /**
     * 1) the last "total" line (final totals come last: "TOTAL" then "TOTAL ROUNDED"; Serbian "Укупан износ"
     *    before "Укупан износ пореза", which is a tax line); its amount or, if OCR split it, the next line's;
     * 2) the largest amount printed at least twice (total + paid), tax/cash lines ignored;
     * 3) the largest amount.
     */
    fun total(text: String): Long? = total(listOf(text))

    /** Per OCR pass: the last total line; passes are compared, and a total matching the amount paid wins. */
    fun total(passes: List<String>): Long? {
        val allLines = passes.flatMap { it.lines() }
        // How often each amount is printed (tax lines ignored). The amount paid (card/cash) repeats the total.
        val counts = allLines.filterNot { taxOnly.containsMatchIn(it) }.flatMap(::amountsIn).groupingBy { it }.eachCount()
        val perPass = passes.mapNotNull { p ->
            val lines = p.lines()
            lines.indices.filter { isTotalLine(lines[it]) }.mapNotNull { i ->
                amountsIn(lines[i]).maxOrNull() ?: lines.getOrNull(i + 1)?.let(::amountsIn)?.maxOrNull()
            }.lastOrNull()
        }
        perPass.firstOrNull { (counts[it] ?: 0) >= 2 }?.let { return it }
        perPass.groupingBy { it }.eachCount().maxByOrNull { it.value }?.takeIf { it.value >= 2 }?.key?.let { return it }
        perPass.firstOrNull()?.let { return it }
        counts.filter { it.value >= 2 }.keys.maxOrNull()?.let { return it }
        return allLines.flatMap(::amountsIn).maxOrNull()
    }

    fun date(text: String, today: LocalDate): LocalDate? {
        val candidates = mutableListOf<LocalDate>()
        numericDate.findAll(text).forEach { m ->
            val (d, mo, y) = m.destructured
            val year = if (y.length == 2) 2000 + y.toInt() else y.toInt()
            runCatching { LocalDate.of(year, mo.toInt(), d.toInt()) }.getOrNull()?.let(candidates::add)
        }
        isoDate.findAll(text).forEach { m ->
            val (y, mo, d) = m.destructured
            runCatching { LocalDate.of(y.toInt(), mo.toInt(), d.toInt()) }.getOrNull()?.let(candidates::add)
        }
        monthDate.findAll(text).forEach { m ->
            val (d, mon, y) = m.destructured
            val month = monthOf(mon) ?: return@forEach
            val year = if (y.length == 2) 2000 + y.toInt() else y.toInt()
            runCatching { LocalDate.of(year, month, d.toInt()) }.getOrNull()?.let(candidates::add)
        }
        return candidates.filter { !it.isAfter(today) && it.isAfter(today.minusYears(15)) }
            .groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
    }

    /** "Nov", "Hov"/"Mov" (OCR misreads N), "ноя", "дек"… */
    private fun monthOf(s: String): Month? {
        val t = s.lowercase(Locale.ROOT)
        Month.entries.firstOrNull { it.getDisplayName(TextStyle.SHORT, Locale.ENGLISH).lowercase() == t }?.let { return it }
        Month.entries.firstOrNull { it.getDisplayName(TextStyle.SHORT_STANDALONE, Locale.forLanguageTag("ru")).lowercase().take(3) == t }
            ?.let { return it }
        return when (t) { "hov", "mov" -> Month.NOVEMBER; else -> null }
    }

    fun currency(text: String): String? = when {
        Regex("""(?iu)\bRSD\b|дин\.?|динар""").containsMatchIn(text) -> "RSD"
        Regex("""(?iu)\bRUB\b|руб|₽""").containsMatchIn(text) -> "RUB"
        Regex("""(?iu)\bTHB\b|฿|บาท""").containsMatchIn(text) -> "THB"
        Regex("""(?iu)\bEUR\b|€""").containsMatchIn(text) -> "EUR"
        // "$" only next to an amount: OCR turns letters into "$" (ПФР -> "II$P").
        Regex("""(?iu)\bUSD\b|\$\s?\d+[.,]\d{2}|\d+[.,]\d{2}\s?\$""").containsMatchIn(text) -> "USD"
        // Two different Serbian receipt markers (one stray "ј" in OCR garbage is not enough).
        serbianMarkers(text) >= 2 -> "RSD"
        Regex("""(?iu)\bRM\s\d+[.,]\d{2}|SDN\.?\s*BHD""").containsMatchIn(text) -> "MYR"
        Regex("""(?iu)ндс|кассир|итого|чек""").containsMatchIn(text) -> "RUB"
        else -> null
    }

    private val serbianWords = listOf(
        Regex("""(?iu)ПДВ|\bPDV\b"""), Regex("""(?iu)ПФР|\bPFR\b"""), Regex("""(?iu)фискал|fiskal"""),
        Regex("""(?iu)рачун|račun"""), Regex("""(?iu)продаја|prodaja"""), Regex("""(?iu)касир|kasir"""),
        Regex("""(?iu)износ|iznos"""), Regex("""(?iu)артикл|artikl"""), Regex("""(?iu)есир|esir"""),
        Regex("""[јЈ]"""), Regex("""(?iu)београд|beograd|нови\s*сад|novi\s*sad"""),
    )

    /** How many different Serbian receipt markers the text has (the letter "ј" exists only in Serbian Cyrillic). */
    fun serbianMarkers(text: String) = serbianWords.count { it.containsMatchIn(text) }

    private val companyForm = Regex(
        """(?iu)(\bd\.?\s?o\.?\s?o\.?\b|\bдоо\b|\bооо\b|\bоао\b|\bзао\b|\bпао\b|\bао\b|\bип\b|\bsdn\.?\s*bhd|\bltd\b|\blimited\b|\binc\b|\bllc\b|\bgmbh\b|\bpr\b|\bstr\b|\bшр\b)""",
    )

    /** Branch labels instead of a name ("OGRANAK BEOGRAD 1"), incl. a typical misread ("ОСТАНАК"). */
    private val genericStore = Regex("""(?iu)^(ogranak|огранак|останак|filijala|филијала|prodavnica|продавница|poslovnica|пословница|objekat|објекат|pj\b|радња|radnja)""")

    /** Words that are never a shop name: places, addresses, receipt labels (also as OCR garbles them). */
    private val notAName = Regex(
        """(?iu)(беог|beog|bhog|beor|нови\s|novi\s|булевар|bulevar|bynebap|ulica|улица|касир|kasir|kacup|фискал|fiskal|dhck|""" +
            """рачун|racun|račun|pa4y|есир|esir|ecmp|ечхп|промет|promet|продаја|prodaja|артикл|artikl|назив|naziv)""",
    )

    /** Does this look like real words (not OCR garbage like "DHCKAIHM PA4YH")? */
    private fun plausibleName(s: String): Boolean {
        val letters = s.count(Char::isLetter)
        if (letters < 4 || notAName.containsMatchIn(s)) return false
        if (s.split(Regex("""\s+""")).any { w -> w.any(Char::isDigit) && w.any(Char::isLetter) }) return false
        val vowels = s.lowercase().count { it in "aeiouyаеиоуяюёэы" }
        return vowels * 10 >= letters * 2 && vowels * 10 <= letters * 7
    }

    /**
     * The shop, from what survives OCR on Serbian receipts (the faded header often does not):
     * 1) the store after its 7-digit code ("1198999-Sportska akademija", "1238717-272 Maxi"), unless it is
     *    only a branch label; 2) a properly capitalised Latin name after a dash ("-Sportska akademija");
     * 3) the company after the tax ID (PIB); 4) a line with a company form (DOO, ООО, LTD…).
     * Nothing believable -> null (better empty than garbage).
     */
    fun shop(texts: List<String>, serbian: Boolean = true): String? {
        val lines = texts.flatMap { t -> t.lines().map { it.trim() }.filter { it.isNotEmpty() } }
        if (!serbian) {
            // Other countries: the company line near the top, else the first believable line.
            texts.forEach { t ->
                t.lines().map { it.trim() }.filter { it.isNotEmpty() }.take(12)
                    .firstOrNull { companyForm.containsMatchIn(it) && it.count(Char::isLetter) >= 4 }?.let { return clean(it) }
            }
            return texts.firstOrNull()?.lines()?.map { it.trim() }?.firstOrNull { l ->
                l.count { it.isLetter() } >= 4 && l.count { it.isLetter() } * 2 > l.length &&
                    !Regex("""(?iu)receipt|invoice|tax|чек|кассов""").containsMatchIn(l)
            }?.let(::clean)
        }
        val location = Regex("""(?<!\d)\d{6,8}\s*-\s*([\p{L}\d][\p{L}\d .&'’-]{2,})""")
        lines.firstNotNullOfOrNull { l ->
            location.find(l)?.groupValues?.get(1)?.let(::clean)?.takeIf { plausibleName(it) && !genericStore.containsMatchIn(it) }
        }?.let { return it }
        val dashName = Regex("""\s-\s?(\p{Lu}\p{Ll}+(?:\s\p{L}\p{Ll}+)*)\s*$""")
        lines.firstNotNullOfOrNull { l -> dashName.find(l)?.groupValues?.get(1)?.takeIf(::plausibleName) }?.let { return it }
        val pib = Regex("""(?<!\d)\d{7,9}(?!\d)""")
        lines.forEachIndexed { i, l ->
            val m = pib.find(l) ?: return@forEachIndexed
            val after = clean(l.substring(m.range.last + 1))
            if (after != null && plausibleName(after)) return after
            val next = lines.getOrNull(i + 1)?.let(::clean)
            if (next != null && plausibleName(next) && !genericStore.containsMatchIn(next)) return next
        }
        lines.take(40).firstOrNull { companyForm.containsMatchIn(it) && plausibleName(it) }?.let { return clean(it) }
        return null
    }

    // "2.190,00 1 2.190,00" or "439,99 2 879,98": unit price, quantity, total.
    private val priceLine = Regex("""^\D{0,6}(\d[\d.,]*[.,]\d{2})\s+([\dilI|]+(?:[.,]\d{1,3})?)\s+(\d[\d.,]*[.,]\d{2})\D{0,4}$""")
    private val twoAmountLine = Regex("""^\D{0,6}(\d[\d.,]*[.,]\d{2})\s+(\d[\d.,]*[.,]\d{2})\D{0,4}$""")
    private val itemsHeader = Regex("""(?iu)(назив|naziv|артикл|artikl)""")

    /**
     * Serbian fiscal receipt layout: after the "Назив Цена Кол. Укупно" header each product is its name
     * (one or more lines) followed by "price qty total". Stops at the total line.
     */
    fun items(texts: List<String>): List<DraftItem> {
        var best = emptyList<DraftItem>()
        for (t in texts) {
            val lines = t.lines().map { it.trim() }.filter { it.isNotEmpty() }
            // The last header line ("Артикли", then "Назив Цена Кол. Укупно").
            val first = lines.indexOfFirst { itemsHeader.containsMatchIn(it) }
            if (first < 0) continue
            var start = first
            while (start + 1 < lines.size && itemsHeader.containsMatchIn(lines[start + 1])) start++
            val found = mutableListOf<DraftItem>()
            val name = StringBuilder()
            for (l in lines.drop(start + 1)) {
                if (totalWords.containsMatchIn(l) && !itemsHeader.containsMatchIn(l)) break
                val m = priceLine.find(l)
                val m2 = if (m == null) twoAmountLine.find(l) else null
                if (m != null || m2 != null) {
                    val unit = amount((m ?: m2)!!.groupValues[1])
                    val qty = if (m != null) {
                        m.groupValues[2].replace(Regex("[ilI|]"), "1").replace(',', '.').toBigDecimalOrNull()?.movePointRight(3)?.toLong()
                    } else {
                        1000L
                    }
                    val sum = amount(if (m != null) m.groupValues[3] else m2!!.groupValues[2])
                    val n = cleanItemName(name.toString())
                    if (unit != null && qty != null && sum != null && n != null) found += DraftItem(n, qty, unit, sum)
                    name.clear()
                } else if (l.count(Char::isLetter) >= 3) {
                    name.append(l).append(' ')
                }
            }
            if (found.size > best.size) best = found
        }
        return best
    }

    private fun cleanItemName(s: String): String? =
        s.replace(Regex("""\((Ђ|Е|Г|А|b|h|E|A|G|kom|ком)\)"""), "")
            .replace(Regex("""[|_~"“„]+"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim(' ', ':', '.', '-').takeIf { it.count(Char::isLetter) >= 3 }

    private fun clean(s: String) = s.trim(' ', '"', '„', ':', '|', '_', '-', '=').trim().ifEmpty { null }
}
