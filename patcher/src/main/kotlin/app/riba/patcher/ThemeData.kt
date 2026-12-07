package app.riba.patcher

import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference

/**
 * What the mod's theme engine needs to know about TikTok's colours, worked out
 * once at build time and written to assets/riba/theme.txt.
 *
 * TikTok colours its screens through theme attributes (TUX tokens such as
 * UIText1 or UIPageFlat1, older tokens, and the palettes behind them). Every
 * activity starts from a light theme (the manifest's), and dark mode is a dark
 * style applied on top of it. For each colour attribute this file holds its
 * final colour in the light theme and in light + dark, so the mod can work out
 * a replacement for each without asking TikTok. It also names the TUX tokens
 * (TikTok keeps a name to attribute table for them in code, found by its
 * strings), lists the plain colour resources, and the attribute holding the
 * theme's name ("TikTok Theme Light"/"Dark"), by which the mod tells a light
 * theme from a dark one at run time.
 *
 * Lines: `package <name>`, `types <name of type 1> <of type 2>...`, `free <style id>`,
 * `name <attr>`, `token <Name> <attr>`, `a <attr> <light> <dark>`,
 * `c <color res> <default> <night>`, `compose <builder class> <palette class>`,
 * `cf <palette field> <Token>`, `cbutton <class> <method>`; ids and colours in hex, `-` for none.
 *
 * The Compose palette's fields have obfuscated names, but its toString() still
 * says which token each one is ("Colors(BrandAiChatText=" + LIZ + ", ..."): the
 * `cf` lines come from there, so the mod can give Compose screens the same
 * Material roles as the rest. `cbutton` names TUX's Compose button colours
 * (static, (long, long, float, long, composer, int, int), reading both the
 * primary fill and the constant white from the palette): their label is white
 * on any fill, which the mod changes where the fill became a light primary.
 */
class ThemeData private constructor(private val table: Table, private val appTheme: Int) {
    /** One resource of TikTok's own package, as `aapt2 dump resources` prints it. */
    private class Res(val id: Int, val type: String, val name: String) {
        val values = LinkedHashMap<String, String>()
        val items = LinkedHashMap<Int, String>()
        var parent = 0
    }

    private class Table(val byId: Map<Int, Res>, val packageName: String, val types: Map<Int, String>) {
        val byName = HashMap<String, Int>().apply { byId.values.forEach { put("${it.type}/${it.name}", it.id) } }
    }

    /** Dark theme styles, by id: the mod picks the one TikTok's code uses most (see [scan]). */
    val darkStyles: Set<Int> by lazy { themesNamed("TikTok Theme Dark") }

    private val nameAttr: Int? by lazy {
        table.byId.values.asSequence().filter { it.type == "style" }
            .flatMap { s -> s.items.entries.asSequence() }
            .firstOrNull { it.value == "\"TikTok Theme Light\"" }?.key
    }

    private fun themesNamed(name: String): Set<Int> {
        val attr = nameAttr ?: return emptySet()
        return table.byId.values.filter { it.type == "style" && merged(it.id)[attr] == "\"$name\"" }.map { it.id }.toSet()
    }

    /** A style's items with those of its parents under them. */
    private fun merged(style: Int): Map<Int, String> {
        val chain = ArrayList<Res>()
        var id = style
        while (id != 0 && chain.size < 32) {
            val s = table.byId[id] ?: break
            chain += s
            id = s.parent
        }
        val items = HashMap<Int, String>()
        for (s in chain.asReversed()) items.putAll(s.items)
        return items
    }

    /** [value] followed through theme attributes and colour resources to a colour, or null. */
    private fun resolve(value: String, theme: Map<Int, String>, night: Boolean, depth: Int = 0): Int? {
        if (depth > 12) return null
        return when {
            value.startsWith("?attr/") -> table.byName["attr/" + value.substring(6)]?.let { theme[it] }?.let { resolve(it, theme, night, depth + 1) }
            value.startsWith("@color/") -> table.byName["color/" + value.substring(7)]?.let { table.byId[it] }?.let { c ->
                val v = (if (night) c.values["night"] else null) ?: c.values[""] ?: return null
                resolve(v, theme, night, depth + 1)
            }
            value.startsWith("#") -> parseColor(value)
            else -> null
        }
    }

    /** What the dex scan found: the TUX token table and how often code names each dark style. */
    class Scan(private val darkStyles: Set<Int>) {
        val tokens = LinkedHashMap<String, Int>()
        val darkUse = HashMap<Int, Int>()

        /** TUX's Compose palettes: the class building them, and the palette class (Compose colours as longs). */
        var compose: Pair<String, String>? = null

        /** Token names of palette fields, by class (Java name): field name to token, read from toString(). */
        val paletteTokens = HashMap<String, Map<String, String>>()

        /** Methods shaped like TUX's Compose button colours ("class method"), with the wide fields each reads ("Lclass;.field"). */
        val buttonColors = HashMap<String, Set<String>>()

