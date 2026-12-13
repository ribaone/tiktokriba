package app.riba.testtools

import app.riba.core.Diary
import app.riba.Riba
import org.json.JSONArray
import org.json.JSONObject

/**
 * TikTok's protobuf models (assets/riba/protos.json, from the patcher's
 * ProtoCatalog): a packet's bytes are matched against them by structure, then
 * read with the model's real field names, nested models and enum names.
 */
object Protos {
    class Field(val tag: Int, val name: String, val kind: String, val type: String?)
    class Model(val name: String, val fields: Map<Int, Field>, real: String? = null) {
        /** The message's own name (Wire's toString keeps it where the class was renamed). */
        val short = real ?: name.substringAfterLast('.')
    }

    @Volatile private var models: Map<String, Model>? = null
    @Volatile var problem: String? = null
        private set

    fun all(): Map<String, Model> {
        models?.let { return it }
        synchronized(this) {
            models?.let { return it }
            val loaded = runCatching {
                parse(Riba.env.base.assets.open("riba/protos.json").use { it.readBytes().toString(Charsets.UTF_8) })
            }.getOrElse {
                problem = "Нет каталога моделей (assets/riba/protos.json): $it"
                Diary.e("testtools", "protos", it)
                emptyMap()
            }
            models = loaded
            return loaded
        }
    }

    /** Tests: a catalog from text. */
    fun use(text: String) { models = parse(text) }

    private fun parse(text: String): Map<String, Model> {
                val o = JSONObject(text)
                val map = HashMap<String, Model>(o.length() * 2)
                o.optString("@imcmd").takeIf { it.isNotEmpty() }?.let { imCmdClass = it }
                val real = o.optJSONObject("@names")
                for (name in o.keys()) {
                    val a = o.optJSONArray(name) ?: continue
                    val fields = HashMap<Int, Field>()
                    for (i in 0 until a.length()) {
                        val f = a.getJSONArray(i)
                        fields[f.getInt(0)] = Field(f.getInt(0), f.getString(1), f.getString(2), f.optString(3).takeIf { it.isNotEmpty() })
                    }
                    map[name] = Model(name, fields, real?.optString(name)?.takeIf { it.isNotEmpty() })
                }
                return map
    }

    // ---- reading the wire ----

    private class Raw(val tag: Int, val wire: Int, val value: Long, val from: Int, val to: Int)

    private fun read(b: ByteArray, from: Int = 0, to: Int = b.size): List<Raw>? {
        val out = ArrayList<Raw>()
        var p = from
        fun varint(): Long? {
            var r = 0L; var s = 0
            while (p < to && s < 64) {
                val c = b[p++].toInt() and 0xFF
                r = r or ((c and 0x7F).toLong() shl s)
                if (c and 0x80 == 0) return r
                s += 7
            }
            return null
        }
        while (p < to) {
            val key = varint() ?: return null
            val tag = (key ushr 3).toInt()
            val wire = (key and 7).toInt()
            if (tag <= 0 || tag > 536_870_911) return null
            when (wire) {
                0 -> out += Raw(tag, 0, varint() ?: return null, 0, 0)
                1 -> { if (p + 8 > to) return null; var v = 0L; for (i in 7 downTo 0) v = (v shl 8) or (b[p + i].toLong() and 0xFF); p += 8; out += Raw(tag, 1, v, 0, 0) }
                5 -> { if (p + 4 > to) return null; var v = 0L; for (i in 3 downTo 0) v = (v shl 8) or (b[p + i].toLong() and 0xFF); p += 4; out += Raw(tag, 5, v, 0, 0) }
                2 -> { val len = varint()?.toInt() ?: return null; if (len < 0 || p + len > to) return null; out += Raw(tag, 2, 0, p, p + len); p += len }
                else -> return null
            }
        }
        return out
    }

    private fun fits(kind: String, wire: Int): Boolean {
        val k = kind.removePrefix("r")
        val repeated = kind.startsWith("r")
        return when (k) {
            "n", "e" -> wire == 0 || wire == 1 || wire == 5 || (repeated && wire == 2)
            "f" -> wire == 5 || (repeated && wire == 2)
            "d" -> wire == 1 || (repeated && wire == 2)
            "s", "b", "m", "map", "ap" -> wire == 2
            else -> true
        }
    }

