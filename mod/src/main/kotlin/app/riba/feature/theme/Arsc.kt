package app.riba.feature.theme

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Writes a small compiled resource table (resources.arsc) for TikTok's own
 * package: styles that are only colour attributes, and colours. Android
 * loads it next to TikTok's resources (ResourcesLoader); a colour here takes
 * the place of TikTok's colour with the same id, a style here is new.
 *
 * The format is the one aapt2 writes (frameworks/base/libs/androidfw
 * ResourceTypes.h): a table chunk with an empty value string pool and one
 * package chunk, which holds the type and key names, then for each type a
 * spec chunk and one chunk per configuration.
 */
internal class Arsc(private val packageId: Int, private val packageName: String, private val typeNames: List<String>) {
    /** One resource: an entry index in its type and, per configuration, a colour or a style. */
    private class Entry(val index: Int, val key: String, val value: Int, val bag: Map<Int, Int>?)

    private val types = sortedMapOf<Int, MutableMap<Config, MutableList<Entry>>>()

    enum class Config { DEFAULT, NIGHT }

    fun color(id: Int, config: Config, argb: Int) = add(id, config, Entry(id and 0xFFFF, "riba_%08x".format(id), argb, null))

    /** A style of colour attributes, attribute id to colour. */
    fun style(id: Int, name: String, colors: Map<Int, Int>) = add(id, Config.DEFAULT, Entry(id and 0xFFFF, name, 0, colors.toSortedMap()))

    private fun add(id: Int, config: Config, entry: Entry) {
        require(id ushr 24 == packageId) { "not in package ${packageId.toString(16)}: ${id.toString(16)}" }
        types.getOrPut((id ushr 16) and 0xFF) { sortedMapOf() }.getOrPut(config) { mutableListOf() } += entry
    }

    fun bytes(): ByteArray {
        val keys = LinkedHashMap<String, Int>()
        for (byConfig in types.values) for (list in byConfig.values) for (e in list) keys.getOrPut(e.key) { keys.size }

        val pkg = Out()
        val typePool = stringPool(typeNames)
        val keyPool = stringPool(keys.keys.toList())
        val headerSize = 288
        pkg.short(0x0200).short(headerSize).int(0) // size, patched below
        pkg.int(packageId)
        val name = packageName.take(127)
        for (i in 0 until 128) pkg.short(if (i < name.length) name[i].code else 0)
        pkg.int(headerSize) // type strings
        pkg.int(typeNames.size) // last public type
        pkg.int(headerSize + typePool.size) // key strings
        pkg.int(keys.size) // last public key
        pkg.int(0) // type id offset
        pkg.bytes(typePool).bytes(keyPool)
        for ((typeId, byConfig) in types) {
            val count = byConfig.values.flatten().maxOf { it.index } + 1
            // Spec: which entries change with the configuration (night, here).
            val varies = HashSet<Int>()
            byConfig[Config.NIGHT]?.forEach { varies += it.index }
            pkg.short(0x0202).short(16).int(16 + 4 * count)
            pkg.byte(typeId).byte(0).short(0).int(count)
            for (i in 0 until count) pkg.int(if (i in varies) CONFIG_UI_MODE else 0)
            for ((config, entries) in byConfig) pkg.bytes(typeChunk(typeId, count, config, entries, keys))
        }
        val pkgBytes = pkg.array()
        ByteBuffer.wrap(pkgBytes).order(ByteOrder.LITTLE_ENDIAN).putInt(4, pkgBytes.size)

        val values = stringPool(emptyList())
        val table = Out()
        table.short(0x0002).short(12).int(12 + values.size + pkgBytes.size).int(1)
        table.bytes(values).bytes(pkgBytes)
        return table.array()
    }

    private fun typeChunk(typeId: Int, count: Int, config: Config, entries: List<Entry>, keys: Map<String, Int>): ByteArray {
        val body = Out()
        val offsets = IntArray(count) { NO_ENTRY }
        for (e in entries.sortedBy { it.index }) {
            offsets[e.index] = body.size
            val bag = e.bag
            if (bag == null) {
                body.short(8).short(0).int(keys.getValue(e.key))
                body.short(8).byte(0).byte(TYPE_INT_COLOR_ARGB8).int(e.value)
            } else {
                body.short(16).short(FLAG_COMPLEX).int(keys.getValue(e.key)).int(0).int(bag.size)
                for ((attr, argb) in bag) {
                    body.int(attr)
                    body.short(8).byte(0).byte(TYPE_INT_COLOR_ARGB8).int(argb)
                }
            }
        }
        val headerSize = 20 + CONFIG_SIZE
        val entriesStart = headerSize + 4 * count
        val out = Out()
        out.short(0x0201).short(headerSize).int(entriesStart + body.size)
        out.byte(typeId).byte(0).short(0).int(count).int(entriesStart)
        // ResTable_config: its size, then zeros but for uiMode (byte 29) at night.
        val cfg = ByteArray(CONFIG_SIZE)
        ByteBuffer.wrap(cfg).order(ByteOrder.LITTLE_ENDIAN).putInt(0, CONFIG_SIZE)
        if (config == Config.NIGHT) cfg[29] = UI_MODE_NIGHT_YES.toByte()
        out.bytes(cfg)
        for (o in offsets) out.int(o)
        out.bytes(body.array())
        return out.array()
    }

    /** A UTF-8 string pool, padded to four bytes. */
    private fun stringPool(strings: List<String>): ByteArray {
        val data = Out()
        val offsets = IntArray(strings.size)
        strings.forEachIndexed { i, s ->
            offsets[i] = data.size
            val utf8 = s.toByteArray(Charsets.UTF_8)
            length(data, s.length)
            length(data, utf8.size)
            data.bytes(utf8).byte(0)
        }
        while (data.size % 4 != 0) data.byte(0)
        val headerSize = 28
        val stringsStart = headerSize + 4 * strings.size
        val out = Out()
        out.short(0x0001).short(headerSize).int(stringsStart + data.size)
        out.int(strings.size).int(0).int(UTF8_FLAG).int(if (strings.isEmpty()) 0 else stringsStart).int(0)
        for (o in offsets) out.int(o)
        out.bytes(data.array())
        return out.array()
    }

    private fun length(out: Out, n: Int) {
        if (n > 0x7F) out.byte(((n shr 8) and 0x7F) or 0x80)
        out.byte(n and 0xFF)
    }

    /** Little-endian bytes. */
    private class Out {
        private val buf = ByteArrayOutputStream()
        val size get() = buf.size()
        fun byte(v: Int) = apply { buf.write(v and 0xFF) }
        fun short(v: Int) = apply { byte(v).byte(v shr 8) }
        fun int(v: Int) = apply { short(v).short(v shr 16) }
        fun bytes(b: ByteArray) = apply { buf.write(b) }
        fun array(): ByteArray = buf.toByteArray()
    }

    private companion object {
        const val NO_ENTRY = -1
        const val FLAG_COMPLEX = 0x0001
        const val TYPE_INT_COLOR_ARGB8 = 0x1c
        const val UTF8_FLAG = 1 shl 8
        const val CONFIG_SIZE = 64
        const val CONFIG_UI_MODE = 0x1000
        const val UI_MODE_NIGHT_YES = 0x20
    }
}
