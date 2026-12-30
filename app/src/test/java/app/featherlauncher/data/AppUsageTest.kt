package app.featherlauncher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUsageTest {
    private fun score(vararg launches: Double) =
        launches.fold(null as Double?) { score, now -> AppUsage.addLaunch(score, now) }!!

    @Test
    fun `more launches rank higher, and one recent launch does not beat a habit`() {
        assertTrue(score(1500.0, 1500.0) > score(1500.0))
        assertTrue(score(1500.0, 1500.0, 1500.0, 1500.0, 1500.0) > score(1500.1))
    }

    @Test
    fun `a launch loses half its weight per half-life`() {
        assertEquals(score(1501.0), score(1500.0, 1500.0), 1e-9)
        assertTrue(score(1505.0) > score(1500.0, 1500.0, 1500.0))
    }

    @Test
    fun `a single launch still counts after hundreds, as stored`() {
        val many = generateSequence(1500.0) { AppUsage.addLaunch(it, 1500.0) }.elementAt(500)
        assertTrue(AppUsage.addLaunch(many, 1500.0).toFloat() > many.toFloat())
    }

    @Test
    fun `usage sorts inside a letter and leaves the rest alphabetical`() {
        val used = mapOf("Chrome" to 2f, "Clock" to 1f, "Zoom" to 9f)
        val indexed = AlphabetIndex.indexSorted(
            entries = listOf("Anki", "Calculator", "Camera", "Chrome", "Clock", "Zoom"),
            includeSectionHeaders = false,
            labelOf = { it },
            createHeader = { "HDR:$it" },
            scoreOf = { used[it] ?: Float.NEGATIVE_INFINITY },
        )
        assertEquals(listOf("Anki", "Chrome", "Clock", "Calculator", "Camera", "Zoom"), indexed.items)
    }
}
