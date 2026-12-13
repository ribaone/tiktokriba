package app.riba.patcher

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * resources.arsc, edited only as far as the icons need: file resources are
 * put in the app package's empty slots (ids the shrinker left unused), in
 * the default configuration of one type. Nothing that exists moves: the new
 * paths are appended to the global string pool and the new entries to the
 * end of the type's default chunk.
 */
class Arsc(bytes: ByteArray) {
    private val data = bytes.copyOf()

    private class Chunk(val pos: Int, val type: Int, val header: Int, val size: Int)

    private val pool: Chunk
    private val packages = mutableListOf<Chunk>()

    /** Strings to append to the global pool. */
    private val added = mutableListOf<String>()
    private val poolCount: Int

    /** Entries to add: package id, type id, entry index, string index. */
    private val entries = mutableListOf<IntArray>()

    init {
        if (short(0) != 0x0002) throw PatchException("not a resource table")
        var pos = short(2)
        var p: Chunk? = null
        while (pos < data.size) {
            val c = chunk(pos)
            when (c.type) {
                0x0001 -> if (p == null) p = c
                0x0200 -> packages += c
            }
            pos += c.size
        }
        pool = p ?: throw PatchException("the resource table has no string pool")
        poolCount = int(pool.pos + 8)
    }

    private fun chunk(pos: Int) = Chunk(pos, short(pos), short(pos + 2), int(pos + 4))

    /** The chunks of one package of [packageId], in order. */
    private fun children(pkg: Chunk): List<Chunk> {
        val out = mutableListOf<Chunk>()
        var pos = pkg.pos + pkg.header
        while (pos < pkg.pos + pkg.size) {
            val c = chunk(pos)
            out += c
            pos += c.size
        }
        return out
    }

    private fun packageOf(id: Int) = packages.firstOrNull { int(it.pos + 8) == id }
        ?: throw PatchException("no resource package 0x%02x".format(id))

    private fun typeChunks(pkg: Chunk, typeId: Int) = children(pkg).filter { it.type == 0x0201 && (data[it.pos + 8].toInt() and 0xFF) == typeId }

    /** Indexes present in a type chunk. */
    private fun present(c: Chunk): Set<Int> {
        val flags = data[c.pos + 9].toInt() and 0xFF
        val count = int(c.pos + 12)
        val at = c.pos + c.header
        val out = HashSet<Int>()
        when {
            flags and FLAG_SPARSE != 0 -> for (i in 0 until count) out += short(at + i * 4)
            flags and FLAG_OFFSET16 != 0 -> for (i in 0 until count) if (short(at + i * 2) != 0xFFFF) out += i
            else -> for (i in 0 until count) if (int(at + i * 4) != NO_ENTRY) out += i
        }
        return out
    }

    private fun isDefault(c: Chunk): Boolean {
        val config = c.pos + 20
        val size = int(config)
        return (4 until size).all { data[config + it].toInt() == 0 }
    }

    private val taken = HashSet<Long>()

    /**
     * Puts each of [paths] (files in the apk) in an empty slot of type
     * [typeId] in package [packageId]; returns their resource ids.
     */
    fun addFiles(packageId: Int, typeId: Int, paths: List<String>): List<Int> {
        val pkg = packageOf(packageId)
        val chunks = typeChunks(pkg, typeId)
        val main = chunks.firstOrNull(::isDefault) ?: throw PatchException("type $typeId has no default configuration")
        val flags = data[main.pos + 9].toInt() and 0xFF
        if (flags and (FLAG_SPARSE or FLAG_OFFSET16) != 0) throw PatchException("the default chunk of type $typeId is packed (flags $flags)")
        val count = int(main.pos + 12)
        val used = chunks.flatMapTo(HashSet()) { present(it) }
        val free = (1 until count).filter { it !in used && !taken.contains(key(packageId, typeId, it)) }
        if (free.size < paths.size) throw PatchException("only ${free.size} free slots in type $typeId")
        return paths.mapIndexed { i, path ->
            val index = free[i]
            taken += key(packageId, typeId, index)
            added += path
            entries += intArrayOf(packageId, typeId, index, poolCount + added.size - 1)
            (packageId shl 24) or (typeId shl 16) or index
        }
    }

    private fun key(p: Int, t: Int, i: Int) = (p.toLong() shl 40) or (t.toLong() shl 32) or i.toLong()

