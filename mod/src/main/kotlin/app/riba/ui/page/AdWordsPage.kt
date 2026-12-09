package app.riba.ui.page

import android.view.View
import android.widget.Toast
import app.riba.core.Prefs
import app.riba.feature.ads.AdWordList
import app.riba.ui.Glyph
import app.riba.ui.Page
import app.riba.ui.RibaScreen
import app.riba.ui.Strings
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** The sponsor block: its switch, the words it skips by, and taking them from the server again. */
class AdWordsPage : Page() {
    override fun title(strings: Strings) = strings.sponsorBlock

    private var updating = false

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val s = screen.strings
        val root = kit.vertical()
        root.addView(kit.group(null, kit.toggle(s.adSkip, null, null, Prefs.sponsorBlock) { Prefs.sponsorBlock = it }, note = s.adSkipNote))

        val date = Prefs.adWordsVersion?.let { at ->
            parseIso(at)?.let { DateFormat.getDateInstance(DateFormat.MEDIUM, s.locale).format(it) }
        }
        val update = kit.row(
            if (updating) s.adListUpdating else s.adListUpdate,
            s.adList(date, Prefs.adWordsBase.size),
            Glyph.restart(screen.palette.text),
            end = null,
        ) {
            if (updating) return@row
            updating = true
            screen.refresh()
            AdWordList.refresh { result ->
                updating = false
                val text = when (result) {
                    AdWordList.Result.Failed -> s.adListFailed
                    AdWordList.Result.Same -> s.adListSame
                    is AdWordList.Result.Updated -> s.adListUpdated(result.added, result.removed)
                }
                Toast.makeText(screen.activity, text, Toast.LENGTH_SHORT).show()
                screen.refresh()
            }
        }
        val rows = mutableListOf(update)
        if (Prefs.adWordsEdited) {
            rows += kit.row(s.adWordsReset, end = null) {
                Prefs.resetAdWords()
                screen.refresh()
            }
        }
        root.addView(kit.group(null, *rows.toTypedArray(), note = s.adListNote))
        root.addView(editList(screen, s.adWords, s.adAddWord, s.adWordsNote, Prefs.adWords, { it }, { it }) { Prefs.adWords = it })
        return root
    }

    /** The server's time (2026-12-09T15:30:00.000Z); java.time is not there before Android 8. */
    private fun parseIso(at: String): Date? = listOf("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", "yyyy-MM-dd'T'HH:mm:ss'Z'").firstNotNullOfOrNull { pattern ->
        runCatching { SimpleDateFormat(pattern, Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(at) }.getOrNull()
    }
}
