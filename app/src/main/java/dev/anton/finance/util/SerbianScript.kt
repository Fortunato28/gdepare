package dev.anton.finance.util

/**
 * Serbian Cyrillic <-> Latin is a fixed one-to-one alphabet mapping (Vuk Karadžić / Gaj), so text in either
 * script can be compared and shown in one script without guessing.
 */
object SerbianScript {
    private val map = mapOf(
        'А' to "A", 'Б' to "B", 'В' to "V", 'Г' to "G", 'Д' to "D", 'Ђ' to "Đ", 'Е' to "E", 'Ж' to "Ž",
        'З' to "Z", 'И' to "I", 'Ј' to "J", 'К' to "K", 'Л' to "L", 'Љ' to "Lj", 'М' to "M", 'Н' to "N",
        'Њ' to "Nj", 'О' to "O", 'П' to "P", 'Р' to "R", 'С' to "S", 'Т' to "T", 'Ћ' to "Ć", 'У' to "U",
        'Ф' to "F", 'Х' to "H", 'Ц' to "C", 'Ч' to "Č", 'Џ' to "Dž", 'Ш' to "Š",
    )

    /** "Сportска академија" -> "Sportska akademija", "ЉУБЉАНА" -> "LJUBLJANA". Non-Serbian letters stay. */
    fun toLatin(s: String): String {
        val out = StringBuilder(s.length)
        s.forEachIndexed { i, c ->
            val upper = c.uppercaseChar()
            val latin = map[upper]
            if (latin == null) {
                out.append(c)
            } else if (c.isLowerCase()) {
                out.append(latin.lowercase())
            } else if (latin.length == 2) {
                // Lj / LJ: all caps when the neighbours are capitals.
                val next = s.getOrNull(i + 1)
                out.append(if (next != null && next.isUpperCase()) latin.uppercase() else latin)
            } else {
                out.append(latin)
            }
        }
        return out.toString()
    }

    fun hasCyrillic(s: String) = s.any { it in 'Ѐ'..'ӿ' }
}