    fun toByteArray(): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(data, 0, pool.pos)
        out.write(newPool())
        var pos = pool.pos + pool.size
        while (pos < data.size) {
            val c = chunk(pos)
            if (c.type == 0x0200) out.write(newPackage(c)) else out.write(data, c.pos, c.size)
            pos += c.size
        }
        val bytes = out.toByteArray()
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putInt(4, bytes.size)
        return bytes
    }

    private fun newPool(): ByteArray {
        if (added.isEmpty()) return data.copyOfRange(pool.pos, pool.pos + pool.size)
        val p = pool.pos
        val count = int(p + 8)
        val styles = int(p + 12)
        val flags = int(p + 16)
        val stringsStart = int(p + 20)
        val stylesStart = int(p + 24)
        val utf8 = flags and UTF8_FLAG != 0
        val stringsEnd = if (styles > 0) stylesStart else pool.size
        val oldStrings = data.copyOfRange(p + stringsStart, p + stringsEnd)
        val body = ByteArrayOutputStream()
        body.write(oldStrings)
        val offsets = added.map { s ->
            val at = body.size()
            body.write(if (utf8) Strings.utf8(s) else Strings.utf16(s))
            at
        }
        while (body.size() % 4 != 0) body.write(0)
        val styleBytes = if (styles > 0) data.copyOfRange(p + stylesStart, p + pool.size) else ByteArray(0)
        val header = pool.header
        val newCount = count + added.size
        val newStringsStart = header + newCount * 4 + styles * 4
        val newStylesStart = if (styles > 0) newStringsStart + body.size() else 0
        val total = newStringsStart + body.size() + styleBytes.size
        val buf = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(data, p, header)
        buf.putInt(4, total).putInt(8, newCount).putInt(16, flags and SORTED_FLAG.inv())
        buf.putInt(20, newStringsStart).putInt(24, newStylesStart)
        buf.position(header)
        buf.put(data, p + header, count * 4)
        offsets.forEach { buf.putInt(it) }
        buf.put(data, p + header + count * 4, styles * 4)
        buf.put(body.toByteArray())
        buf.put(styleBytes)
        return buf.array()
    }

    private fun newPackage(pkg: Chunk): ByteArray {
        val id = int(pkg.pos + 8)
        val mine = entries.filter { it[0] == id }
        if (mine.isEmpty()) return data.copyOfRange(pkg.pos, pkg.pos + pkg.size)
        val out = ByteArrayOutputStream()
        out.write(data, pkg.pos, pkg.header)
        for (c in children(pkg)) {
            val typeId = data[c.pos + 8].toInt() and 0xFF
            val here = mine.filter { it[1] == typeId }
            if (c.type != 0x0201 || here.isEmpty() || !isDefault(c)) {
                out.write(data, c.pos, c.size)
                continue
            }
            val bytes = data.copyOfRange(c.pos, c.pos + c.size)
            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val entriesStart = buf.getInt(16)
            val tail = ByteBuffer.allocate(here.size * 16).order(ByteOrder.LITTLE_ENDIAN)
            for ((k, e) in here.withIndex()) {
                buf.putInt(c.header + e[2] * 4, c.size - entriesStart + k * 16)
                tail.putShort(8).putShort(0).putInt(0) // entry: size, flags, key (any name)
                tail.putShort(8).put(0).put(TYPE_STRING.toByte()).putInt(e[3])
            }
            buf.putInt(4, c.size + tail.capacity())
            out.write(bytes)
            out.write(tail.array())
        }
        val result = out.toByteArray()
        ByteBuffer.wrap(result).order(ByteOrder.LITTLE_ENDIAN).putInt(4, result.size)
        return result
    }

    private fun short(at: Int) = (data[at].toInt() and 0xFF) or ((data[at + 1].toInt() and 0xFF) shl 8)
    private fun int(at: Int) = ByteBuffer.wrap(data, at, 4).order(ByteOrder.LITTLE_ENDIAN).int

    companion object {
        private const val NO_ENTRY = -1
        private const val FLAG_SPARSE = 0x01
        private const val FLAG_OFFSET16 = 0x02
        private const val TYPE_STRING = 0x03
        private const val UTF8_FLAG = 0x100
        private const val SORTED_FLAG = 0x1
    }
}

/** String pool encodings shared by the binary XML and the resource table. */
internal object Strings {
    fun utf8(s: String): ByteArray {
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

    fun utf16(s: String): ByteArray {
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
}
