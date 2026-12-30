package app.featherlauncher.data

import java.text.Normalizer

/**
 * Pure domain indexer for Niagara-style alphabetical navigation.
 * Groups sorted apps into A–Z / # buckets and maps each letter to its exact
 * RecyclerView adapter position without holding any Android view references.
 */
object AlphabetIndex {

    const val HOME_SYMBOL: Char = '\u2605' // ★
    const val OTHER_SYMBOL: Char = '#'

    private val combiningMarks = Regex("\\p{InCombiningDiacriticalMarks}+")

    data class Indexed<T>(
        val items: List<T>,
        val letters: List<Char>,
        val letterToPosition: Map<Char, Int>,
    )

    fun sectionLetterFor(label: String): Char {
        val trimmed = label.trim()
        if (trimmed.isEmpty()) return OTHER_SYMBOL
        val normalized = Normalizer.normalize(trimmed, Normalizer.Form.NFD)
            .replace(combiningMarks, "")
        val first = normalized.firstOrNull { !it.isWhitespace() }?.uppercaseChar()
            ?: return OTHER_SYMBOL
        return if (first in 'A'..'Z') first else OTHER_SYMBOL
    }

    fun <T> indexSorted(
        entries: List<T>,
        includeSectionHeaders: Boolean,
        labelOf: (T) -> String,
        createHeader: (Char) -> T,
    ): Indexed<T> {
        val items = ArrayList<T>(entries.size + 28)
        val letters = ArrayList<Char>(27)
        val positions = LinkedHashMap<Char, Int>(27)

        var lastLetter: Char? = null
        for (entry in entries) {
            val letter = sectionLetterFor(labelOf(entry))
            if (letter != lastLetter) {
                val startPos = items.size
                if (!positions.containsKey(letter)) {
                    letters.add(letter)
                    positions[letter] = startPos
                }
                if (includeSectionHeaders) {
                    items.add(createHeader(letter))
                }
                lastLetter = letter
            }
            items.add(entry)
        }

        return Indexed(
            items = items,
            letters = letters,
            letterToPosition = positions,
        )
    }

    fun build(
        apps: List<AppModel>,
        includeSectionHeaders: Boolean = true,
        privateSpaceAvailable: Boolean = false,
        privateSpaceLocked: Boolean = true,
        privateSpaceApps: List<AppModel> = emptyList(),
    ): Indexed<AppModel> {
        val filtered = apps.filter { it !is AppModel.SectionHeader && it !is AppModel.PrivateSpaceHeader }
        val base = indexSorted(
            entries = filtered,
            includeSectionHeaders = includeSectionHeaders,
            labelOf = { it.appLabel },
            createHeader = { AppModel.SectionHeader(it) },
        )
        if (!privateSpaceAvailable) return base

        val combined = ArrayList<AppModel>(base.items.size + privateSpaceApps.size + 1)
        combined.addAll(base.items)
        combined.add(AppModel.PrivateSpaceHeader(isLocked = privateSpaceLocked))
        if (!privateSpaceLocked) combined.addAll(privateSpaceApps)
        return base.copy(items = combined)
    }

    /**
     * Resolves the closest adapter position for [target] even if that exact letter
     * has no apps (falls back to the nearest following section, or last section).
     */
    fun <T> resolvePosition(result: Indexed<T>, target: Char): Int? {
        result.letterToPosition[target]?.let { return it }
        if (result.letters.isEmpty()) return null
        for (letter in result.letters) {
            if (letter >= target) return result.letterToPosition[letter]
        }
        return result.letterToPosition[result.letters.last()]
    }

    /**
     * Returns only the slice belonging to [letter] (including its header if present)
     * for Niagara-style isolated focus while actively scrubbing the alphabet wave.
     */
    fun <T> itemsForLetter(result: Indexed<T>, letter: Char): List<T> {
        val start = result.letterToPosition[letter] ?: return emptyList()
        val idx = result.letters.indexOf(letter)
        val end = if (idx >= 0 && idx + 1 < result.letters.size) {
            result.letterToPosition[result.letters[idx + 1]] ?: result.items.size
        } else {
            // Stop before trailing PrivateSpaceHeader if present.
            val privIdx = result.items.indexOfFirst { it is AppModel.PrivateSpaceHeader }
            if (privIdx in start until result.items.size) privIdx else result.items.size
        }
        return if (start in 0 until end && end <= result.items.size) {
            result.items.subList(start, end)
        } else {
            emptyList()
        }
    }
}
