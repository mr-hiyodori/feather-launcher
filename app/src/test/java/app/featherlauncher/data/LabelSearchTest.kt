package app.featherlauncher.data

import org.junit.Assert.assertEquals
import org.junit.Test

class LabelSearchTest {
    private val search = LabelSearch(listOf("1Password", "Éclair", "F-Droid", "Quillfox", "Quiltzebra")) { it }

    @Test
    fun `results always belong to the given query`() {
        assertEquals("1Password", search.matches("").first())
        assertEquals(listOf("Quillfox", "Quiltzebra"), search.matches("qui"))
        assertEquals(listOf("Quillfox"), search.matches("quill"))
        assertEquals(emptyList<String>(), search.matches("nothing"))
    }

    @Test
    fun `ignores case, accents, separators and outer spaces`() {
        assertEquals(listOf("Éclair"), search.matches("ecl"))
        assertEquals(listOf("F-Droid"), search.matches("fdroid"))
        assertEquals(listOf("Quillfox"), search.matches(" QUILLF "))
    }

    @Test
    fun `a query of only separators does not match everything`() {
        assertEquals(listOf("F-Droid"), search.matches("-"))
    }
}
