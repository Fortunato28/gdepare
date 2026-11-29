package dev.anton.finance.fiscal

import java.util.Locale

object ItemNames {
    /**
     * Name used for category rules: Serbian Cyrillic written in Latin (so "ХЛЕБ" and "Hleb" are the same
     * product), lower case, single spaces.
     */
    fun normalize(name: String): String =
        dev.anton.finance.util.SerbianScript.toLatin(name).lowercase(Locale.ROOT).replace(Regex("""\s+"""), " ").trim()
}
