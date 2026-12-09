package app.riba.feature.ads

import app.riba.feature.text.Captions

/**
 * Finds adverts read out in a video by its subtitles. A word from the person's
 * list gives an advert away. How far it goes to both sides is told by what is
 * usually said in one ("discount", "sign up"), by how authors get in and out of
 * it ("by the way", "back to"), by pauses and by where sentences end. A ready-made
 * clip put into the video (JINGLES) is just itself, whatever is said around it.
 */
object AdWords {
    /** From [start] to [end] in milliseconds, given away by [word]. */
    data class Segment(val start: Long, val end: Long, val word: String)

    /** Lines with words from the list this close are one advert, along with what is said between them. */
    private const val JOIN_MS = 10_000L
    /** The lines of one clip are this close. */
    private const val JINGLE_MS = 3_000L
    /** A banner comes up before its voice and stays after it; taken from silence only. */
    private const val BEFORE_MS = 500L
    private const val AFTER_MS = 1_000L
    /** When this much of a line is said before the clip starts in it, that is kept. */
    private const val KEPT_MS = 1_000L
    /** A silence this long ends an advert. */
    private const val PAUSE_MS = 2_500L
    /** Words usual in adverts carry it on when they come this soon after one another, */
    private const val STEP_MS = 5_000L
    /** but no further than this to each side. */
    private const val REACH_MS = 20_000L
    /** How far off the words that lead in or out may be. */
    private const val TURN_MS = 8_000L
    /** How far a sentence is followed to its end. */
    private const val SENTENCE_MS = 6_000L

    /** The voices of ready-made clips, as TikTok's subtitles hear them. */
    private val JINGLES = listOf("твой высокий шанс", "жми апгрейд", "мусор дроп", "улучшить свои подарки", "в рубап", "в рубаб")

    /** What the list starts with: hardly ever said outside an advert. */
    val DEFAULTS = JINGLES + listOf(
        "промокод", "по моей ссылке", "ссылка в описании", "ссылка в профиле", "ссылка в шапке", "ссылка в закрепе",
        "спонсор видео", "спонсор ролика", "спонсор выпуска", "онлайн казино", "фриспин", "бонус на депозит",
        "1xbet", "1хбет", "один икс бет", "мелбет", "мостбет", "пинап", "фонбет", "винлайн", "бетбум",
        "promo code", "discount code", "use my code", "link in the description", "link in my bio",
        "sponsored by", "sponsor of this video", "today's sponsor", "online casino", "free spins",
    )

    /** Usual in adverts but also outside: they only carry on one that is there already. */
    private val USUAL = Phrases(listOf(
        "бонус", "скидка", "скидок", "ссылка", "регистрация", "регистрируйся", "зарегистрируйся", "депозит", "розыгрыш", "бесплатно", "переходи", "переходите",
        "заходи", "заходите", "забирай", "забирайте", "вводи", "вводите", "скачивай", "скачивайте", "приложение", "сайт", "телеграм", "ставка", "выигрыш",
        "описание", "процентов", "рублей", "заказ", "доставка", "магазин", "спонсор", "реклама",
        "discount", "link", "description", "bonus", "deposit", "download", "app", "website", "percent", "sign up", "checkout", "code", "sponsor", "offer", "trial",
    ))
    private val LEAD_IN = Phrases(listOf("кстати", "но сначала", "а пока", "прежде чем", "by the way", "speaking of", "before we", "quick word", "shout out"))
    private val LEAD_OUT = Phrases(listOf("а теперь", "вернемся", "возвращаемся", "продолжаем", "так вот", "поехали", "back to", "anyway", "now let's"))

    /** The adverts in [cues]: whole lines. */
    fun find(cues: List<Captions.Cue>, list: Phrases, duration: Long): List<Segment> {
        val lines = cues.sortedBy { it.start }
        // A phrase can begin on one line and end on the next: all lines are searched as one.
        val tokens = lines.flatMapIndexed { i, cue -> Phrases.words(cue.text).map { Phrases.Token(it, i) } }
        val hits = ArrayList<Part>()
        for (hit in list.find(tokens)) {
            val from = tokens[hit.first].line
            val to = tokens[hit.last].line
            val jingle = hit.entry in JINGLES
            val last = hits.lastOrNull()
            if (last != null && lines[from].start - lines[last.to].end <= if (jingle || last.jingle) JINGLE_MS else JOIN_MS) {
                last.to = maxOf(last.to, to)
                last.jingle = last.jingle && jingle
            } else {
                hits += Part(from, to, hit.entry, jingle, if (jingle) said(lines[from], tokens, hit.first) else 0)
            }
        }
        if (hits.isEmpty()) return emptyList()
        val whole = grow(lines, tokens, hits).map { it.segment(lines) }
        // Over half of the video is no advert in it but what it is about. Then the lines
        // with the words alone are tried, and if they are that much too, nothing is skipped.
        return listOf(whole, hits.map { it.segment(lines) }).firstOrNull { all -> all.sumOf { it.end - it.start } * 2 <= duration }.orEmpty()
    }

