package dev.anton.finance.util

import kotlin.math.abs

/** Money helpers. Amounts are Long in para (1 RSD = 100 para). */
object Money {

    /**
     * Parses user input like "1234", "1234.5", "1234,50", "1,234.56", "1.234,56", "1 234".
     * A single separator followed by exactly 3 digits is treated as a thousands separator.
     * Returns null for invalid input or more than 2 decimal digits.
     */
    fun parse(input: String): Long? {
        val s = input.trim().replace(" ", "").replace(" ", "")
        if (s.isEmpty() || !s.all { it.isDigit() || it == '.' || it == ',' }) return null

        val lastDot = s.lastIndexOf('.')
        val lastComma = s.lastIndexOf(',')
        val decimalSep: Char? = when {
            lastDot >= 0 && lastComma >= 0 -> if (lastDot > lastComma) '.' else ','
            lastDot >= 0 || lastComma >= 0 -> {
                val sep = if (lastDot >= 0) '.' else ','
                val count = s.count { it == sep }
                val digitsAfter = s.length - s.lastIndexOf(sep) - 1
                if (count == 1 && digitsAfter != 3) sep else null
            }
            else -> null
        }

        val intPart: String
        val fracPart: String
        if (decimalSep != null) {
            val idx = s.lastIndexOf(decimalSep)
            intPart = s.substring(0, idx).filter { it.isDigit() }
            fracPart = s.substring(idx + 1)
            if (!fracPart.all { it.isDigit() } || fracPart.length > 2) return null
        } else {
            intPart = s.filter { it.isDigit() }
            fracPart = ""
        }
        if (intPart.isEmpty() && fracPart.isEmpty()) return null
        if (intPart.length > 15) return null

        val units = if (intPart.isEmpty()) 0L else intPart.toLong()
        val para = fracPart.padEnd(2, '0').ifEmpty { "00" }.toLong()
        return units * 100 + para
    }

    /**
     * A typed amount, forgiving: currency codes and symbols, spaces, a leading "+", "-" or "−" are fine
     * ("−1 250,50 €", "RSD 3.000"). Returns (negative, para) or null if there is no amount in it.
     */
    fun parseLenient(input: String): Pair<Boolean, Long>? {
        var s = input.trim()
        val minus = s.startsWith("-") || s.startsWith("−") || s.endsWith("-")
        s = s.filter { it.isDigit() || it == '.' || it == ',' }.trim('.', ',')
        return parse(s)?.let { minus to it }
    }

    /** Plain text for an input field: "2190.5" -> "2190.50", whole amounts without decimals. */
    fun toInput(para: Long): String {
        val sign = if (para < 0) "-" else ""
        val units = abs(para) / 100
        val frac = abs(para % 100)
        return sign + if (frac == 0L) units.toString() else "$units.${frac.toString().padStart(2, '0')}"
    }

    /** Formats para as "1,234.56 RSD". Whole amounts drop the decimals: "1,234 RSD". */
    fun format(para: Long, currency: String = "RSD"): String {
        val sign = if (para < 0) "-" else ""
        val a = abs(para)
        val units = a / 100
        val frac = a % 100
        val grouped = units.toString().reversed().chunked(3).joinToString(",").reversed()
        val number = if (frac == 0L) grouped else "$grouped.${frac.toString().padStart(2, '0')}"
        return "$sign$number $currency"
    }
}

/** Quantities are Long in thousandths. */
object Quantity {
    fun format(thousandths: Long): String {
        val whole = thousandths / 1000
        val frac = kotlin.math.abs(thousandths % 1000)
        return if (frac == 0L) whole.toString() else "$whole.${frac.toString().padStart(3, '0').trimEnd('0')}"
    }
}

/** Shop names for display. */
object ShopNames {
    /** "272 Maxi" -> "Maxi", "105-IDEA" -> "IDEA": the store number means nothing to a person. */
    fun clean(name: String?): String? =
        name?.replace(Regex("""^\s*\d+\s*[-–.]?\s*"""), "")?.trim()?.ifEmpty { name.trim() }
}
