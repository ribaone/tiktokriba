package app.riba.testtools

import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.net.URLDecoder
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

/**
 * Reading request and response bodies: what a body is (JSON, a form,
 * protobuf, text or bytes), shown readably, and the shape of a JSON answer
 * (its keys and their types, with lists folded into one element).
 */
object Bodies {
    const val FORM = "application/x-www-form-urlencoded"
    const val JSON = "application/json"

    enum class Kind(val label: String) { EMPTY("пусто"), JSON("JSON"), FORM("форма"), TEXT("текст"), PROTOBUF("protobuf"), BINARY("байты") }

    fun size(bytes: Long): String = when {
        bytes < 0 -> "? Б"
        bytes < 1024 -> "$bytes Б"
        bytes < 1024 * 1024 -> "%.1f КБ".format(bytes / 1024.0)
        else -> "%.1f МБ".format(bytes / 1024.0 / 1024.0)
    }

    /** The bytes as UTF-8 text, or null when they are not (or are mostly control characters). */
    fun textOrNull(bytes: ByteArray): String? {
        if (bytes.isEmpty()) return ""
        val text = try {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString()
        } catch (e: CharacterCodingException) {
            return null
        }
        val control = text.count { it < ' ' && it != '\n' && it != '\r' && it != '\t' }
        return if (control > text.length / 50) null else text
    }

    fun kind(bytes: ByteArray?, mime: String?): Kind {
        if (bytes == null || bytes.isEmpty()) return Kind.EMPTY
        val text = textOrNull(bytes)
        if (text != null) {
            val t = text.trimStart()
            if ((t.startsWith("{") || t.startsWith("[")) && parseJson(text) != null) return Kind.JSON
            if (mime?.startsWith(FORM) == true || Regex("^[\\w.%\\-\\[\\]]+=[^&]*(&[\\w.%\\-\\[\\]]+=[^&]*)*$").matches(t)) return Kind.FORM
            return Kind.TEXT
        }
        if (Proto.decode(bytes) != null) return Kind.PROTOBUF
        return Kind.BINARY
    }

    fun parseJson(text: String): Any? = runCatching { JSONTokener(text).nextValue().takeIf { it is JSONObject || it is JSONArray } }.getOrNull()

    /** The body for reading: JSON indented, a form one field a line, protobuf as fields, the rest as text or hex. */
    fun pretty(bytes: ByteArray?, mime: String?): String {
        bytes ?: return ""
        return when (kind(bytes, mime)) {
            Kind.EMPTY -> ""
            Kind.JSON -> json(parseJson(textOrNull(bytes)!!)!!)
            Kind.FORM -> form(textOrNull(bytes)!!).joinToString("\n") { "${it.first} = ${it.second}" }
            Kind.TEXT -> textOrNull(bytes)!!
            Kind.PROTOBUF -> Proto.decode(bytes)!!
            Kind.BINARY -> hex(bytes)
        }
    }

    fun form(text: String): List<Pair<String, String>> = text.split('&').filter { it.isNotEmpty() }.map {
        val i = it.indexOf('=')
        if (i < 0) decode(it) to "" else decode(it.substring(0, i)) to decode(it.substring(i + 1))
    }

    fun query(url: String): List<Pair<String, String>> = Uri.parse(url).encodedQuery?.let(::form).orEmpty()

    private fun decode(s: String) = runCatching { URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)

    fun hex(bytes: ByteArray, max: Int = 64 * 1024): String = buildString {
        val n = minOf(bytes.size, max)
        for (row in 0 until n step 16) {
            append("%06x  ".format(row))
            for (i in row until row + 16) append(if (i < n) "%02x ".format(bytes[i]) else "   ")
            append(' ')
            for (i in row until minOf(row + 16, n)) {
                val c = bytes[i].toInt() and 0xFF
                append(if (c in 32..126) c.toChar() else '.')
            }
            append('\n')
        }
        if (bytes.size > n) append("… ещё ${size((bytes.size - n).toLong())}")
    }

