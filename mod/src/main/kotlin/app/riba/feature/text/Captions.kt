package app.riba.feature.text

import org.json.JSONObject

/** A video's subtitles as TikTok's files have them: WebVTT, or the JSON of ones the author wrote. */
object Captions {
    class Cue(val start: Long, val end: Long, val text: String)

    private val TIMES = Regex("""((?:\d+:)?\d{1,2}:\d{2}[.,]\d{3})\s*-->\s*((?:\d+:)?\d{1,2}:\d{2}[.,]\d{3})""")

    fun parse(file: String): List<Cue> =
        if (file.trimStart('﻿', ' ', '\n', '\r').startsWith("{")) json(file) else vtt(file)

    private fun vtt(file: String): List<Cue> =
        file.replace("\r\n", "\n").split(Regex("\n[ \t]*\n")).mapNotNull { block ->
            val lines = block.lines()
            val at = lines.indexOfFirst { TIMES.containsMatchIn(it) }
            if (at < 0) return@mapNotNull null
            val (start, end) = TIMES.find(lines[at])!!.destructured
            val text = lines.drop(at + 1).joinToString("\n") { plain(it) }.trim()
            if (text.isEmpty()) null else Cue(millis(start), millis(end), text)
        }

    private fun json(file: String): List<Cue> {
        val list = JSONObject(file).optJSONArray("utterances") ?: return emptyList()
        return (0 until list.length()).mapNotNull { i ->
            val one = list.optJSONObject(i) ?: return@mapNotNull null
            val text = one.optString("text").trim()
            if (text.isEmpty()) null else Cue(one.optLong("start_time"), one.optLong("end_time"), text)
        }
    }

    private fun plain(line: String) = line.replace(Regex("<[^>]*>"), "")
        .replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ").replace("&amp;", "&").trim()

    private fun millis(time: String): Long {
        val parts = time.replace(',', '.').split(':', '.').map { it.toLong() }
        val seconds = parts.dropLast(1).fold(0L) { sum, part -> sum * 60 + part }
        return seconds * 1000 + parts.last()
    }

    /** The words alone, a line for each cue. */
    fun text(cues: List<Cue>): String = cues.joinToString("\n") { it.text.replace('\n', ' ') }

    fun srt(cues: List<Cue>): String = cues.withIndex().joinToString("\n") { (i, cue) ->
        "${i + 1}\n${stamp(cue.start)} --> ${stamp(cue.end)}\n${cue.text}\n"
    }

    private fun stamp(ms: Long) =
        "%02d:%02d:%02d,%03d".format(java.util.Locale.ROOT, ms / 3_600_000, ms / 60_000 % 60, ms / 1000 % 60, ms % 1000)
}