    /** The lines from [from] to [to], without the first [kept] milliseconds. */
    private class Part(val from: Int, var to: Int, val word: String, var jingle: Boolean, val kept: Long = 0) {
        fun segment(lines: List<Captions.Cue>): Segment {
            val start = lines[from].start + kept
            val end = (from..to).maxOf { lines[it].end }
            if (!jingle) return Segment(start, end, word)
            val silentFrom = if (kept > 0) start else lines.getOrNull(from - 1)?.end ?: 0
            val silentTo = lines.getOrNull(to + 1)?.start ?: Long.MAX_VALUE
            return Segment(maxOf(start - BEFORE_MS, minOf(silentFrom, start)), minOf(end + AFTER_MS, maxOf(silentTo, end)), word)
        }
    }

    /** How long [line] goes on before the token [at] in it, by the letters; 0 when it is not worth keeping. */
    private fun said(line: Captions.Cue, tokens: List<Phrases.Token>, at: Int): Long {
        val own = tokens.indices.filter { tokens[it].line == tokens[at].line }
        val before = own.filter { it < at }.sumOf { tokens[it].key.length }
        return ((line.end - line.start) * before / own.sumOf { tokens[it].key.length }).takeIf { it >= KEPT_MS } ?: 0
    }

    private fun grow(lines: List<Captions.Cue>, tokens: List<Phrases.Token>, hits: List<Part>): List<Part> {
        fun linesWith(phrases: Phrases) = phrases.find(tokens).mapTo(HashSet()) { tokens[it.first].line }
        val usual = linesWith(USUAL)
        val leadIn = linesWith(LEAD_IN)
        val leadOut = linesWith(LEAD_OUT)
        fun ends(i: Int) = lines[i].text.trimEnd('"', '»', ' ', '\n').lastOrNull() in setOf('.', '!', '?', '…')
        // Subtitles made by a machine often have no full stops at all.
        val sentences = lines.indices.count(::ends) * 5 >= lines.size
        fun together(i: Int) = lines[i + 1].start - lines[i].end <= PAUSE_MS

        val grown = ArrayList<Part>()
        for (hit in hits) {
            if (hit.jingle) {
                if (grown.none { hit.to <= it.to }) grown += hit
                continue
            }
            var from = hit.from
            var i = from - 1
            while (i >= 0 && together(i) && from !in leadIn && i !in leadOut && lines[hit.from].start - lines[i].start <= REACH_MS && lines[from].start - lines[i].end <= STEP_MS) {
                if (i in usual) from = i
                i--
            }
            val into = before(lines, from, TURN_MS, ::together).firstOrNull { it in leadIn || it in leadOut }
            if (into != null && into in leadIn) {
                from = into
            } else if (sentences && from !in leadIn) {
                before(lines, from, SENTENCE_MS, ::together).firstOrNull(::ends)?.let { from = it + 1 }
            }

            var to = hit.to
            i = to + 1
            while (i < lines.size && together(i - 1) && i !in leadOut && lines[i].end - lines[hit.to].end <= REACH_MS && lines[i].start - lines[to].end <= STEP_MS) {
                if (i in usual) to = i
                i++
            }
            val after = generateSequence(to + 1) { it + 1 }.takeWhile { it < lines.size && together(it - 1) && lines[it].start - lines[to].end <= TURN_MS }
            val out = after.firstOrNull { it in leadOut }
            if (out != null) {
                to = out - 1
            } else if (sentences && !ends(to)) {
                after.takeWhile { lines[it].end - lines[to].end <= SENTENCE_MS }.firstOrNull(::ends)?.let { to = it }
            }

            val last = grown.lastOrNull()
            if (last != null && !last.jingle && from <= last.to + 1) last.to = maxOf(last.to, to) else grown += Part(from, to, hit.word, false)
        }
        return grown
    }

    /** The lines before [from], nearest first, up to a pause and no more than [most] away. */
    private fun before(lines: List<Captions.Cue>, from: Int, most: Long, together: (Int) -> Boolean): Sequence<Int> =
        generateSequence(from - 1) { it - 1 }.takeWhile { it >= 0 && together(it) && lines[from].start - lines[it].end <= most }
}
