package app.riba.patcher

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * A compiled (binary) XML file, edited at the level the patcher needs and no
 * further: attribute string values can be pointed at new strings. Every chunk
 * except the string pool is written back byte for byte; new strings are
 * appended to the pool, so no existing index moves and nothing that shares a
 * string with an edited attribute (a class name equal to an authority, say)
 * changes with it.
 */
class Axml(bytes: ByteArray) {
    private val data = bytes.copyOf()
    private val strings = mutableListOf<String>()
    private var utf8 = false
    private var poolStart = 0
    private var poolEnd = 0
    private var poolFlags = 0
    private var resourceIds = IntArray(0)

    /** One attribute of one element, with a setter that rewrites it in place. */
    inner class Attribute(val element: String, val name: String, val resId: Int, private val offset: Int) {
        fun offsetIn(pos: Int, size: Int) = offset in pos until pos + size

        /** The attribute's string value, or null when it is not a string. */
        val value: String?
            get() {
                val type = data[offset + 15].toInt() and 0xFF
                val raw = int(offset + 8)
                return when {
                    type == TYPE_STRING -> strings[int(offset + 16)]
                    raw >= 0 -> strings[raw]
                    else -> null
                }
            }

        fun set(newValue: String) {
            val index = strings.size
            strings += newValue
            putInt(offset + 8, index)
            putShort(offset + 12, 8)
            data[offset + 14] = 0
            data[offset + 15] = TYPE_STRING.toByte()
            putInt(offset + 16, index)
        }

        /** Points a reference attribute (@id) at [id]. */
        fun setRef(id: Int) {
            putInt(offset + 8, -1)
            putShort(offset + 12, 8)
            data[offset + 14] = 0
            data[offset + 15] = TYPE_REFERENCE.toByte()
            putInt(offset + 16, id)
        }
    }

    /** Chunks to put in after the byte at a position, by addAliases. */
    private val inserts = sortedMapOf<Int, ByteArray>()

    class Alias(val name: String, val icon: Int, val enabled: Boolean)

