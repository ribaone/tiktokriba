package app.riba.feature.theme

import android.content.Context
import app.riba.core.Diary

/**
 * TikTok's colours as the patcher found them (assets/riba/theme.txt): every
 * colour attribute of its themes with its light and dark colour, its plain
 * colour resources, the TUX token names, and what an added resource table
 * needs (package and type names, a free style id).
 */
internal class TikTokColors private constructor(
    val packageName: String,
    val typeNames: List<String>,
    val freeStyle: Int,
    /** The attribute that holds a theme's name: "TikTok Theme Light", "... Dark" or "... Const". */
    val nameAttr: Int,
    /** TUX token name to attribute. */
    val tokens: Map<String, Int>,
    /** Colour attributes of TikTok's themes, with their light and dark colours. */
    val attrs: List<Attr>,
    /** Colour resources with a plain colour, default and night. */
    val colors: List<Attr>,
    /** TUX's Compose palettes: the class that builds them and the palette class, or null. */
    val compose: Pair<String, String>?,
    /** The token each field of the Compose palette stands for: field name to token name. */
    val composeTokens: Map<String, String>,
    /** TUX's Compose button colours: class and method. */
    val composeButtons: List<Pair<String, String>>,
) {
    /** An attribute or colour resource with its colour in light and dark (or default and night); null where it has none. */
    class Attr(val id: Int, val light: Int?, val dark: Int?)

    /** Token names by attribute. */
    val tokenOf: Map<Int, String> by lazy { tokens.entries.associate { it.value to it.key } }

    companion object {
        const val FILE = "riba/theme.txt"

        fun load(context: Context): TikTokColors? = runCatching {
            var pkg = ""
            var types = emptyList<String>()
            var free = 0
            var name = 0
            val tokens = LinkedHashMap<String, Int>()
            val attrs = ArrayList<Attr>(2048)
            val colors = ArrayList<Attr>(1024)
            var compose: Pair<String, String>? = null
            val composeTokens = HashMap<String, String>()
            val composeButtons = ArrayList<Pair<String, String>>()
            fun color(s: String): Int? = if (s == "-") null else s.toLong(16).toInt()
            fun id(s: String) = s.removePrefix("0x").toLong(16).toInt()
            context.assets.open(FILE).bufferedReader().useLines { lines ->
                for (line in lines) {
                    if (line.isEmpty() || line[0] == '#') continue
                    val p = line.split(' ')
                    when (p[0]) {
                        "package" -> pkg = p[1]
                        "types" -> types = p.drop(1)
                        "free" -> free = id(p[1])
                        "name" -> name = id(p[1])
                        "token" -> tokens[p[1]] = id(p[2])
                        "a" -> attrs += Attr(id(p[1]), color(p[2]), color(p[3]))
                        "c" -> colors += Attr(id(p[1]), color(p[2]), color(p[3]))
                        "compose" -> compose = p[1] to p[2]
                        "cf" -> composeTokens[p[1]] = p[2]
                        "cbutton" -> composeButtons += p[1] to p[2]
                    }
                }
            }
            if (pkg.isEmpty() || types.isEmpty() || free == 0 || name == 0 || attrs.isEmpty()) null
            else TikTokColors(pkg, types, free, name, tokens, attrs, colors, compose, composeTokens, composeButtons)
        }.onFailure { Diary.w("theme", "could not read $FILE", it) }.getOrNull()
    }
}
