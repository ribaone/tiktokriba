package app.riba.ui.page

import android.text.InputType
import android.util.TypedValue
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

/** What the feed hides: kinds of posts, words, too few likes or views, too old. */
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
                kit.toggle(s.hidePaid, null, null, Prefs.hidePaid) { Prefs.hidePaid = it },
            ),
        )

        // Words: an input row, then one row per word with a remove mark.
        val input = field(screen, s.addWord, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        fun add() {
            val word = input.text.toString().trim()
            if (word.isEmpty()) return
            Prefs.filterWords = (Prefs.filterWords + word).distinct()
            screen.refresh()
        }
        input.imeOptions = EditorInfo.IME_ACTION_DONE
        input.setOnEditorActionListener { _, _, _ -> add(); true }
        val inputRow = LinearLayout(screen.activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(kit.dp(16), kit.dp(8), kit.dp(12), kit.dp(8))
            addView(input, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(kit.text(s.add, Tux.Font.P1_SEMIBOLD, p.accent).apply {
                setPadding(kit.dp(12), kit.dp(8), kit.dp(4), kit.dp(8))
                setOnClickListener { add() }
            })
        }
        val wordRows = Prefs.filterWords.map { word ->
            kit.row(word, end = Glyph.close(p.textSecondary)) {
                Prefs.filterWords = Prefs.filterWords - word
                screen.refresh()
            }
        }
        root.addView(kit.group(s.sectionWords, inputRow, *wordRows.toTypedArray(), note = s.wordsHint))

        root.addView(
            kit.group(
                s.sectionNumbers,
                numberRow(screen, s.minLikes, Prefs.minLikes) { Prefs.minLikes = it },
                numberRow(screen, s.minViews, Prefs.minViews) { Prefs.minViews = it },
                numberRow(screen, s.maxAgeDays, Prefs.maxAgeDays.toLong()) { Prefs.maxAgeDays = it.coerceAtMost(36500).toInt() },
                note = s.numbersHint,
            ),
        )
        root.addView(kit.note(s.filtersNote))
        return root
    }

    /** A label with a number field on the right; 0 or empty means "no limit". */
    private fun numberRow(screen: RibaScreen, label: String, value: Long, save: (Long) -> Unit): View {
        val kit = screen.kit
        val input = field(screen, "0", InputType.TYPE_CLASS_NUMBER).apply {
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

    private fun field(screen: RibaScreen, hint: String, type: Int) = EditText(screen.activity).apply {
        this.hint = hint
        inputType = type
        isSingleLine = true
        setTextColor(screen.palette.text)
        setHintTextColor(screen.palette.textSecondary)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        background = screen.kit.rounded(screen.palette.background, 8)
        setPadding(screen.kit.dp(12), screen.kit.dp(8), screen.kit.dp(12), screen.kit.dp(8))
    }
}
