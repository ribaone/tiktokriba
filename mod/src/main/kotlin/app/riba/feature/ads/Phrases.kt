package app.riba.feature.ads

/**
 * A list of words and phrases to look for in speech that a machine wrote down:
 * with endings, misheard letters, words split or run together, and the same
 * name in Russian or Latin letters.
 */
class Phrases(entries: List<String>) {
    /** A word as [key] writes it, and the line it is on. */
    class Token(val key: String, val line: Int)

    /** An entry found: from token [first] to token [last]. */
    class Hit(val entry: String, val first: Int, val last: Int)

    private class Word(key: String) {
        /** Russian endings change the last vowels: what is before them stays. */
        val stem = if (key.length < 5) key else key.trimEnd { it in VOWELS }.let { if (it.length >= 4) it else key.take(4) }
        val ending = when {
            key.length < 4 -> 0
            key.length == 4 -> 2
            else -> 3
        }
        val typos = when {
            stem.length >= 11 -> 2
            stem.length >= 7 -> 1
            else -> 0
        }

        fun exactly(token: String) =
            token.startsWith(stem) && token.length - stem.length <= ending && (stem.length until token.length).all { token[it].isLetter() }

        fun fits(token: String): Boolean {
            if (exactly(token)) return true
            if (typos == 0 || token.isEmpty() || token[0] != stem[0]) return false
            return (0..ending).any { cut -> token.length - cut > 0 && near(token.dropLast(cut), stem, typos) }
        }
    }

    private class Entry(val text: String, keys: List<String>) {
        val words = keys.map(::Word)
        val whole = Word(keys.joinToString(""))
    }

    private val entries = entries.mapNotNull { text -> words(text).takeIf { it.isNotEmpty() }?.let { Entry(text, it) } }

    val isEmpty get() = entries.isEmpty()

    /** Everything from the list in [tokens], in order. */
    fun find(tokens: List<Token>): List<Hit> = tokens.indices.mapNotNull { at ->
        entries.firstNotNullOfOrNull { entry -> end(tokens, at, entry)?.let { Hit(entry.text, at, it) } }
    }

    private fun end(tokens: List<Token>, at: Int, entry: Entry): Int? = apart(tokens, at, entry) ?: together(tokens, at, entry)

    /** Word by word; one more word may stand between those of a longer phrase: "the link is in the bio". */
    private fun apart(tokens: List<Token>, at: Int, entry: Entry): Int? {
        var next = at
        entry.words.forEachIndexed { i, word ->
            next = when {
                next < tokens.size && word.fits(tokens[next].key) -> next + 1
                i > 0 && entry.words.size >= 3 && next + 1 < tokens.size && word.fits(tokens[next + 1].key) -> next + 2
                else -> return null
            }
        }
        return next - 1
    }

    /** The entry's letters in up to three words, however they are split. */
    private fun together(tokens: List<Token>, at: Int, entry: Entry): Int? {
        if (entry.whole.stem.length < 5) return null
        var text = ""
        for (last in at until minOf(at + 3, tokens.size)) {
            text += tokens[last].key
            if (entry.whole.exactly(text)) return last
            if (text.length > entry.whole.stem.length + 3) return null
        }
        return null
    }

    companion object {
        private const val VOWELS = "aeiouy"
        private val WORD = Regex("""[\p{L}\p{N}]+""")
        private val LATIN = mapOf(
            'а' to "a", 'б' to "b", 'в' to "v", 'г' to "g", 'д' to "d", 'е' to "e", 'ё' to "e", 'ж' to "zh", 'з' to "z", 'и' to "i", 'й' to "i",
            'к' to "k", 'л' to "l", 'м' to "m", 'н' to "n", 'о' to "o", 'п' to "p", 'р' to "r", 'с' to "s", 'т' to "t", 'у' to "u", 'ф' to "f",
            'х' to "h", 'ц' to "c", 'ч' to "ch", 'ш' to "sh", 'щ' to "sh", 'ъ' to "", 'ы' to "y", 'ь' to "", 'э' to "e", 'ю' to "u", 'я' to "ya",
        )

        /** The words of [text], lowercase and in Latin letters. */
        fun words(text: String): List<String> = WORD.findAll(text).map { word ->
            buildString { for (c in word.value) c.lowercaseChar().let { append(LATIN[it] ?: it) } }
        }.filter { it.isNotEmpty() }.toList()

        /** Whether [a] becomes [b] with at most [most] letters changed, added or dropped. */
        fun near(a: String, b: String, most: Int): Boolean {
            if (kotlin.math.abs(a.length - b.length) > most) return false
            var row = IntArray(b.length + 1) { it }
            for (i in a.indices) {
                val next = IntArray(b.length + 1)
                next[0] = i + 1
                for (j in b.indices) next[j + 1] = minOf(next[j] + 1, row[j + 1] + 1, row[j] + if (a[i] == b[j]) 0 else 1)
                row = next
            }
            return row[b.length] <= most
        }
    }
}