        fun visit(cls: ClassDef) {
            for (m in cls.methods) {
                val insns = m.implementation?.instructions ?: continue
                if (compose == null && m.parameterTypes.isEmpty() && m.returnType.startsWith("L") &&
                    m.accessFlags and com.android.tools.smali.dexlib2.AccessFlags.STATIC.value != 0) {
                    var wide = 0
                    var grey = false
                    for (insn in insns) if (insn is com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction && insn !is NarrowLiteralInstruction) {
                        wide++
                        if (insn.wideLiteral == 0xFFF5F5F5L) grey = true
                    }
                    if (grey && wide > 200) compose = javaName(cls.type) to javaName(m.returnType)
                }
                if (m.name == "toString" && m.parameterTypes.isEmpty()) PaletteNames.read(cls, insns)?.let { paletteTokens[javaName(cls.type)] = it }
                if (m.accessFlags and com.android.tools.smali.dexlib2.AccessFlags.STATIC.value != 0 && m.returnType.startsWith("L") &&
                    m.parameterTypes.map { it.toString() }.let { p -> p.size == 7 && p.subList(0, 4) == listOf("J", "J", "F", "J") && p[4].startsWith("L") && p[5] == "I" && p[6] == "I" }) {
                    buttonColors["${javaName(cls.type)} ${m.name}"] = insns.filter { it.opcode == Opcode.IGET_WIDE }
                        .mapNotNull { ((it as ReferenceInstruction).reference as? com.android.tools.smali.dexlib2.iface.reference.FieldReference)?.let { f -> "${f.definingClass}.${f.name}" } }
                        .toSet()
                }
                var pending: String? = null
                var isTable = false
                val found = LinkedHashMap<String, Int>()
                for (insn in insns) {
                    if (insn is NarrowLiteralInstruction) {
                        val v = insn.narrowLiteral
                        if (v in darkStyles) darkUse.merge(v, 1, Int::plus)
                        // The table: `name.equals("UIText1") ? 0x7f06.... : null`, a string then its attribute.
                        if (pending != null && v ushr 24 == 0x7f) {
                            found[pending] = v
                            pending = null
                        }
                    } else if (insn.opcode == Opcode.CONST_STRING || insn.opcode == Opcode.CONST_STRING_JUMBO) {
                        val s = ((insn as ReferenceInstruction).reference as? StringReference)?.string
                        pending = s?.takeIf { it.isNotEmpty() && it[0].isUpperCase() && it.all(Char::isLetterOrDigit) }
                        if (s == "UIPageGrouped2Elevated") isTable = true
                    }
                }
                if (isTable && found.size > 50 && tokens.isEmpty()) tokens.putAll(found)
            }
        }
    }

    fun scan() = Scan(darkStyles)

    private object PaletteNames {
        private val label = Regex("([A-Z][A-Za-z0-9]*)=$")

        /**
         * A Kotlin data class's toString() of Compose colours: "Colors(Name=" then the
         * field, ", Name2=" then the next. Field name to token name, or null if this
         * is not one.
         */
        fun read(cls: ClassDef, insns: Iterable<com.android.tools.smali.dexlib2.iface.instruction.Instruction>): Map<String, String>? {
            val out = LinkedHashMap<String, String>()
            var pending: String? = null
            var first = true
            for (insn in insns) {
                if (insn.opcode == Opcode.CONST_STRING || insn.opcode == Opcode.CONST_STRING_JUMBO) {
                    val s = ((insn as ReferenceInstruction).reference as? StringReference)?.string ?: continue
                    if (first && !s.startsWith("Colors(")) return null
                    first = false
                    pending = label.find(s)?.groupValues?.get(1)
                } else if (insn.opcode == Opcode.IGET_WIDE) {
                    val f = (insn as ReferenceInstruction).reference as? com.android.tools.smali.dexlib2.iface.reference.FieldReference ?: continue
                    if (f.definingClass == cls.type) pending?.let { out[f.name] = it }
                    pending = null
                }
            }
            return out.takeIf { it.size > 50 }
        }
    }

