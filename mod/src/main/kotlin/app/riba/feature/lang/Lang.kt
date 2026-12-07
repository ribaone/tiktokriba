package app.riba.feature.lang

import org.json.JSONArray
import org.json.JSONObject

/** A rewritten text: what it was in the base language, what it became. */
class Change(val from: String, val to: String)

/**
 * A "language": TikTok's texts as someone rewrote them, kept as the changes
 * over a base language. [id] names the draft on this phone, [remote] the
 * language in the catalog ([version] of it), if it is there.
 */
class Lang(
    val id: String,
    var name: String,
    var description: String,
    var base: String,
    var tiktokVersion: String,
    val strings: MutableMap<String, Change>,
    var remote: String? = null,
    var version: Int = 0,
    /** The cover's colour, see LangCover. */
    var cover: Int = 0,
) {
    fun json(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("description", description).put("base", base)
        .put("tiktokVersion", tiktokVersion).put("strings", stringsJson(strings))
        .putOpt("remote", remote).put("version", version).put("cover", cover)

    /** What the server takes: POST and PUT /v1/languages. */
    fun upload(): JSONObject = JSONObject()
        .put("name", name.trim()).put("description", description.trim()).put("base", base)
        .put("tiktokVersion", tiktokVersion).put("strings", stringsJson(strings))
        .put("cover", cover).put("samples", JSONArray(samples(strings)))

    companion object {
        /** Keys of the changes that show best on a cover: short ones, from the text with the most places ("Follow", "Likes"). */
        fun samples(strings: Map<String, Change>): List<String> = strings.entries
            .filter { (key, c) -> key.startsWith("s:") && c.to.isNotBlank() && c.from.length in 2..24 && c.to.length <= 24 && Inserts.of(c.from).isEmpty() && '\n' !in c.to }
            .groupBy { it.value.from }.values.sortedByDescending { it.size }.take(5).map { it[0].key }

        fun stringsJson(strings: Map<String, Change>) = JSONObject().apply {
            for ((key, change) in strings) put(key, JSONObject().put("from", change.from).put("to", change.to))
        }

        fun strings(json: JSONObject?): MutableMap<String, Change> {
            val map = LinkedHashMap<String, Change>()
            json ?: return map
            for (key in json.keys()) {
                val change = json.optJSONObject(key) ?: continue
                map[key] = Change(change.optString("from"), change.optString("to"))
            }
            return map
        }

        fun parse(json: JSONObject) = Lang(
            json.getString("id"), json.optString("name"), json.optString("description"), json.optString("base", NxTexts.RUSSIAN),
            json.optString("tiktokVersion"), strings(json.optJSONObject("strings")),
            json.optString("remote").takeIf { it.isNotEmpty() }, json.optInt("version"), json.optInt("cover"),
        )

        /**
         * [strings] with the keys this TikTok has them under: a text keeps its
         * key while the base text there is the same; after an update moved it,
         * it is found again by that text. Ones that are gone, or that would
         * break TikTok (see [Inserts]), are left out.
         */
        fun resolve(strings: Map<String, Change>, texts: NxTexts): Map<String, Change> {
            val found = LinkedHashMap<String, Change>()
            val moved = ArrayList<Pair<String, Change>>()
            for ((key, change) in strings) {
                if (!Inserts.fit(change.from, change.to)) continue
                if (texts.text(key) == change.from) found[key] = change else moved += key to change
            }
            if (moved.isEmpty()) return found
            val byText = HashMap<String, MutableList<String>>()
            for ((key, text) in texts.all) byText.getOrPut(kind(key) + text) { ArrayList(1) } += key
            for ((key, change) in moved) for (now in byText[kind(key) + change.from].orEmpty()) if (now !in found) found[now] = change
            return found
        }

        /** "s:" for a string, "few:" and so on for a form of a plural: what may stand in for what. */
        fun kind(key: String) = if (key.startsWith("s:")) "s:" else "${key.substringAfterLast(':')}:"
    }
}
