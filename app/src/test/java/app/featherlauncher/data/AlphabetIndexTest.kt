package app.featherlauncher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlphabetIndexTest {

    @Test
    fun `sectionLetterFor normalizes ascii, case, diacritics, and symbols`() {
        assertEquals('A', AlphabetIndex.sectionLetterFor("Alarm"))
        assertEquals('A', AlphabetIndex.sectionLetterFor("  anki "))
        assertEquals('E', AlphabetIndex.sectionLetterFor("Éclair"))
        assertEquals('U', AlphabetIndex.sectionLetterFor("über"))
        assertEquals('#', AlphabetIndex.sectionLetterFor("1Password"))
        assertEquals('#', AlphabetIndex.sectionLetterFor("★ Favorites"))
        assertEquals('#', AlphabetIndex.sectionLetterFor(""))
        assertEquals('#', AlphabetIndex.sectionLetterFor("   "))
    }

    @Test
    fun `indexSorted inserts section headers and computes exact offsets`() {
        val apps = listOf("1Password", "Anki", "Aurora", "Camera", "Éclair", "Spotify")
        val indexed = AlphabetIndex.indexSorted(
            entries = apps,
            includeSectionHeaders = true,
            labelOf = { it },
            createHeader = { "HDR:$it" },
        )

        assertEquals(listOf('#', 'A', 'C', 'E', 'S'), indexed.letters)
        assertEquals(
            listOf(
                "HDR:#", "1Password",
                "HDR:A", "Anki", "Aurora",
                "HDR:C", "Camera",
                "HDR:E", "Éclair",
                "HDR:S", "Spotify",
            ),
            indexed.items,
        )
        assertEquals(0, indexed.letterToPosition['#'])
        assertEquals(2, indexed.letterToPosition['A'])
        assertEquals(5, indexed.letterToPosition['C'])
        assertEquals(7, indexed.letterToPosition['E'])
        assertEquals(9, indexed.letterToPosition['S'])
    }

    @Test
    fun `indexSorted without headers maps directly to first app per letter`() {
        val apps = listOf("Anki", "Aurora", "Camera", "Spotify")
        val indexed = AlphabetIndex.indexSorted(
            entries = apps,
            includeSectionHeaders = false,
            labelOf = { it },
            createHeader = { "HDR:$it" },
        )

        assertEquals(apps, indexed.items)
        assertEquals(listOf('A', 'C', 'S'), indexed.letters)
        assertEquals(0, indexed.letterToPosition['A'])
        assertEquals(2, indexed.letterToPosition['C'])
        assertEquals(3, indexed.letterToPosition['S'])
    }

    @Test
    fun `resolvePosition finds exact match, next available letter, or last letter`() {
        val apps = listOf("1Password", "Anki", "Camera", "Maps")
        val indexed = AlphabetIndex.indexSorted(
            entries = apps,
            includeSectionHeaders = true,
            labelOf = { it },
            createHeader = { "HDR:$it" },
        )
        assertEquals(0, AlphabetIndex.resolvePosition(indexed, '#'))
        assertEquals(2, AlphabetIndex.resolvePosition(indexed, 'A'))
        assertEquals(4, AlphabetIndex.resolvePosition(indexed, 'B')) // falls forward to C
        assertEquals(6, AlphabetIndex.resolvePosition(indexed, 'G')) // falls forward to M
        assertEquals(6, AlphabetIndex.resolvePosition(indexed, 'Z')) // clamps to last M
    }

    @Test
    fun `rangeForLetter covers only that letter's section`() {
        val apps = listOf("1Password", "Anki", "Aurora", "Camera", "Maps")
        val indexed = AlphabetIndex.indexSorted(
            entries = apps,
            includeSectionHeaders = true,
            labelOf = { it },
            createHeader = { "HDR:$it" },
        )
        assertEquals(listOf("HDR:A", "Anki", "Aurora"), indexed.items.slice(AlphabetIndex.rangeForLetter(indexed, 'A')))
        assertEquals(listOf("HDR:M", "Maps"), indexed.items.slice(AlphabetIndex.rangeForLetter(indexed, 'M')))
        assertTrue(AlphabetIndex.rangeForLetter(indexed, 'Z').isEmpty())
    }

    @Test
    fun `build handles empty list and private space header cleanly`() {
        val empty = AlphabetIndex.build(emptyList(), includeSectionHeaders = true)
        assertTrue(empty.items.isEmpty())
        assertTrue(empty.letters.isEmpty())
        assertNull(AlphabetIndex.resolvePosition(empty, 'A'))

        val withPrivate = AlphabetIndex.build(
            apps = emptyList(),
            includeSectionHeaders = true,
            privateSpaceAvailable = true,
            privateSpaceLocked = true,
        )
        assertEquals(1, withPrivate.items.size)
        assertTrue(withPrivate.items[0] is AppModel.PrivateSpaceHeader)
        assertTrue(AlphabetIndex.rangeForLetter(withPrivate, 'A').isEmpty())
    }

    private fun index(sorted: List<String>) =
        AlphabetIndex.indexSorted(sorted, includeSectionHeaders = true, labelOf = { it }, createHeader = { "HDR:$it" })

    @Test
    fun `digits and other scripts share one hash section`() {
        val indexed = index(listOf("1Password", "Anki", "Zoom", "Телеграм", "カメラ"))

        assertEquals(listOf('#', 'A', 'Z'), indexed.letters)
        assertEquals(1, indexed.items.count { it == "HDR:#" })
        assertEquals(listOf("HDR:#", "1Password", "Телеграм", "カメラ"), indexed.items.slice(AlphabetIndex.rangeForLetter(indexed, '#')))
        assertEquals(listOf("HDR:Z", "Zoom"), indexed.items.slice(AlphabetIndex.rangeForLetter(indexed, 'Z')))
    }

    @Test
    fun `accented names sorted after Z still join their base letter`() {
        // Swedish collation puts Å after Z.
        val indexed = index(listOf("Anki", "Zoom", "Åhlens"))

        assertEquals(listOf('A', 'Z'), indexed.letters)
        assertEquals(listOf("HDR:A", "Anki", "Åhlens"), indexed.items.slice(AlphabetIndex.rangeForLetter(indexed, 'A')))
    }
}
