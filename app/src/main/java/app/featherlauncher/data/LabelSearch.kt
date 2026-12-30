package app.featherlauncher.data

import java.text.Normalizer

/**
 * Synchronous label search over a fixed list. Normalized keys are computed once, on first use, so each
 * keystroke only does substring checks and the results always belong to the text that was typed.
 */
class LabelSearch<T>(private val items: List<T>, private val labelOf: (T) -> String) {

    private val keys: List<String> by lazy(LazyThreadSafetyMode.NONE) { items.map { normalize(labelOf(it)) } }

    fun matches(query: CharSequence): List<T> {
        val plain = query.trim()
        if (plain.isEmpty()) return items
        val normalized = normalize(plain)
        return items.filterIndexed { i, item ->
            labelOf(item).contains(plain, ignoreCase = true) ||
                (normalized.isNotEmpty() && keys[i].contains(normalized, ignoreCase = true))
        }
    }

    private companion object {
        val DIACRITICS = Regex("\\p{InCombiningDiacriticalMarks}+")
        val SEPARATORS = Regex("[-_+,.`'\\s\\p{Z}]")

        fun normalize(text: CharSequence): String =
            Normalizer.normalize(text, Normalizer.Form.NFD).replace(DIACRITICS, "").replace(SEPARATORS, "")
    }
}
