package app.riba.feature.lang

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class LangTest {
    /** A table the way TikTok packs it; null is a text the table does not have. */
    private fun table(strings: List<String?>, plurals: List<Map<Int, String>> = emptyList()): NxTable {
        val data = ByteArrayOutputStream()
        val start = 0x40 + (strings.size + plurals.size) * 3
        val offsets = ArrayList<Int>()
        fun text(value: String) {
            data.write(1)
            value.toByteArray().forEach { data.write(it.toInt() xor 0x0F) }
            data.write(0x0F)
        }
        for (s in strings) if (s == null) offsets += 0xFFFFFF else { offsets += start + data.size(); text(s) }
        for (p in plurals) {
            offsets += start + data.size()
            data.write(p.size)
            for ((code, s) in p) { data.write(code); text(s) }
        }
        val head = ByteArray(0x40)
        "NxString".toByteArray().copyInto(head)
        fun int(at: Int, v: Int) = repeat(4) { head[at + it] = (v ushr (8 * it)).toByte() }
        int(0x20, 0x11); int(0x24, strings.size); int(0x28, 0x10); int(0x2C, plurals.size)
        val index = offsets.flatMap { o -> listOf(o, o ushr 8, o ushr 16).map(Int::toByte) }.toByteArray()
        return NxTable(head + index + data.toByteArray())
    }

    private val english = table(listOf("Home", "Like", "Hi %s"), listOf(mapOf(6 to "%d like", 4 to "%d likes")))
    private val russian = table(listOf("Главная", null, "Привет, %s"), listOf(mapOf(6 to "%d лайк", 8 to "%d лайка", 4 to "%d лайка")))
    private val texts = NxTexts("ru-RU", listOf(russian, english))

    @Test
    fun tablesReadAndFallBack() {
        assertEquals("Главная", texts.text("s:7f110000"))
        assertEquals("Like", texts.text("s:7f110001"))
        assertEquals("%d лайка", texts.text("p:7f100000:few"))
        for (key in listOf("p:7f100000:many", "s:7f110009", "s:7f100000", "s:zz", "s", "")) assertNull(key, texts.text(key))
        assertEquals(6, texts.all.size)
    }

    @Test
    fun insertsStayTheSame() {
        for ((from, to) in listOf(
            "Like" to "Респект 100%", "Hi %s" to "%s, здорово", "%1\$s и %2\$d" to "%2\$d, %1\$s", "20% off" to "скидка 20%",
            "%d%%" to "целых %d%%", "{name} <b>x</b>" to "<b>y</b> {name}",
        )) assertTrue("$from -> $to", Inserts.fit(from, to))
        for ((from, to) in listOf(
            "Hi %s" to "Привет", "Hi" to "Hi %s", "Hi %s" to "%s на 100% ", "%s" to "%d", "%1\$s" to "%2\$s", "%d%%" to "%d%",
            "{name}" to "name", "x" to "<a href='https://example.com'>x</a>",
        )) assertFalse("$from -> $to", Inserts.fit(from, to))
    }

    @Test
    fun movedTextsAreFoundAgain() {
        val found = Lang.resolve(mapOf(
            "s:7f110000" to Change("Главная", "Хата"),
            "s:7f110700" to Change("Привет, %s", "Здорово, %s"),
            "p:7f100005:few" to Change("%d лайка", "%d респекта"),
            "s:7f110001" to Change("Gone", "x"),
            "s:7f110002" to Change("Привет, %s", "без имени"),
        ), texts)
        assertEquals(mapOf("s:7f110000" to "Хата", "s:7f110002" to "Здорово, %s", "p:7f100000:few" to "%d респекта"), found.mapValues { it.value.to })
    }

    @Test
    fun coverTakesShortTextsSeenInMostPlaces() {
        assertEquals(listOf("s:2", "s:1"), Lang.samples(linkedMapOf(
            "s:1" to Change("Главная", "Хата"),
            "s:2" to Change("Назад", "Взад"),
            "s:3" to Change("Назад", "Взад"),
            "s:4" to Change("Привет, %s", "Здорово, %s"),
            "s:5" to Change("Текст, который на обложку никак не влезет", "Длинный"),
            "p:6:few" to Change("лайка", "респекта"),
        )))
    }
}