    /** JSON with two-space indents, without org.json's escaped slashes. */
    fun json(value: Any?, indent: String = ""): String = buildString { writeJson(this, value, indent) }

    private fun writeJson(out: StringBuilder, value: Any?, indent: String) {
        val inner = "$indent  "
        when (value) {
            is JSONObject -> {
                if (value.length() == 0) return run { out.append("{}") }
                out.append("{\n")
                val keys = value.keys().asSequence().toList()
                keys.forEachIndexed { i, k ->
                    out.append(inner).append(quote(k)).append(": ")
                    writeJson(out, value.opt(k), inner)
                    if (i < keys.size - 1) out.append(',')
                    out.append('\n')
                }
                out.append(indent).append('}')
            }
            is JSONArray -> {
                if (value.length() == 0) return run { out.append("[]") }
                out.append("[\n")
                for (i in 0 until value.length()) {
                    out.append(inner)
                    writeJson(out, value.opt(i), inner)
                    if (i < value.length() - 1) out.append(',')
                    out.append('\n')
                }
                out.append(indent).append(']')
            }
            is String -> out.append(quote(value))
            null, JSONObject.NULL -> out.append("null")
            else -> out.append(value.toString())
        }
    }

    fun quote(s: String): String = buildString {
        append('"')
        for (c in s) when (c) {
            '"' -> append("\\\"")
            '\\' -> append("\\\\")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> if (c < ' ') append("\\u%04x".format(c.code)) else append(c)
        }
        append('"')
    }

    /**
     * The shape of a JSON value: every key with its type, objects nested, a
     * list shown once with the keys of all its elements merged and its length.
     */
    fun schema(value: Any?): String = buildString { writeSchema(this, value, "") }

    private fun typeOf(v: Any?): String = when (v) {
        null, JSONObject.NULL -> "null"
        is String -> if (v.length > 18 && v.all { it.isDigit() }) "string (id)" else "string"
        is Boolean -> "bool"
        is Int, is Long -> "int"
        is Number -> "number"
        is JSONObject -> "object"
        is JSONArray -> "list"
        else -> v.javaClass.simpleName
    }

    private fun writeSchema(out: StringBuilder, value: Any?, indent: String) {
        when (value) {
            is JSONObject -> for (k in value.keys()) {
                val v = value.opt(k)
                out.append(indent).append(k).append(": ")
                describe(out, v, indent)
            }
            is JSONArray -> describe(out, value, indent)
            else -> out.append(indent).append(typeOf(value)).append('\n')
        }
    }

    private fun describe(out: StringBuilder, v: Any?, indent: String) {
        when (v) {
            is JSONObject -> {
                out.append("{").append(v.length()).append(" ключ.}\n")
                writeSchema(out, v, "$indent  ")
            }
            is JSONArray -> {
                val items = (0 until v.length()).map { v.opt(it) }
                val objects = items.filterIsInstance<JSONObject>()
                if (objects.isNotEmpty()) {
                    out.append("[ ").append(items.size).append(" × object ]\n")
                    writeSchema(out, merge(objects), "$indent  ")
                } else {
                    val types = items.map(::typeOf).distinct().joinToString(" | ").ifEmpty { "пусто" }
                    out.append("[ ").append(items.size).append(" × ").append(types).append(" ]\n")
                }
            }
            else -> {
                out.append(typeOf(v))
                if (v is String && v.isNotEmpty()) out.append("  «").append(v.take(40).replace('\n', ' ')).append(if (v.length > 40) "…»" else "»")
                else if (v is Number || v is Boolean) out.append("  ").append(v)
                out.append('\n')
            }
        }
    }

    /** One object with every key the elements of a list have, the first non-null value of each. */
    private fun merge(objects: List<JSONObject>): JSONObject {
        val merged = JSONObject()
        for (o in objects) for (k in o.keys()) {
            val v = o.opt(k)
            val had = merged.opt(k)
            when {
                had == null || had == JSONObject.NULL -> merged.put(k, v)
                had is JSONObject && v is JSONObject -> merged.put(k, merge(listOf(had, v)))
            }
        }
        return merged
    }

