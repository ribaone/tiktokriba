package app.riba.feature.lang

/**
 * What TikTok puts into its texts: %s and the like, {name}, <b>. A rewritten
 * text keeps exactly those of the original. TikTok formats texts and looks for
 * the inserted words in them afterwards, and a missing or extra one crashes it.
 */
object Inserts {
    private val FORMAT = Regex("%(?:(\\d+)\\$)?[-#+0,(]*\\d*(?:\\.\\d+)?([a-zA-Z@])")
    private val OTHER = Regex("\\{[^{}]*\\}|<[^<>]+>")

    fun of(text: String): List<String> {
        val plain = text.replace("%%", "")
        return (FORMAT.findAll(plain) + OTHER.findAll(plain)).map { it.value }.toList()
    }

    /** Whether [to] can stand in for [from]. */
    fun fit(from: String, to: String): Boolean =
        of(from).sorted() == of(to).sorted() && (!formats(from, from) || formats(to, from))

    /** Whether [text] survives String.format with what [from] is given; false too when [from] is given nothing. */
    private fun formats(text: String, from: String): Boolean {
        val plain = from.replace("%%", "")
        val args = ArrayList<Any?>()
        var next = 0
        for (m in FORMAT.findAll(plain)) {
            val index = m.groupValues[1].toIntOrNull()?.minus(1) ?: next++
            if (index !in 0..99) return false
            while (args.size <= index) args += "x"
            args[index] = when (m.groupValues[2][0].lowercaseChar()) {
                'd', 'x', 'o' -> 1
                'f', 'e', 'g' -> 1.0
                'c' -> 'x'
                else -> "x"
            }
        }
        if (args.isEmpty() && "%%" !in from) return false
        return runCatching { String.format(java.util.Locale.ROOT, text, *args.toTypedArray()) }.isSuccess
    }
}
