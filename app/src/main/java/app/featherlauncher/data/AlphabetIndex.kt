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
        scoreOf: (T) -> Float = { 0f },
    ): Indexed<T> {
        // Group instead of trusting the sort: collators put digits before A but other scripts after Z,
        // and both belong under '#'. Entries keep their sorted order inside each group.
        val groups = entries.groupBy { sectionLetterFor(labelOf(it)) }.toSortedMap()

        val items = ArrayList<T>(entries.size + groups.size)
        val positions = LinkedHashMap<Char, Int>(groups.size)
        for ((letter, group) in groups) {
            positions[letter] = items.size
            if (includeSectionHeaders) items.add(createHeader(letter))
            items.addAll(group.sortedByDescending(scoreOf)) // Stable, so equal scores stay alphabetical.
        }
        val letters = positions.keys.toList()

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
        scoreOf: (AppModel) -> Float = { 0f },
    ): Indexed<AppModel> {
        val filtered = apps.filter { it !is AppModel.SectionHeader && it !is AppModel.PrivateSpaceHeader }
        val base = indexSorted(
            entries = filtered,
            includeSectionHeaders = includeSectionHeaders,
            labelOf = { it.appLabel },
            createHeader = { AppModel.SectionHeader(it) },
            scoreOf = scoreOf,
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

    /** The adapter positions of [letter]'s section, header included; empty if it has no apps. */
    fun <T> rangeForLetter(result: Indexed<T>, letter: Char): IntRange {
        val start = result.letterToPosition[letter] ?: return IntRange.EMPTY
        val next = result.letters.getOrNull(result.letters.indexOf(letter) + 1)
        val end = next?.let(result.letterToPosition::get)
            ?: result.items.indexOfFirst { it is AppModel.PrivateSpaceHeader }.takeIf { it >= start }
            ?: result.items.size
        return start until end
    }
}
