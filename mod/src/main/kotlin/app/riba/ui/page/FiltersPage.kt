package app.riba.ui.page

import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import app.riba.core.Prefs
import app.riba.ui.Glyph
import app.riba.ui.Page
import app.riba.ui.RibaScreen
import app.riba.ui.Strings
import app.riba.ui.Tux
import java.util.Locale

/** What the feed hides: kinds of posts, words, languages, countries, authors, sounds, too few likes or views, too old, too short or long. */
class FiltersPage : Page() {
    override fun title(strings: Strings) = strings.filters

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        val root = kit.vertical()

        root.addView(
            kit.group(
                s.sectionHide,
                kit.toggle(s.hideLive, null, null, Prefs.hideLive) { Prefs.hideLive = it },
                kit.toggle(s.hidePhotos, null, null, Prefs.hidePhotos) { Prefs.hidePhotos = it },
                kit.toggle(s.hideStories, null, null, Prefs.hideStories) { Prefs.hideStories = it },
                kit.toggle(s.hideAi, s.hideAiHint, null, Prefs.hideAi) { Prefs.hideAi = it },
                kit.toggle(s.hidePaid, null, null, Prefs.hidePaid) { Prefs.hidePaid = it },
            ),
        )

        // Words: an input row, then one row per word with a remove mark.
        root.addView(editList(screen, s.sectionWords, s.addWord, s.wordsHint, Prefs.filterWords, { it }, { it }) { Prefs.filterWords = it })

        // Languages and countries are kept as codes and shown by name; either can be typed.
        root.addView(editList(
            screen, s.sectionLanguages, s.addLanguage, s.unknownStays, Prefs.filterLanguages,
            { typed -> code(typed, Locale.getISOLanguages(), s) { Locale(it).let { l -> listOf(l.getDisplayLanguage(s.locale), l.getDisplayLanguage(Locale.ENGLISH)) } } },
            { Locale(it).getDisplayLanguage(s.locale) },
            mode(screen, Prefs.languagesOnly) { Prefs.languagesOnly = it },
        ) { Prefs.filterLanguages = it })
        root.addView(editList(
            screen, s.sectionCountries, s.addCountry, s.unknownStays, Prefs.filterCountries,
            { typed -> code(typed, Locale.getISOCountries(), s) { Locale("", it).let { l -> listOf(l.getDisplayCountry(s.locale), l.getDisplayCountry(Locale.ENGLISH)) } } },
            { Locale("", it).getDisplayCountry(s.locale) },
            mode(screen, Prefs.countriesOnly) { Prefs.countriesOnly = it },
        ) { Prefs.filterCountries = it })
        root.addView(editList(
            screen, s.sectionAuthors, s.addAuthor, null, Prefs.hiddenAuthors, { it.removePrefix("@").trim().ifEmpty { null } }, { "@$it" },
        ) { Prefs.hiddenAuthors = it })
        // A sound is known by its id, so it is added from a post; here it can only be taken out.
        root.addView(editList(screen, s.sectionSounds, null, s.soundsHint, Prefs.hiddenSounds, { null }, { it.substringAfter(' ') }) { Prefs.hiddenSounds = it })

        root.addView(
            kit.group(
                s.sectionNumbers,
                numberRow(screen, s.minLikes, Prefs.minLikes) { Prefs.minLikes = it },
                numberRow(screen, s.minViews, Prefs.minViews) { Prefs.minViews = it },
                numberRow(screen, s.maxAgeDays, Prefs.maxAgeDays.toLong()) { Prefs.maxAgeDays = it.coerceAtMost(36500).toInt() },
                numberRow(screen, s.minSeconds, Prefs.minSeconds.toLong()) { Prefs.minSeconds = it.coerceAtMost(36000).toInt() },
                numberRow(screen, s.maxSeconds, Prefs.maxSeconds.toLong()) { Prefs.maxSeconds = it.coerceAtMost(36000).toInt() },
                note = s.numbersHint,
            ),
        )
        root.addView(kit.note(s.filtersNote))
        return root
    }

    /** "Only these" / "Hide these", for a list that can mean either. */
    private fun mode(screen: RibaScreen, only: Boolean, save: (Boolean) -> Unit): View {
        val kit = screen.kit
        return LinearLayout(screen.activity).apply {
            setPadding(kit.dp(16), kit.dp(12), kit.dp(16), kit.dp(4))
            addView(
                kit.segments(listOf(true to screen.strings.onlyThese, false to screen.strings.hideThese), only) {
                    save(it)
                    screen.refresh()
                },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT),
            )
        }
    }

    /** The one of [codes] that [typed] is, as the code itself or as one of its [names]. */
    private fun code(typed: String, codes: Array<String>, s: Strings, names: (String) -> List<String>): String? =
        codes.firstOrNull { it.equals(typed, ignoreCase = true) }
            ?: codes.firstOrNull { code -> names(code).any { it.lowercase(s.locale) == typed.lowercase(s.locale) } }

    /** A label with a number field on the right; 0 or empty means "no limit". */
    private fun numberRow(screen: RibaScreen, label: String, value: Long, save: (Long) -> Unit): View {
        val kit = screen.kit
        val input = inputField(screen, "0", InputType.TYPE_CLASS_NUMBER).apply {
            if (value > 0) setText(value.toString())
            setOnFocusChangeListener { _, focused -> if (!focused) save(text.toString().toLongOrNull() ?: 0) }
            imeOptions = EditorInfo.IME_ACTION_DONE
            setOnEditorActionListener { v, _, _ ->
                save((v as EditText).text.toString().toLongOrNull() ?: 0)
                v.clearFocus()
                false
            }
        }
        return LinearLayout(screen.activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = kit.dp(56)
            setPadding(kit.dp(16), kit.dp(8), kit.dp(16), kit.dp(8))
            addView(kit.text(label, Tux.Font.BODY), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(input, LinearLayout.LayoutParams(kit.dp(110), LinearLayout.LayoutParams.WRAP_CONTENT))
        }
    }
}
