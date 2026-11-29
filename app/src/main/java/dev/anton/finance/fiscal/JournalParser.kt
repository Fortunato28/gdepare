package dev.anton.finance.fiscal

/** Reads what is only available in the printed receipt text ("journal"): VAT labels and rates. */
internal object JournalParser {
    data class JournalItem(val nameText: String, val label: String?)

    // "       439,99          2          879,98"  (price, quantity, total; refunds may be negative)
    private val priceLine = Regex("""^\s*-?[\d.]+,\d{2}\s+-?[\d.,]+\s+-?[\d.]+,\d{2}\s*$""")
    private val labelAtEnd = Regex("""\(([^()]+)\)\s*$""")
    // "Ђ           О-ПДВ   20,00%        437,32"
    private val taxLine = Regex("""^\s*(\S+)\s+\S+\s+(\d+(?:,\d+)?)%\s+-?[\d.]+,\d{2}\s*$""")

    fun items(journal: String): List<JournalItem> {
        val lines = journal.lines()
        val start = lines.indexOfFirst { it.trimStart().startsWith("Назив") }
        if (start < 0) return emptyList()
        val result = mutableListOf<JournalItem>()
        val nameBuffer = StringBuilder()
        for (line in lines.drop(start + 1)) {
            if (line.trimStart().startsWith("----") || line.trimStart().startsWith("====")) break
            if (priceLine.matches(line)) {
                val name = nameBuffer.toString().trim()
                result += JournalItem(name, labelAtEnd.find(name)?.groupValues?.get(1)?.trim())
                nameBuffer.clear()
            } else {
                // Long names wrap over several lines.
                nameBuffer.append(line.trimEnd()).append(' ')
            }
        }
        return result
    }

    /** VAT label -> rate in basis points. */
    fun taxRates(journal: String): Map<String, Int> =
        journal.lines().mapNotNull { line ->
            val m = taxLine.find(line) ?: return@mapNotNull null
            val bp = m.groupValues[2].replace(',', '.').toBigDecimal().movePointRight(2).toInt()
            m.groupValues[1] to bp
        }.toMap()
}