    /** A shell command that repeats the request with curl, every header given (the signature too, while it is fresh). */
    fun curl(method: String, url: String, headers: List<Pair<String, String>>, body: ByteArray?): String = buildString {
        append("curl")
        if (method != "GET") append(" -X ").append(method)
        append(" '").append(url.replace("'", "'\\''")).append('\'')
        for ((k, v) in headers) append(" \\\n  -H '").append("$k: $v".replace("'", "'\\''")).append('\'')
        if (body != null && body.isNotEmpty()) {
            val text = textOrNull(body)
            if (text != null) append(" \\\n  --data-raw '").append(text.replace("'", "'\\''")).append('\'')
            else append(" \\\n  --data-binary @body.bin  # двоичное тело, ${size(body.size.toLong())}")
        }
        append(" \\\n  --compressed")
    }
}

/**
 * Protobuf without its schema: field numbers and wire types, nested messages
 * guessed (a length-delimited field that parses wholly as a message), strings
 * shown when they are text.
 */
object Proto {
    fun decode(bytes: ByteArray): String? {
        if (bytes.isEmpty()) return null
        val out = StringBuilder()
        return if (message(bytes, 0, bytes.size, "", out, 0)) out.toString() else null
    }

    private class Reader(val b: ByteArray, var pos: Int, val end: Int) {
        fun varint(): Long? {
            var result = 0L
            var shift = 0
            while (pos < end && shift < 64) {
                val c = b[pos++].toInt() and 0xFF
                result = result or ((c and 0x7F).toLong() shl shift)
                if (c and 0x80 == 0) return result
                shift += 7
            }
            return null
        }
    }

    private fun message(b: ByteArray, from: Int, to: Int, indent: String, out: StringBuilder, depth: Int): Boolean {
        if (depth > 24) return false
        val r = Reader(b, from, to)
        val start = out.length
        var fields = 0
        while (r.pos < to) {
            val key = r.varint() ?: return fail(out, start)
            val field = (key ushr 3).toInt()
            val wire = (key and 7).toInt()
            if (field <= 0 || field > 536_870_911) return fail(out, start)
            out.append(indent).append(field).append(": ")
            when (wire) {
                0 -> {
                    val v = r.varint() ?: return fail(out, start)
                    out.append(v)
                    if (v < 0 || v > Int.MAX_VALUE) out.append("  (zigzag ").append((v ushr 1) xor -(v and 1)).append(')')
                    out.append('\n')
                }
                1 -> {
                    if (r.pos + 8 > to) return fail(out, start)
                    var v = 0L
                    for (i in 7 downTo 0) v = (v shl 8) or (b[r.pos + i].toLong() and 0xFF)
                    r.pos += 8
                    out.append("0x%016x  (double %s)\n".format(v, java.lang.Double.longBitsToDouble(v)))
                }
                2 -> {
                    val len = r.varint()?.toInt() ?: return fail(out, start)
                    if (len < 0 || r.pos + len > to) return fail(out, start)
                    val s = r.pos
                    r.pos += len
                    val slice = b.copyOfRange(s, s + len)
                    val text = Bodies.textOrNull(slice)
                    val nested = StringBuilder()
                    when {
                        len == 0 -> out.append("\"\"\n")
                        text != null && text.isNotBlank() && text.all { it >= ' ' || it == '\n' || it == '\t' } -> out.append(Bodies.quote(text)).append('\n')
                        message(b, s, s + len, "$indent  ", nested, depth + 1) -> out.append("{\n").append(nested).append(indent).append("}\n")
                        else -> out.append("bytes[").append(len).append("] ").append(slice.take(32).joinToString("") { "%02x".format(it) }).append(if (len > 32) "…" else "").append('\n')
                    }
                }
                5 -> {
                    if (r.pos + 4 > to) return fail(out, start)
                    var v = 0
                    for (i in 3 downTo 0) v = (v shl 8) or (b[r.pos + i].toInt() and 0xFF)
                    r.pos += 4
                    out.append("0x%08x  (float %s)\n".format(v, java.lang.Float.intBitsToFloat(v)))
                }
                else -> return fail(out, start)
            }
            fields++
        }
        return fields > 0
    }

