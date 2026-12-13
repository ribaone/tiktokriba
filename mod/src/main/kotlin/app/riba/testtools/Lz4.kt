package app.riba.testtools

/**
 * LZ4 block format (no frame, no size header): what TikTok's IM puts in a
 * realtime packet whose payload type is "__lz4" (a request bigger than its
 * limit, compressed by net.jpountz's fast compressor; answers the same way).
 */
object Lz4 {
    /** The payload type TikTok's IM gives compressed packets. */
    const val TYPE = "__lz4"

    private const val MIN_MATCH = 4
    /** The last 5 bytes are always literals, and the last match starts 12 bytes before the end at the latest. */
    private const val LAST_LITERALS = 5
    private const val MF_LIMIT = 12
    private const val MAX_OFFSET = 65535
    private const val HASH_BITS = 12

    fun isType(type: String?) = type == TYPE

    /** Undoes [compress] (and any LZ4 block). Throws on bytes that are not one. */
    fun decompress(src: ByteArray, limit: Int = 64 shl 20): ByteArray {
        var out = ByteArray(maxOf(64, src.size * 3))
        var o = 0
        var i = 0
        fun room(more: Int) {
            if (o + more > limit) throw IllegalArgumentException("LZ4: longer than $limit B")
            if (o + more > out.size) out = out.copyOf(maxOf(out.size * 2, o + more))
        }
        while (i < src.size) {
            val token = src[i++].toInt() and 0xFF
            var literals = token ushr 4
            if (literals == 15) {
                do {
                    val b = src.at(i++)
                    literals += b
                } while (b == 255)
            }
            if (i + literals > src.size) throw IllegalArgumentException("LZ4: literals past the end")
            room(literals)
            System.arraycopy(src, i, out, o, literals)
            i += literals
            o += literals
            if (i >= src.size) break
            val offset = src.at(i) or (src.at(i + 1) shl 8)
            i += 2
            if (offset == 0 || offset > o) throw IllegalArgumentException("LZ4: bad offset $offset")
            var match = token and 15
            if (match == 15) {
                do {
                    val b = src.at(i++)
                    match += b
                } while (b == 255)
            }
            match += MIN_MATCH
            room(match)
            var from = o - offset
            repeat(match) { out[o++] = out[from++] }
        }
        return out.copyOf(o)
    }

    /** A greedy LZ4 block, readable by any LZ4 block decompressor. */
    fun compress(src: ByteArray): ByteArray {
        val n = src.size
        val out = java.io.ByteArrayOutputStream(n / 2 + 16)
        var anchor = 0
        if (n >= MF_LIMIT + 1) {
            val table = IntArray(1 shl HASH_BITS) { -1 }
            var i = 0
            val limit = n - MF_LIMIT
            while (i < limit) {
                val seq = int(src, i)
                val h = (seq * -1640531535) ushr (32 - HASH_BITS)
                val ref = table[h]
                table[h] = i
                if (ref >= 0 && i - ref <= MAX_OFFSET && int(src, ref) == seq) {
                    var len = MIN_MATCH
                    while (i + len < n - LAST_LITERALS && src[ref + len] == src[i + len]) len++
                    sequence(out, src, anchor, i - anchor, i - ref, len)
                    i += len
                    anchor = i
                } else {
                    i++
                }
            }
        }
        // The last literals, with no match after them.
        val rest = n - anchor
        out.write((minOf(rest, 15)) shl 4)
        if (rest >= 15) length(out, rest - 15)
        out.write(src, anchor, rest)
        return out.toByteArray()
    }

    private fun sequence(out: java.io.ByteArrayOutputStream, src: ByteArray, from: Int, literals: Int, offset: Int, match: Int) {
        val m = match - MIN_MATCH
        out.write((minOf(literals, 15) shl 4) or minOf(m, 15))
        if (literals >= 15) length(out, literals - 15)
        out.write(src, from, literals)
        out.write(offset and 0xFF)
        out.write(offset ushr 8)
        if (m >= 15) length(out, m - 15)
    }

    private fun length(out: java.io.ByteArrayOutputStream, value: Int) {
        var rest = value
        while (rest >= 255) {
            out.write(255)
            rest -= 255
        }
        out.write(rest)
    }

    private fun int(b: ByteArray, i: Int) =
        (b[i].toInt() and 0xFF) or ((b[i + 1].toInt() and 0xFF) shl 8) or ((b[i + 2].toInt() and 0xFF) shl 16) or (b[i + 3].toInt() shl 24)

    private fun ByteArray.at(i: Int): Int {
        if (i >= size) throw IllegalArgumentException("LZ4: cut short")
        return this[i].toInt() and 0xFF
    }
}
