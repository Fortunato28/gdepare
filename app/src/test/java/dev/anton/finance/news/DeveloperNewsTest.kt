package dev.anton.finance.news

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeveloperNewsTest {
    private val file = """
        {"format":1,"messages":[
          {"id":"a","date":"2026-11-01","title":{"en":"Old","ru":"Старое","sr":"Старо"},"text":{"en":"x"}},
          {"id":"b","date":"2026-11-29","title":{"en":"New"},"text":{"en":"y"},"link":"https://example.org"},
          {"id":"c","date":"2026-11-30","title":{"en":"Future app"},"minVersion":999},
          {"id":"d","date":"2026-11-30","title":{"en":"Old app"},"maxVersion":1},
          {"id":"e","date":"2026-11-30","title":{"en":"Bad link"},"link":"javascript:alert(1)"}
        ]}
    """.trimIndent()

    @Test
    fun parsesLanguagesVersionsAndOrder() {
        val en = DeveloperNews.parse(file, "en", versionCode = 5)!!
        assertEquals(listOf("e", "b", "a"), en.map { it.id })
        assertNull(en[0].link)
        assertEquals("https://example.org", en[1].link)
        assertEquals("Старое", DeveloperNews.parse(file, "ru", 5)!!.last().title)
        assertEquals("Staro", DeveloperNews.parse(file, "sr-Latn", 5)!!.last().title)
        assertEquals("New", DeveloperNews.parse(file, "ru", 5)!![1].title) // falls back to English
        assertNull(DeveloperNews.parse("not json", "en", 5))
    }
}

class DeveloperNewsArchiveTest {
    @Test
    fun keepsRemovedMessagesAndTakesFixes() {
        val first = """{"format":1,"messages":[{"id":"a","date":"2026-11-01","title":{"en":"Typo"}},{"id":"b","date":"2026-11-02","title":{"en":"B"}}]}"""
        val second = """{"format":1,"messages":[{"id":"a","date":"2026-11-01","title":{"en":"Fixed"}},{"id":"c","date":"2026-11-03","title":{"en":"C"}}]}"""
        val merged = DeveloperNews.merge(DeveloperNews.merge(null, first), second)
        val list = DeveloperNews.parse(merged, "en", 5)!!
        org.junit.Assert.assertEquals(listOf("c", "b", "a"), list.map { it.id })
        org.junit.Assert.assertEquals("Fixed", list.last().title)
        // A broken download changes nothing.
        org.junit.Assert.assertEquals(3, DeveloperNews.parse(DeveloperNews.merge(merged, "oops"), "en", 5)!!.size)
    }
}