    private fun fail(out: StringBuilder, start: Int): Boolean {
        out.setLength(start)
        return false
    }

    /**
     * The same decoding as a tree for the tree view: an object keyed by field
     * number, a field seen more than once becomes an array. Varints are
     * numbers, text is a string, other bytes "bytes[n] hex…".
     */
    fun tree(bytes: ByteArray): org.json.JSONObject? = if (bytes.isEmpty()) null else parse(bytes, 0, bytes.size, 0)

    private fun parse(b: ByteArray, from: Int, to: Int, depth: Int): org.json.JSONObject? {
        if (depth > 24) return null
        val r = Reader(b, from, to)
        val obj = org.json.JSONObject()
        var fields = 0
        while (r.pos < to) {
            val key = r.varint() ?: return null
            val field = (key ushr 3).toInt()
            val wire = (key and 7).toInt()
            if (field <= 0 || field > 536_870_911) return null
            val value: Any = when (wire) {
                0 -> r.varint() ?: return null
                1 -> {
                    if (r.pos + 8 > to) return null
                    var v = 0L
                    for (i in 7 downTo 0) v = (v shl 8) or (b[r.pos + i].toLong() and 0xFF)
                    r.pos += 8
                    "0x%016x (double %s)".format(v, java.lang.Double.longBitsToDouble(v))
                }
                2 -> {
                    val len = r.varint()?.toInt() ?: return null
                    if (len < 0 || r.pos + len > to) return null
                    val s = r.pos
                    r.pos += len
                    val slice = b.copyOfRange(s, s + len)
                    val text = Bodies.textOrNull(slice)
                    when {
                        len == 0 -> ""
                        text != null && text.isNotBlank() && text.all { it >= ' ' || it == '\n' || it == '\t' } -> text
                        else -> parse(b, s, s + len, depth + 1)
                            ?: ("bytes[$len] " + slice.take(32).joinToString("") { "%02x".format(it) } + if (len > 32) "…" else "")
                    }
                }
                5 -> {
                    if (r.pos + 4 > to) return null
                    var v = 0
                    for (i in 3 downTo 0) v = (v shl 8) or (b[r.pos + i].toInt() and 0xFF)
                    r.pos += 4
                    "0x%08x (float %s)".format(v, java.lang.Float.intBitsToFloat(v))
                }
                else -> return null
            }
            val name = field.toString()
            when (val had = obj.opt(name)) {
                null -> obj.put(name, value)
                is org.json.JSONArray -> had.put(value)
                else -> obj.put(name, org.json.JSONArray().put(had).put(value))
            }
            fields++
        }
        return if (fields > 0) obj else null
    }

    /** JSON or protobuf as a tree, when the body is one of them. */
    /**
     * A protobuf message as an editable tree that encodes back to the same
     * bytes: keys are field numbers, varints are numbers, text is a string,
     * nested messages are objects, repeats are arrays; other bytes are
     * "hex:…", fixed fields "f64:…" / "f32:…" (hex).
     */
    fun editable(bytes: ByteArray): org.json.JSONObject? = if (bytes.isEmpty()) org.json.JSONObject() else exact(bytes, 0, bytes.size, 0)

