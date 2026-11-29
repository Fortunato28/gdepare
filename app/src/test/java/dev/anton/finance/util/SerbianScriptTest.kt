package dev.anton.finance.util

import dev.anton.finance.fiscal.ItemNames
import org.junit.Assert.assertEquals
import org.junit.Test

class SerbianScriptTest {
    @Test
    fun transliterates() {
        assertEquals("Sportska", SerbianScript.toLatin("Спортска"))
        assertEquals("Beograd-Novi Beograd", SerbianScript.toLatin("Београд-Нови Београд"))
        assertEquals("BULEVAR MIHAJLA PUPINA", SerbianScript.toLatin("БУЛЕВАР МИХАЈЛА ПУПИНА"))
        assertEquals("Ljubljana LJUBLJANA Džak Đorđe Čačak Šabac Žabalj Ćuprija", SerbianScript.toLatin("Љубљана ЉУБЉАНА Џак Ђорђе Чачак Шабац Жабаљ Ћуприја"))
        assertEquals("Ostrovit Creatine", SerbianScript.toLatin("Ostrovit Creatine"))
    }

    @Test
    fun rulesMatchAcrossScripts() {
        assertEquals(ItemNames.normalize("Hleb beli 500g"), ItemNames.normalize("ХЛЕБ БЕЛИ 500g"))
    }
}
