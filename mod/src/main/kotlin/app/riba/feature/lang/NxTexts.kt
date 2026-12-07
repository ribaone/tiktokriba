package app.riba.feature.lang

import android.content.res.AssetManager
import java.lang.ref.SoftReference
import java.util.Locale

/**
 * One of TikTok's text tables (assets, *.xrsc). TikTok keeps its texts out of
 * resources.arsc, by number only. The file: "NxString", the locale's name,
 * from 0x20 pairs of (type, count) up to a zero type, from 0x40 a 3-byte
 * offset for every text (0xFFFFFF: not in this table). A string is a flag byte
 * and UTF-8 XORed with 0x0F up to a 0x0F; a plural is a count, then that many
 * forms: a quantity code and a string.
 */
class NxTable(private val data: ByteArray) {
    val strings: Int
    val plurals: Int
    private val pluralsAt: Int

    init {
        require(data.size > TABLES && String(data, 0, MAGIC.length, Charsets.US_ASCII) == MAGIC) { "not a text table" }
        var strings = 0
        var plurals = 0
        var pluralsAt = TABLES
        var head = HEAD
        var table = TABLES
        while (head + 8 <= TABLES) {
            val type = int(head)
            if (type == 0) break
            val count = int(head + 4)
            require(count in 0..0xFFFF) { "a table of $count texts" }
            when (type) {
                STRING -> { require(table == TABLES) { "strings do not come first" }; strings = count }
                PLURAL -> { plurals = count; pluralsAt = table }
            }
            table += count * 3
            head += 8
        }
        require(table <= data.size) { "cut short" }
        this.strings = strings
        this.plurals = plurals
        this.pluralsAt = pluralsAt
    }

    fun string(index: Int): String? {
        if (index !in 0 until strings) return null
        val at = offset(TABLES + index * 3) ?: return null
        return text(at + 1, end(at + 1))
    }

    /** The plural's forms by [QUANTITIES] code. */
    fun plural(index: Int): Map<Int, String>? {
        if (index !in 0 until plurals) return null
        var at = offset(pluralsAt + index * 3) ?: return null
        val forms = LinkedHashMap<Int, String>()
        repeat(data[at++].toInt() and 0xFF) {
            val end = end(at + 2)
            forms[data[at].toInt() and 0xFF] = text(at + 2, end)
            at = end + 1
        }
        return forms
    }

    private fun offset(at: Int): Int? = (byte(at) or (byte(at + 1) shl 8) or (byte(at + 2) shl 16)).takeIf { it != NONE && it < data.size }

    private fun end(from: Int): Int {
        var i = from
        while (i < data.size && data[i] != KEY) i++
        return i
    }

    private fun text(from: Int, to: Int): String {
        val plain = ByteArray(to - from) { (data[from + it].toInt() xor KEY.toInt()).toByte() }
        return String(plain, Charsets.UTF_8)
    }

    private fun byte(at: Int) = data[at].toInt() and 0xFF
    private fun int(at: Int) = byte(at) or (byte(at + 1) shl 8) or (byte(at + 2) shl 16) or (byte(at + 3) shl 24)

    private companion object {
        const val MAGIC = "NxString"
        const val HEAD = 0x20
        const val TABLES = 0x40
        const val STRING = 0x11
        const val PLURAL = 0x10
        const val NONE = 0xFFFFFF
        const val KEY: Byte = 0x0F
    }
}

/**
 * TikTok's texts in one language, as TikTok finds them: the locale's own table,
 * then its language's, then the default (English). Keys are the ones languages
 * are saved with: "s:7f114c77" a string, "p:7f1002f3:few" a form of a plural.
 */
class NxTexts(val tag: String, private val tables: List<NxTable>) {
    fun string(index: Int): String? = tables.firstNotNullOfOrNull { it.string(index) }

