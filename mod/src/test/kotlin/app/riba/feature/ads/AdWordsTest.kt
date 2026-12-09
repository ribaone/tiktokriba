package app.riba.feature.ads

import app.riba.feature.ads.AdWords.Segment
import app.riba.feature.text.Captions.Cue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdWordsTest {
    private fun has(entry: String, text: String) = Phrases(listOf(entry)).find(Phrases.words(text).map { Phrases.Token(it, 0) }).isNotEmpty()

    /** Two-second lines one after another; the numbers of the lines skipped. */
    private fun skipped(vararg lines: String, words: List<String> = AdWords.DEFAULTS, duration: Long = 600_000): List<IntRange> =
        AdWords.find(lines.mapIndexed { i, text -> Cue(i * 2_000L, i * 2_000L + 2_000, text) }, Phrases(words), duration)
            .map { (it.start / 2_000).toInt()..(it.end / 2_000 - 1).toInt() }

    @Test
    fun `finds endings and cases`() {
        for (text in listOf("ПРОМОКОД", "промокодом", "с промокодами")) assertTrue(text, has("промокод", text))
        for (text in listOf("ссылку в описании", "ссылки в описание", "ссылка есть в описании")) assertTrue(text, has("ссылка в описании", text))
        assertTrue(has("зачёт", "зачет"))
    }

    @Test
    fun `finds what was misheard, split or run together`() {
        for (text in listOf("промакод", "промо код", "промакодом")) assertTrue(text, has("промокод", text))
        for (text in listOf("мусордроп", "мусор дропе")) assertTrue(text, has("мусор дроп", text))
        for (text in listOf("melbet", "мельбет", "мел бет")) assertTrue(text, has("мелбет", text))
        assertTrue(has("1xbet", "1 x bet"))
    }

    @Test
    fun `other words are no match`() {
        for (text in listOf("бетон", "обет")) assertFalse(text, has("бет", text))
        for (text in listOf("дропшиппинг", "мусордроп")) assertFalse(text, has("дроп", text))
        for (text in listOf("промо", "протокол", "промокли")) assertFalse(text, has("промокод", text))
        assertFalse(has("ссылка в описании", "ссылка на видео в другом описании"))
    }

    @Test
    fun `an empty list finds nothing`() {
        assertTrue(Phrases(listOf("!!", " ")).isEmpty)
        assertEquals(emptyList<IntRange>(), skipped("промокод", words = emptyList()))
    }

    @Test
    fun `an advert is skipped whole`() = assertEquals(
        listOf(2..7),
        skipped(
            "и тут он падает", "прямо в воду", "кстати ребята", "есть крутая штука", "заходите на сайт", "вводите промокод рыба", "и получайте бонус", "на первый заказ",
            "а теперь смотрите", "что было дальше",
        ),
    )

    @Test
    fun `what was going on before and after stays`() {
        assertEquals(listOf(2..2), skipped("я иду домой", "вижу кота", "промокод рыба", "кот мяукает", "я его глажу"))
        assertEquals(listOf(1..2), skipped("Я иду домой.", "Вводите на кассе", "промокод рыба.", "Кот мяукает.", "Я его глажу."))
    }

    private fun found(duration: Long, vararg cues: Cue) = AdWords.find(cues.toList(), Phrases(AdWords.DEFAULTS), duration).map { it.start to it.end }

    @Test
    fun `clips put into real videos are cut out alone`() {
        assertEquals(
            listOf(12_660L to 18_600L),
            found(
                60_000, Cue(2_880, 5_360, "на вывод бесплатного подарка за пополнение"), Cue(13_160, 15_240, "а улучшить свои подарки ты можешь"),
                Cue(16_800, 17_600, "врубап"), Cue(21_640, 23_400, "вывод рабочий"),
            ),
        )
        assertEquals(
            listOf(118_940L to 123_480L),
            found(
                160_000, Cue(116_600, 118_760, "мой тихий и серьёзный сын разрыдался и тихо произнес"), Cue(119_440, 122_240, "твой высокий шанс на большой дроп мусор"),
                Cue(122_280, 123_080, "дроп"), Cue(123_480, 125_040, "то папа с самого начала смотрел его видео"),
            ),
        )
        // Cut off by the subtitles.
        assertEquals(listOf(7_460L to 10_640L), found(20_000, Cue(4_240, 6_240, "всё норм слава богу"), Cue(7_960, 9_640, "твой высокий шанс на большой бля")))
    }

    @Test
    fun `what is said on the same line before a clip stays`() {
        val (start, end) = found(130_000, Cue(54_700, 58_820, "alright hey Jim твой высокий шанс на большой дроп"), Cue(59_480, 60_620, "мусор дроп"), Cue(65_480, 68_140, "crossing")).single()
        assertTrue("$start", start in 55_700..56_500)
        assertEquals(61_620L, end)
    }

    @Test
    fun `talk about the same things is no clip`() = assertEquals(
        emptyList<Pair<Long, Long>>(),
        found(60_000, Cue(0, 2_000, "как рубап скамнули меня"), Cue(2_000, 4_000, "чтобы улучшить свои ораторские навыки"), Cue(4_000, 6_000, "шанс на победу высокий")),
    )

    @Test
    fun `usual words alone are no advert`() = assertEquals(emptyList<IntRange>(), skipped("на сайте скидка", "заказ пришёл", "доставка бесплатно"))

    @Test
    fun `a pause ends it`() {
        val cues = listOf(Cue(0, 2_000, "скидка в магазине"), Cue(6_000, 8_000, "промокод рыба"), Cue(12_000, 14_000, "бонус"))
        assertEquals(listOf(Segment(6_000, 8_000, "промокод")), AdWords.find(cues, Phrases(listOf("промокод")), 60_000))
    }

    @Test
    fun `near lines are one advert, far ones are two`() {
        assertEquals(listOf(0..2), skipped("казино", "и вот", "казино", words = listOf("казино")))
        assertEquals(listOf(0..0, 7..7), skipped("казино", "раз", "два", "три", "четыре", "пять", "шесть", "казино", words = listOf("казино")))
    }

    @Test
    fun `a video about it is left alone`() {
        // Too long with all around it: the line with the word alone.
        assertEquals(listOf(1..1), skipped("скидка", "промокод рыба", "бонус", "конец", duration = 8_000))
        assertEquals(emptyList<IntRange>(), skipped("промокод раз", "промокод два", "конец", duration = 6_000))
    }

    @Test
    fun `an advert is reached between its ends only`() {
        val ad = Segment(10_000, 20_000, "")
        assertNull(SponsorBlock.reached(listOf(ad), 9_800))
        assertEquals(ad, SponsorBlock.reached(listOf(ad), 9_950))
        assertNull(SponsorBlock.reached(listOf(ad), 19_800))
    }
}
