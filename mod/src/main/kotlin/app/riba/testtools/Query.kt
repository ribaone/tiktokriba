package app.riba.testtools

/**
 * A search typed in the monitor or realtime: words that must all be found,
 * "-word" that must not, and "name:value" that looks in one field only
 * (host:, method:, status:4xx, body:, service:…). Quotes keep spaces in a word.
 */
class Query private constructor(private val terms: List<Term>) {
    private class Term(val field: String?, val value: String, val not: Boolean)

    val isEmpty get() = terms.isEmpty()

    /** Whether a term looks in [field] (to compute costly fields only when asked). */
    fun asks(field: String) = terms.any { it.field == field }

    /**
     * [fields]: a row's fields by name; a word without a name is looked for in
     * [all]. A field the row lacks never matches.
     */
    fun matches(all: String, fields: (String) -> String?): Boolean = terms.all { t ->
        val where = if (t.field == null) all else fields(t.field)
        val hit = where != null && hit(t.field, t.value, where)
        hit != t.not
    }

    private fun hit(field: String?, value: String, where: String): Boolean {
        // status:4xx, status:200
        if (field == "status" && value.length == 3 && value.endsWith("xx")) return where.startsWith(value[0])
        if (field == "status" || field == "service" || field == "method" && value.all(Char::isDigit)) return where.equals(value, true)
        return where.contains(value, ignoreCase = true)
    }

    companion object {
        private val ALIASES = mapOf("h" to "host", "m" to "method", "s" to "status", "svc" to "service", "b" to "body", "p" to "path")
        /** Field names understood; any other "x:y" is a plain word (a URL, a time). */
        private val FIELDS = setOf("host", "method", "status", "body", "path", "url", "service", "type", "conn", "model", "header")

        fun parse(text: String): Query {
            val words = mutableListOf<String>()
            val cur = StringBuilder()
            var quoted = false
            for (c in text) when {
                c == '"' -> quoted = !quoted
                c.isWhitespace() && !quoted -> { if (cur.isNotEmpty()) words += cur.toString(); cur.clear() }
                else -> cur.append(c)
            }
            if (cur.isNotEmpty()) words += cur.toString()
            return Query(words.mapNotNull { w ->
                val not = w.startsWith("-") && w.length > 1
                val body = if (not) w.substring(1) else w
                val colon = body.indexOf(':')
                val name = if (colon in 1 until body.length - 1) body.substring(0, colon).lowercase() else null
                val field = name?.let { ALIASES[it] ?: it }?.takeIf { it in FIELDS }
                val value = if (field != null) body.substring(colon + 1) else body
                if (value.isEmpty()) null else Term(field, value, not)
            })
        }
    }
}