    fun text(key: String): String? {
        val parts = key.split(':')
        val id = parts.getOrNull(1)?.toLongOrNull(16)?.toInt() ?: return null
        return when {
            parts[0] == "s" && parts.size == 2 && id ushr 16 == STRINGS ushr 16 -> string(id and 0xFFFF)
            parts[0] == "p" && parts.size == 3 && id ushr 16 == PLURALS ushr 16 ->
                tables.firstNotNullOfOrNull { it.plural(id and 0xFFFF) }?.get(QUANTITIES[parts[2]] ?: return null)
            else -> null
        }
    }

    /** Every text with its key. Slow (45 000 texts): not on the main thread. */
    val all: List<Pair<String, String>> by lazy {
        val list = ArrayList<Pair<String, String>>(tables[0].strings)
        for (i in 0 until tables.maxOf { it.strings }) string(i)?.takeIf { it.isNotBlank() }?.let { list += stringKey(i) to it }
        for (i in 0 until tables.maxOf { it.plurals }) {
            val forms = tables.firstNotNullOfOrNull { it.plural(i) } ?: continue
            for ((name, code) in QUANTITIES) forms[code]?.let { list += "p:${hex(PLURALS + i)}:$name" to it }
        }
        list
    }

    companion object {
        const val STRINGS = 0x7f110000
        const val PLURALS = 0x7f100000
        const val ENGLISH = "en"
        const val RUSSIAN = "ru-RU"

        /** TikTok's codes for the plural categories. */
        val QUANTITIES = linkedMapOf("zero" to 5, "one" to 6, "two" to 7, "few" to 8, "many" to 9, "other" to 4)

        private const val DEFAULT = "nxstring/nxstring_default.xrsc"
        /** A table this big holds a whole language; smaller ones only differ from another in a few texts. */
        private const val WHOLE = 1_000_000
        /** The old codes Android still uses, next to the same tables under the new ones. */
        private val OLD_CODES = setOf("in", "iw")

        private var kept: SoftReference<NxTexts>? = null

        fun hex(id: Int) = Integer.toHexString(id)
        fun stringKey(index: Int) = "s:${hex(STRINGS + index)}"

        /** The languages TikTok has in full, by tag. Not on the main thread. */
        fun bases(assets: AssetManager): List<String> = listOf(ENGLISH) + assets.list("").orEmpty()
            .filter { it.startsWith("strings#lang_") && it.substringAfter('_') !in OLD_CODES }
            .flatMap { dir -> assets.list(dir).orEmpty().filter { size(assets, "$dir/$it") > WHOLE } }
            .map { it.removePrefix("nxstring_").removeSuffix(".xrsc") }.filter { it.substringBefore('-') !in OLD_CODES }.distinct()

        private fun size(assets: AssetManager, path: String) = runCatching { assets.open(path).use { it.available() } }.getOrDefault(0)

        /** [tag]'s texts, or null when this TikTok does not have them. Not on the main thread. */
        @Synchronized
        fun load(assets: AssetManager, tag: String): NxTexts? {
            kept?.get()?.takeIf { it.tag == tag }?.let { return it }
            fun table(path: String) = runCatching { NxTable(assets.open(path).use { it.readBytes() }) }.getOrNull()
            val default = table(DEFAULT) ?: return null
            val language = tag.substringBefore('-')
            val own = if (tag == ENGLISH) emptyList() else {
                val first = table("strings#lang_$language/nxstring_$tag.xrsc") ?: return null
                listOfNotNull(first, if (tag == language) null else table("strings#lang_$language/nxstring_$language.xrsc"))
            }
            return NxTexts(tag, own + default).also { kept = SoftReference(it) }
        }

        fun name(tag: String, locale: Locale): String =
            Locale.forLanguageTag(tag).let { if (tag.substringBefore('-') in setOf("es", "fr", "pt", "zh")) it.getDisplayName(locale) else it.getDisplayLanguage(locale) }
                .replaceFirstChar { it.titlecase(locale) }
    }
}
