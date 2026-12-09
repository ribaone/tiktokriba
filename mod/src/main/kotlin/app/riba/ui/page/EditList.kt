package app.riba.ui.page

import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import app.riba.ui.Glyph
import app.riba.ui.RibaScreen
import app.riba.ui.Tux

/**
 * A list the user keeps: an input row ([hint] null: none), then a row per entry
 * with a remove mark. [read] makes an entry of what was typed, null if it can't.
 */
internal fun editList(
    screen: RibaScreen,
    title: String,
    hint: String?,
    note: String?,
    values: List<String>,
    read: (String) -> String?,
    show: (String) -> String,
    mode: View? = null,
    save: (List<String>) -> Unit,
): View {
    val kit = screen.kit
    val rows = values.map { value ->
        kit.row(show(value), end = Glyph.close(screen.palette.textSecondary)) {
            save(values - value)
            screen.refresh()
        }
    }
    if (hint == null) return kit.group(title, *rows.toTypedArray(), note = note)
    val input = inputField(screen, hint, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
    fun add() {
        val typed = input.text.toString().trim()
        if (typed.isEmpty()) return
        val value = read(typed)
        if (value == null) {
            Toast.makeText(screen.activity, screen.strings.nothingFound, Toast.LENGTH_SHORT).show()
            return
        }
        save((values + value).distinct())
        screen.refresh()
    }
    input.imeOptions = EditorInfo.IME_ACTION_DONE
    input.setOnEditorActionListener { _, _, _ -> add(); true }
    val inputRow = LinearLayout(screen.activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(kit.dp(16), kit.dp(8), kit.dp(12), kit.dp(8))
        addView(input, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        addView(kit.text(screen.strings.add, Tux.Font.P1_SEMIBOLD, screen.palette.accent).apply {
            setPadding(kit.dp(12), kit.dp(8), kit.dp(4), kit.dp(8))
            setOnClickListener { add() }
        })
    }
    return kit.group(title, *(listOfNotNull(mode, inputRow) + rows).toTypedArray(), note = note)
}

internal fun inputField(screen: RibaScreen, hint: String, type: Int) = EditText(screen.activity).apply {
    this.hint = hint
    inputType = type
    isSingleLine = true
    setTextColor(screen.palette.text)
    setHintTextColor(screen.palette.textSecondary)
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
    background = screen.kit.rounded(screen.palette.background, 8)
    setPadding(screen.kit.dp(12), screen.kit.dp(8), screen.kit.dp(12), screen.kit.dp(8))
}