    private fun exact(b: ByteArray, from: Int, to: Int, depth: Int): org.json.JSONObject? {
        if (depth > 24) return null
        val r = Reader(b, from, to)
        val obj = org.json.JSONObject()
        while (r.pos < to) {
            val key = r.varint() ?: return null
            val field = (key ushr 3).toInt()
            if (field <= 0 || field > 536_870_911) return null
            val value: Any = when ((key and 7).toInt()) {
                0 -> r.varint() ?: return null
                1 -> { if (r.pos + 8 > to) return null; "f64:" + hex(b, r.pos, 8).also { r.pos += 8 } }
                5 -> { if (r.pos + 4 > to) return null; "f32:" + hex(b, r.pos, 4).also { r.pos += 4 } }
                2 -> {
                    val len = r.varint()?.toInt() ?: return null
                    if (len < 0 || r.pos + len > to) return null
                    val s = r.pos
                    r.pos += len
                    val slice = b.copyOfRange(s, s + len)
                    val text = Bodies.textOrNull(slice)
                    when {
                        len == 0 -> ""
                        text != null && text.isNotBlank() && text.all { it >= ' ' || it == '\n' || it == '\t' } &&
                            !text.startsWith("hex:") && !text.startsWith("f64:") && !text.startsWith("f32:") &&
                            text.toByteArray().contentEquals(slice) -> text
                        else -> exact(b, s, s + len, depth + 1)?.takeIf { it.length() > 0 && encode(it).contentEquals(slice) }
                            ?: ("hex:" + hex(slice, 0, slice.size))
                    }
                }
                else -> return null
            }
            val name = field.toString()
            when (val had = obj.opt(name)) {
                null -> obj.put(name, value)
                is org.json.JSONArray -> had.put(value)
                else -> obj.put(name, org.json.JSONArray().put(had).put(value))
            }
        }
        return obj
    }

    private fun hex(b: ByteArray, from: Int, n: Int) = (0 until n).joinToString("") { "%02x".format(b[from + it]) }

    /** The bytes of an [editable] tree. */
    fun encode(tree: org.json.JSONObject): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        fun varint(v: Long) {
            var x = v
            while (x and 0x7FL.inv() != 0L) { out.write(((x and 0x7F) or 0x80).toInt()); x = x ushr 7 }
            out.write(x.toInt())
        }
        fun one(field: Int, v: Any) {
            when {
                v is Number -> { varint((field.toLong() shl 3) or 0); varint(v.toLong()) }
                v is Boolean -> { varint((field.toLong() shl 3) or 0); varint(if (v) 1 else 0) }
                v is org.json.JSONObject -> encode(v).let { varint((field.toLong() shl 3) or 2); varint(it.size.toLong()); out.write(it) }
                v is String && v.startsWith("f64:") -> { varint((field.toLong() shl 3) or 1); out.write(unhex(v.substring(4), 8)) }
                v is String && v.startsWith("f32:") -> { varint((field.toLong() shl 3) or 5); out.write(unhex(v.substring(4), 4)) }
                else -> {
                    val bytes = (v as? String)?.let {
                        if (it.startsWith("hex:")) unhex(it.substring(4), (it.length - 4) / 2) else it.toByteArray()
                    } ?: v.toString().toByteArray()
                    varint((field.toLong() shl 3) or 2); varint(bytes.size.toLong()); out.write(bytes)
                }
            }
        }
        for (k in tree.keys()) {
            val field = k.toIntOrNull() ?: continue
            when (val v = tree.get(k)) {
                is org.json.JSONArray -> for (i in 0 until v.length()) one(field, v.get(i))
                org.json.JSONObject.NULL -> {}
                else -> one(field, v)
            }
        }
        return out.toByteArray()
    }

    private fun unhex(s: String, n: Int) = ByteArray(n) { i -> s.substring(i * 2, i * 2 + 2).toInt(16).toByte() }

    fun treeOf(bytes: ByteArray?, mime: String?): Any? {
        if (bytes == null || bytes.isEmpty()) return null
        return when (Bodies.kind(bytes, mime)) {
            Bodies.Kind.JSON -> Bodies.textOrNull(bytes)?.let(Bodies::parseJson)
            Bodies.Kind.PROTOBUF -> tree(bytes)
            else -> null
        }
    }
}