    /**
     * Copies of the activity-alias named [template] (its intent filters
     * with it), one for each of [aliases], each with its own name, icon and
     * enabled state, put right after it. The template itself keeps its
     * name but stops being a launcher entry: its LAUNCHER category becomes
     * DEFAULT, so intents that name it still open it.
     */
    fun addAliases(template: String, aliases: List<Alias>) {
        var pos = short(2)
        var start = -1
        var depth = 0
        var end = -1
        while (pos < data.size) {
            val type = short(pos)
            val size = int(pos + 4)
            if (type == 0x0102) {
                if (start < 0 && strings[int(pos + 20)] == "activity-alias" &&
                    attributes.any { it.offsetIn(pos, size) && it.resId == NAME && it.value == template }
                ) start = pos
                if (start >= 0) depth++
            } else if (type == 0x0103 && start >= 0) {
                depth--
                if (depth == 0) {
                    end = pos + size
                    break
                }
            }
            pos += size
        }
        if (start < 0 || end < 0) throw PatchException("no activity-alias $template")
        fun nameIndex(name: String, id: Int) = strings.indices.firstOrNull { it < resourceIds.size && resourceIds[it] == id && strings[it] == name }
            ?: throw PatchException("the manifest has no attribute name $name")
        val icon = nameIndex("icon", ICON)
        val round = nameIndex("roundIcon", ROUND_ICON)
        val enabled = nameIndex("enabled", ENABLED)
        val startSize = int(start + 4)
        val attrStart = short(start + 16 + 8)
        val attrSize = short(start + 16 + 10)
        val attrCount = short(start + 16 + 12)
        val ns = int(start + 16 + attrStart) // the first attribute's namespace
        val rest = data.copyOfRange(start + startSize, end)
        val out = ByteArrayOutputStream()
        for (alias in aliases) {
            val attrs = mutableListOf<Pair<Int, ByteArray>>()
            for (i in 0 until attrCount) {
                val a = start + 16 + attrStart + i * attrSize
                val name = int(a + 4)
                val resId = if (name < resourceIds.size) resourceIds[name] else 0
                if (resId == ICON || resId == ROUND_ICON || resId == ENABLED) continue
                val bytes = data.copyOfRange(a, a + 20)
                if (resId == NAME) {
                    val index = strings.size
                    strings += alias.name
                    ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putInt(8, index).putShort(12, 8).put(14, 0)
                        .put(15, TYPE_STRING.toByte()).putInt(16, index)
                }
                attrs += resId to bytes
            }
            fun attr(name: Int, type: Int, value: Int) = ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(ns).putInt(name).putInt(-1).putShort(8).put(0).put(type.toByte()).putInt(value).array()
            attrs += ICON to attr(icon, TYPE_REFERENCE, alias.icon)
            attrs += ROUND_ICON to attr(round, TYPE_REFERENCE, alias.icon)
            attrs += ENABLED to attr(enabled, TYPE_BOOLEAN, if (alias.enabled) -1 else 0)
            attrs.sortWith { a, b -> Integer.compareUnsigned(a.first, b.first) }
            val head = ByteBuffer.allocate(16 + 20 + attrs.size * 20).order(ByteOrder.LITTLE_ENDIAN)
            head.put(data, start, 16 + 20)
            head.putInt(4, head.capacity())
            head.putShort(16 + 8, 20).putShort(16 + 10, 20).putShort(16 + 12, attrs.size.toShort())
            head.putShort(16 + 14, 0).putShort(16 + 16, 0).putShort(16 + 18, 0)
            head.position(16 + 20)
            attrs.forEach { head.put(it.second) }
            out.write(head.array())
            out.write(rest)
        }
        inserts[end] = out.toByteArray()
        // The template: no longer in the launcher.
        attributes.filter { it.element == "category" && it.resId == NAME && it.value == LAUNCHER && it.offsetIn(start, end - start) }
            .forEach { it.set("android.intent.category.DEFAULT") }
    }

    val attributes: List<Attribute>

    init {
        if (short(0) != 0x0003) throw PatchException("not a compiled xml file")
        val found = mutableListOf<Attribute>()
        var pos = short(2)
        while (pos < data.size) {
            val type = short(pos)
            val header = short(pos + 2)
            val size = int(pos + 4)
            when (type) {
                0x0001 -> readPool(pos)
                0x0180 -> resourceIds = IntArray((size - header) / 4) { int(pos + header + it * 4) }
                0x0102 -> {
                    val ext = pos + header
                    val element = strings[int(ext + 4)]
                    val attrStart = short(ext + 8)
                    val attrSize = short(ext + 10)
                    val count = short(ext + 12)
                    for (i in 0 until count) {
                        val a = ext + attrStart + i * attrSize
                        val nameIndex = int(a + 4)
                        val resId = if (nameIndex < resourceIds.size) resourceIds[nameIndex] else 0
                        found += Attribute(element, strings[nameIndex], resId, a)
                    }
                }
            }
            pos += size
        }
        attributes = found
    }

    private fun readPool(pos: Int) {
        poolStart = pos
        poolEnd = pos + int(pos + 4)
        val count = int(pos + 8)
        val styles = int(pos + 12)
        poolFlags = int(pos + 16)
        val stringsStart = int(pos + 20)
        if (styles != 0) throw PatchException("styled strings in a manifest are not supported")
        utf8 = poolFlags and UTF8_FLAG != 0
        val header = short(pos + 2)
        for (i in 0 until count) {
            val at = pos + stringsStart + int(pos + header + i * 4)
            strings += if (utf8) readUtf8(at) else readUtf16(at)
        }
    }

    fun toByteArray(): ByteArray {
        val pool = writePool()
        val out = ByteArrayOutputStream()
        out.write(data, 0, poolStart)
        out.write(pool)
        var from = poolEnd
        for ((at, bytes) in inserts) {
            out.write(data, from, at - from)
            out.write(bytes)
            from = at
        }
        out.write(data, from, data.size - from)
        val bytes = out.toByteArray()
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putInt(4, bytes.size)
        return bytes
    }