    /** How well [b] reads as [model]: fields matched (nested ones count too), or null when it cannot be one. */
    private fun score(b: ByteArray, from: Int, to: Int, model: Model, depth: Int): Int? {
        val raws = read(b, from, to) ?: return null
        if (raws.isEmpty()) return 0
        var total = 0
        var unknown = 0
        for (r in raws) {
            val f = model.fields[r.tag]
            if (f == null) { unknown++; continue }
            if (!fits(f.kind, r.wire)) return null
            total += 2
            if (r.wire == 2 && f.kind.removePrefix("r") == "m" && f.type != null && depth < 4) {
                val nested = all()[f.type] ?: continue
                total += score(b, r.from, r.to, nested, depth + 1) ?: return null
            }
            if (r.wire == 2 && f.kind.removePrefix("r") == "s" && Bodies.textOrNull(b.copyOfRange(r.from, r.to)) == null) return null
        }
        // A field the model does not have: newer server, or the wrong model.
        if (unknown * 2 > raws.size) return null
        return total - unknown * 3
    }

    /** Models that [b] can be, best first (at most [n]). */
    fun match(b: ByteArray, n: Int = 6): List<Pair<Model, Int>> {
        if (b.isEmpty()) return emptyList()
        val top = read(b) ?: return emptyList()
        val tags = top.map { it.tag }.toSet()
        return all().values.asSequence()
            .filter { m -> tags.count { it in m.fields } * 2 >= tags.size }
            .mapNotNull { m -> score(b, 0, b.size, m, 0)?.takeIf { it > 0 }?.let { m to it } }
            .sortedWith(compareByDescending<Pair<Model, Int>> { it.second }.thenBy { it.first.fields.size })
            .take(n)
            .toList()
    }

    // ---- naming ----

    private val enumNames = HashMap<String, Map<Long, String>?>()

    /** An enum's values by number, read from its class (Wire enums have getValue()). */
    fun enumOf(cls: String): Map<Long, String>? = synchronized(enumNames) {
        enumNames.getOrPut(cls) {
            runCatching {
                val c = Class.forName(cls, false, Riba.env.classLoader)
                val get = c.getMethod("getValue")
                c.enumConstants?.associate { (get.invoke(it) as Number).toLong() to (it as Enum<*>).name }
            }.getOrNull()
        }
    }

    /** IM's command enum (the Wire enum holding SEND_MESSAGE), for the plain-number "cmd" fields. */
    @Volatile private var imCmd: Map<Long, String>? = null
    private var imCmdLooked = false

    @Volatile private var imCmdClass: String? = null

    /** IM's commands by number (the patcher found their enum). */
    fun imCommands(): Map<Long, String>? {
        if (imCmdLooked) return imCmd
        all()
        imCmdLooked = true
        imCmd = imCmdClass?.let(::enumOf)
        return imCmd
    }

    private fun utf8(b: ByteArray, from: Int, to: Int) = String(b, from, to - from, Charsets.UTF_8)

    /**
     * [b] read as [model]: real field names, nested models, enums by name,
     * times readable; a field the model lacks is "#tag".
     */
    fun named(b: ByteArray, model: Model, from: Int = 0, to: Int = b.size, depth: Int = 0): JSONObject {
        val out = JSONObject()
        val raws = read(b, from, to) ?: return out
        for (r in raws) {
            val f = model.fields[r.tag]
            val key = f?.name ?: "#${r.tag}"
            val v: Any = if (f == null) unnamed(b, r, depth) else value(b, r, f, depth)
            val kind = f?.kind
            if (kind != null && (kind.startsWith("r") || kind == "map")) {
                val arr = out.optJSONArray(key) ?: JSONArray().also { out.put(key, it) }
                if (v is JSONArray && kind != "map" && r.wire == 2 && kind.removePrefix("r") in setOf("n", "e", "f", "d")) {
                    for (i in 0 until v.length()) arr.put(v.get(i))
                } else arr.put(v)
            } else {
                when (val had = out.opt(key)) {
                    null -> out.put(key, v)
                    is JSONArray -> had.put(v)
                    else -> out.put(key, JSONArray().put(had).put(v))
                }
            }
        }
        if (model.fields.values.any { it.name == "cmd" } && out.opt("cmd") is Long) {
            imCommands()?.get(out.getLong("cmd"))?.let { out.put("cmd", "$it (${out.getLong("cmd")})") }
        }
        return out
    }

