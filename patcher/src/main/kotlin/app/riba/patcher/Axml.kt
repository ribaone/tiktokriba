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
        out.write(data, poolEnd, data.size - poolEnd)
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
        private const val UTF8_FLAG = 0x100
        private const val SORTED_FLAG = 0x1
    }
}