    /** The text of assets/riba/theme.txt, or null when TikTok's themes were not understood. */
    fun write(scan: Scan): String? {
        val nameAttr = nameAttr ?: return null.also { Say.info("warning: no theme name attribute; themes will be off") }
        if (scan.tokens.isEmpty()) return null.also { Say.info("warning: no TUX token table; themes will be off") }
        val dark = scan.darkUse.maxByOrNull { it.value }?.key
            ?: darkStyles.maxByOrNull { merged(it).size }
            ?: return null.also { Say.info("warning: no dark theme; themes will be off") }
        val light = merged(appTheme)
        val both = HashMap(light).apply { putAll(merged(dark)) }
        val out = StringBuilder()
        out.appendLine("# Written by the TikTok Riba patcher: light theme 0x%08x, dark 0x%08x.".format(appTheme, dark))
        out.appendLine("package ${table.packageName}")
        // Type names by id, 1 up: an added resource table names its types the same way.
        out.appendLine("types " + (1..(table.types.keys.maxOrNull() ?: 0)).joinToString(" ") { table.types[it] ?: "t$it" })
        // The first style id TikTok does not use: the mod's own themes go there.
        val styleType = table.types.entries.firstOrNull { it.value == "style" }?.key ?: return null
        val lastStyle = table.byId.keys.filter { it ushr 16 == (0x7f00 or styleType) }.maxOrNull() ?: return null
        out.appendLine("free 0x%08x".format(lastStyle + 1))
        out.appendLine("name 0x%08x".format(nameAttr))
        for ((name, attr) in scan.tokens) out.appendLine("token $name 0x%08x".format(attr))
        var attrs = 0
        for (attr in (light.keys + both.keys).toSortedSet()) {
            if (table.byId[attr]?.type != "attr") continue
            val l = light[attr]?.let { resolve(it, light, false) }
            val d = both[attr]?.let { resolve(it, both, true) }
            if (l == null && d == null) continue
            out.appendLine("a %08x %s %s".format(attr, hex(l), hex(d)))
            attrs++
        }
        var colors = 0
        for (c in table.byId.values.sortedBy { it.id }) {
            if (c.type != "color") continue
            val def = c.values[""]?.takeIf { it.startsWith("#") }?.let(::parseColor)
            val night = c.values["night"]?.takeIf { it.startsWith("#") }?.let(::parseColor)
            if (def == null && night == null) continue
            out.appendLine("c %08x %s %s".format(c.id, hex(def), hex(night)))
            colors++
        }
        var named = 0
        scan.compose?.let { (builder, palette) ->
            out.appendLine("compose $builder $palette")
            val names = scan.paletteTokens[palette] ?: return@let
            names.forEach { (field, token) -> out.appendLine("cf $field $token"); named++ }
            val type = "L" + palette.replace('.', '/') + ";"
            val fill = names.entries.firstOrNull { it.value == "UIShapePrimary" }?.key ?: return@let
            val label = names.entries.firstOrNull { it.value == "UIImageOverlayWhite" }?.key ?: return@let
            scan.buttonColors.filterValues { "$type.$fill" in it && "$type.$label" in it }.keys.sorted().forEach { out.appendLine("cbutton $it") }
        }
        Say.info("themes: ${scan.tokens.size} tokens, $attrs colour attributes, $colors colours, $named Compose colours named; dark style 0x%08x".format(dark))
        return out.toString()
    }

    companion object {
        /** Reads TikTok's own package out of [dump] (`aapt2 dump resources`); [appTheme] is the manifest's. */
        fun read(dump: String, appTheme: Int): ThemeData {
            val byId = HashMap<Int, Res>()
            val types = HashMap<Int, String>()
            var packageName = ""
            val typeLine = Regex("""^  type (\w+) id=([0-9a-f]+)""")
            var inMain = false
            var cur: Res? = null
            var config = ""
            val header = Regex("""^\s+resource (0x[0-9a-f]+) (\w+)/(\S+)""")
            val style = Regex("""^\s+\((.*?)\) \(style\) size=\d+(?: parent=\S+ \((0x[0-9a-f]+)\))?""")
            val item = Regex("""^\s+\S+\((0x[0-9a-f]+)\)=(.*)$""")
            val value = Regex("""^\s+\((.*?)\) (.*)$""")
            for (line in dump.lineSequence()) {
                if (line.startsWith("Package ")) {
                    inMain = line.contains(" id=7f")
                    if (inMain) packageName = line.substringAfter("name=").substringBefore(' ')
                    cur = null
                    continue
                }
                if (!inMain) continue
                typeLine.find(line)?.let { m -> types[m.groupValues[2].toInt(16)] = m.groupValues[1] }
                header.find(line)?.let { m ->
                    cur = Res(Aapt2.parseRef(m.groupValues[1]), m.groupValues[2], m.groupValues[3]).also { byId[it.id] = it }
                    return@let
                } ?: run {
                    val r = cur ?: return@run
                    style.find(line)?.let { m ->
                        config = m.groupValues[1]
                        // Only the default configuration of a style; others (v26, land...) do not touch colours.
                        if (config.isEmpty()) r.parent = m.groupValues[2].takeIf { it.isNotEmpty() }?.let(Aapt2::parseRef) ?: 0
                        return@run
                    }
                    if (r.type == "style") {
                        if (config.isEmpty()) item.find(line)?.let { m -> r.items[Aapt2.parseRef(m.groupValues[1])] = m.groupValues[2] }
                        return@run
                    }
                    value.find(line)?.let { m -> r.values.putIfAbsent(m.groupValues[1], m.groupValues[2]) }
                }
            }
            return ThemeData(Table(byId, packageName, types), appTheme)
        }

        private fun parseColor(text: String): Int? {
            val h = text.removePrefix("#")
            val v = h.toLongOrNull(16) ?: return null
            return when (h.length) {
                8 -> v.toInt()
                6 -> (v or 0xFF000000).toInt()
                4 -> expand(h).toInt()
                3 -> (expand(h) or 0xFF000000).toInt()
                else -> null
            }
        }

        private fun expand(h: String) = h.map { "$it$it" }.joinToString("").toLong(16)

        private fun javaName(type: String) = type.removePrefix("L").removeSuffix(";").replace('/', '.')

        private fun hex(c: Int?) = c?.let { "%08x".format(it) } ?: "-"
    }
}