    private fun value(b: ByteArray, r: Raw, f: Field, depth: Int): Any {
        val k = f.kind.removePrefix("r")
        if (r.wire == 2 && k in setOf("n", "e")) {
            // Packed numbers.
            val arr = JSONArray()
            var p = r.from
            while (p < r.to) {
                var v = 0L; var s = 0
                while (p < r.to) { val c = b[p++].toInt() and 0xFF; v = v or ((c and 0x7F).toLong() shl s); if (c and 0x80 == 0) break; s += 7 }
                arr.put(if (k == "e") enumName(f, v) else v)
            }
            return arr
        }
        return when (k) {
            "n" -> when (r.wire) {
                0 -> time(f.name, r.value)
                5 -> r.value.toInt().toLong()
                else -> r.value
            }
            "e" -> enumName(f, r.value)
            "f" -> java.lang.Float.intBitsToFloat(r.value.toInt()).toDouble()
            "d" -> java.lang.Double.longBitsToDouble(r.value)
            "s" -> utf8(b, r.from, r.to)
            "m" -> all()[f.type]?.takeIf { depth < 24 }?.let { named(b, it, r.from, r.to, depth + 1) } ?: unnamed(b, r, depth)
            "map" -> entry(b, r, depth)
            else -> unnamed(b, r, depth)
        }
    }

    private fun enumName(f: Field, v: Long): Any = f.type?.let(::enumOf)?.get(v)?.let { "$it ($v)" } ?: v

    /** Numbers that are times (by name and size) shown with the date. */
    private fun time(name: String, v: Long): Any {
        val n = name.lowercase()
        if (!(n.contains("time") || n == "ts" || n.endsWith("_ts") || n.contains("stamp") || n.endsWith("_at"))) return v
        val ms = when (v) {
            in 1_000_000_000L..9_999_999_999L -> v * 1000
            in 1_000_000_000_000L..9_999_999_999_999L -> v
            in 1_000_000_000_000_000L..9_999_999_999_999_999L -> v / 1000
            else -> return v
        }
        return "$v · " + java.text.SimpleDateFormat("dd.MM.yy HH:mm:ss", java.util.Locale.US).format(java.util.Date(ms))
    }

    private fun entry(b: ByteArray, r: Raw, depth: Int): Any {
        val raws = read(b, r.from, r.to) ?: return hexOrText(b, r.from, r.to)
        val key = raws.firstOrNull { it.tag == 1 }?.let { if (it.wire == 2) utf8(b, it.from, it.to) else it.value.toString() } ?: "?"
        val v = raws.firstOrNull { it.tag == 2 }?.let { unnamed(b, it, depth) } ?: ""
        return JSONObject().put(key, v)
    }

    private fun unnamed(b: ByteArray, r: Raw, depth: Int): Any = when (r.wire) {
        0 -> r.value
        2 -> {
            val slice = b.copyOfRange(r.from, r.to)
            Bodies.textOrNull(slice)?.takeIf { t -> t.isNotEmpty() && t.all { it >= ' ' || it == '\n' || it == '\t' } }
                ?: (if (depth < 24) Proto.tree(slice) else null)
                ?: hexOrText(b, r.from, r.to)
        }
        else -> r.value
    }

    private fun hexOrText(b: ByteArray, from: Int, to: Int): String =
        "hex:" + (from until minOf(to, from + 256)).joinToString("") { "%02x".format(b[it]) } + if (to - from > 256) "…" else ""
}
