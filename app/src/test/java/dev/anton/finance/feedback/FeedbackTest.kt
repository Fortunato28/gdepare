package dev.anton.finance.feedback

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class FeedbackTest {
    @Test
    fun limitResetsEachMonth() {
        assertEquals("2026-11", Feedback.monthKey(LocalDate.of(2026, 11, 29)))
        assertEquals(50, Feedback.left(null, 0, "2026-11"))
        assertEquals(47, Feedback.left("2026-11", 3, "2026-11"))
        assertEquals(0, Feedback.left("2026-11", 52, "2026-11"))
        assertEquals(50, Feedback.left("2026-10", 50, "2026-11"))
    }
}