    private fun writePool(): ByteArray {
        val header = 28
        val body = ByteArrayOutputStream()
        val offsets = IntArray(strings.size)
        for ((i, s) in strings.withIndex()) {
            offsets[i] = body.size()
            body.write(if (utf8) encodeUtf8(s) else encodeUtf16(s))
        }
        while (body.size() % 4 != 0) body.write(0)
        val stringsStart = header + strings.size * 4
        val total = stringsStart + body.size()
        val buf = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)
        buf.putShort(0x0001).putShort(header.toShort()).putInt(total)
        buf.putInt(strings.size).putInt(0)
        buf.putInt(poolFlags and SORTED_FLAG.inv())
        buf.putInt(stringsStart).putInt(0)
        offsets.forEach(buf::putInt)
        buf.put(body.toByteArray())
        return buf.array()
    }

    private fun readUtf8(at: Int): String {
        var p = at
        p += if (data[p].toInt() and 0x80 != 0) 2 else 1 // UTF-16 length, unused
        var len = data[p].toInt() and 0xFF
        if (len and 0x80 != 0) {
            len = ((len and 0x7F) shl 8) or (data[p + 1].toInt() and 0xFF)
            p += 2
        } else {
            p += 1
        }
        return String(data, p, len, Charsets.UTF_8)
    }

    private fun readUtf16(at: Int): String {
        var p = at
        var len = short(p)
        if (len and 0x8000 != 0) {
            len = ((len and 0x7FFF) shl 16) or short(p + 2)
            p += 4
        } else {
            p += 2
        }
        return String(data, p, len * 2, Charsets.UTF_16LE)
    }

    private fun encodeUtf8(s: String): ByteArray {
        val bytes = s.toByteArray(Charsets.UTF_8)
        val out = ByteArrayOutputStream()
        fun len(n: Int) {
            if (n > 0x7F) {
                out.write(((n shr 8) and 0x7F) or 0x80)
                out.write(n and 0xFF)
            } else {
                out.write(n)
            }
        }
        len(s.length)
        len(bytes.size)
        out.write(bytes)
        out.write(0)
        return out.toByteArray()
    }

    private fun encodeUtf16(s: String): ByteArray {
        val out = ByteBuffer.allocate(4 + s.length * 2 + 2).order(ByteOrder.LITTLE_ENDIAN)
        if (s.length > 0x7FFF) {
            out.putShort((((s.length shr 16) and 0x7FFF) or 0x8000).toShort()).putShort(s.length.toShort())
        } else {
            out.putShort(s.length.toShort())
        }
        s.forEach { out.putChar(it) }
        out.putShort(0)
        return out.array().copyOf(out.position())
    }

    private fun short(at: Int) = (data[at].toInt() and 0xFF) or ((data[at + 1].toInt() and 0xFF) shl 8)
    private fun int(at: Int) = ByteBuffer.wrap(data, at, 4).order(ByteOrder.LITTLE_ENDIAN).int
    private fun putInt(at: Int, v: Int) {
        ByteBuffer.wrap(data, at, 4).order(ByteOrder.LITTLE_ENDIAN).putInt(v)
    }
    private fun putShort(at: Int, v: Int) {
        ByteBuffer.wrap(data, at, 2).order(ByteOrder.LITTLE_ENDIAN).putShort(v.toShort())
    }

    companion object {
        private const val TYPE_STRING = 0x03
        private const val TYPE_REFERENCE = 0x01
        private const val TYPE_BOOLEAN = 0x12
        private const val NAME = 0x01010003
        private const val ICON = 0x01010002
        private const val ROUND_ICON = 0x0101052c
        private const val ENABLED = 0x0101000e
        private const val LAUNCHER = "android.intent.category.LAUNCHER"
        private const val UTF8_FLAG = 0x100
        private const val SORTED_FLAG = 0x1
    }
}
