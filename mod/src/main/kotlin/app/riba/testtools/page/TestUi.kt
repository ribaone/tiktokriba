package app.riba.testtools.page

import android.view.inputmethod.EditorInfo

import android.text.InputType

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import app.riba.ui.Glyph
import app.riba.ui.Kit
import app.riba.ui.Tux

/** Building blocks the test tools' screens add to the mod's [Kit]. */
internal object TestUi {
    /** Text longer than this is cut on screen (copying still gives all of it). */
    const val SHOWN = 120_000

    fun copy(context: Context, label: String, text: String) {
        val clip = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clip.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(context, "Скопировано: $label", Toast.LENGTH_SHORT).show()
    }

    fun toast(context: Context, text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

    /**
     * A dialog with monospaced fields (label to starting text). [done] gets what
     * was typed and returns a problem to show (the dialog stays) or null (it closes).
     */
    fun ask(kit: Kit, title: String, fields: List<Pair<String, String>>, done: (List<String>) -> String?) {
        val box = kit.vertical().apply { setPadding(kit.dp(20), kit.dp(8), kit.dp(20), 0) }
        val edits = fields.map { (label, value) ->
            box.addView(kit.text(label, Tux.Font.SMALL, kit.palette.textSecondary).apply { setPadding(0, kit.dp(8), 0, kit.dp(2)) })
            EditText(kit.context).apply {
                setText(value)
                typeface = Typeface.MONOSPACE
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTextColor(kit.palette.text)
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                maxLines = 14
                setHorizontallyScrolling(false)
                background = kit.rounded(kit.palette.card, 6)
                setPadding(kit.dp(8), kit.dp(6), kit.dp(8), kit.dp(6))
            }.also { box.addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)) }
        }
        val problem = kit.text("", Tux.Font.SMALL, app.riba.ui.Palette.PINK).apply { visibility = View.GONE; setPadding(0, kit.dp(6), 0, 0) }
        box.addView(problem)
        val scroll = android.widget.ScrollView(kit.context).apply { addView(box) }
        val dialog = android.app.AlertDialog.Builder(kit.context)
            .setTitle(title)
            .setView(scroll)
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Готово", null)
            .show()
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val error = runCatching { done(edits.map { it.text.toString() }) }.getOrElse { it.message ?: it.toString() }
            if (error == null) dialog.dismiss() else {
                problem.text = error
                problem.visibility = View.VISIBLE
            }
        }
    }

    /** A menu of actions, by their labels. */
    fun menu(context: Context, title: String?, items: List<Pair<String, () -> Unit>>) {
        android.app.AlertDialog.Builder(context)
            .apply { if (title != null) setTitle(title) }
            .setItems(items.map { it.first }.toTypedArray()) { _, i -> items[i].second() }
            .show()
    }

    /** Monospaced, selectable text on a card. */
    fun code(kit: Kit, text: String, wrap: Boolean = true): View {
        val shown = if (text.length > SHOWN) text.take(SHOWN) + "\n… показано ${SHOWN} из ${text.length} символов, «Копировать» даёт всё" else text
        val view = TextView(kit.context).apply {
            this.text = shown.ifEmpty { "—" }
            typeface = Typeface.MONOSPACE
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setTextColor(kit.palette.text)
            setTextIsSelectable(true)
            setPadding(kit.dp(12), kit.dp(10), kit.dp(12), kit.dp(10))
            setLineSpacing(0f, 1.1f)
        }
        val holder: View = if (wrap) view else HorizontalScrollView(kit.context).apply {
            isHorizontalScrollBarEnabled = false
            addView(view)
        }
        return holder.apply {
            background = kit.rounded(kit.palette.card, 8)
            layoutParams = kit.fullWidth(kit.dp(6))
        }
    }

    /** "key: value" lines, keys in the secondary colour, all selectable. */
    fun pairs(kit: Kit, pairs: List<Pair<String, String>>, highlight: (String) -> Boolean = { false }): View {
        val b = SpannableStringBuilder()
        for ((k, v) in pairs) {
            if (b.isNotEmpty()) b.append('\n')
            val start = b.length
            b.append(k)
            val color = if (highlight(k)) kit.palette.accent else kit.palette.textSecondary
            b.setSpan(ForegroundColorSpan(color), start, b.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (highlight(k)) b.setSpan(StyleSpan(Typeface.BOLD), start, b.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            b.append(": ").append(v)
        }
        return TextView(kit.context).apply {
            text = if (b.isEmpty()) "—" else b
            typeface = Typeface.MONOSPACE
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setTextColor(kit.palette.text)
            setTextIsSelectable(true)
            setPadding(kit.dp(12), kit.dp(10), kit.dp(12), kit.dp(10))
            setLineSpacing(0f, 1.15f)
            background = kit.rounded(kit.palette.card, 8)
            layoutParams = kit.fullWidth(kit.dp(6))
        }
    }

    /** A grey caption over a block. */
    fun caption(kit: Kit, text: String, top: Int = 18) = kit.text(text, Tux.Font.CAPTION_SEMIBOLD, kit.palette.textSecondary).apply {
        setPadding(kit.dp(16), kit.dp(top), kit.dp(16), kit.dp(2))
    }

    /** Buttons side by side, wrapping into rows of [perRow]. */
    fun buttons(kit: Kit, vararg buttons: Pair<String, () -> Unit>, perRow: Int = 3, primaryFirst: Boolean = true): View = kit.vertical().apply {
        layoutParams = kit.fullWidth(kit.dp(12))
        buttons.toList().chunked(perRow).forEachIndexed { r, row ->
            addView(LinearLayout(kit.context).apply {
                row.forEachIndexed { i, (label, action) ->
                    addView(kit.button(label, primary = primaryFirst && r == 0 && i == 0, onClick = action),
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (i > 0) marginStart = kit.dp(8) })
                }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { if (r > 0) topMargin = kit.dp(8) })
        }
    }

    /** A single-line field without the mod's length limits on content. */
    /** [wrap]: one value that wraps onto more lines instead of scrolling sideways; Enter closes the keyboard. */
    fun input(kit: Kit, value: String, hint: String, multi: Boolean = false, wrap: Boolean = false, changed: (String) -> Unit): EditText =
        kit.field(value, hint, 1_000_000, multiLine = multi, minLines = if (multi) 3 else 1, changed = changed).apply {
            typeface = Typeface.MONOSPACE
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            if (multi) maxLines = 18
            if (wrap && !multi) {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                setHorizontallyScrolling(false)
                minLines = 1
                maxLines = 10
                // The view stays multi-line; the keyboard gets a plain text field, so Enter is "done", not a new line.
                setRawInputType(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
                imeOptions = EditorInfo.IME_ACTION_DONE
            }
        }

    /**
     * An editable list of name/value pairs: a row per pair with a remove
     * button, then "add". Edits go straight into [list].
     */
    fun pairEditor(kit: Kit, list: MutableList<Pair<String, String>>, keyHint: String, valueHint: String, changed: () -> Unit = {}): View {
        val box = kit.vertical().apply { layoutParams = kit.fullWidth(kit.dp(6)) }
        fun rebuild() {
            box.removeAllViews()
            list.forEachIndexed { i, (k, v) ->
                box.addView(LinearLayout(kit.context).apply {
                    gravity = Gravity.TOP
                    addView(input(kit, k, keyHint, wrap = true) { list[i] = it to list[i].second; changed() },
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2f))
                    addView(input(kit, v, valueHint, wrap = true) { list[i] = list[i].first to it; changed() },
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 3f).apply { marginStart = kit.dp(6) })
                    addView(kit.icon(Glyph.close(kit.palette.textSecondary), 20).apply {
                        setPadding(kit.dp(6), kit.dp(6), kit.dp(6), kit.dp(6))
                        background = kit.ripple(mask = kit.rounded(0xFFFFFFFF.toInt(), 16))
                        setOnClickListener {
                            list.removeAt(i)
                            changed()
                            rebuild()
                        }
                    }, LinearLayout.LayoutParams(kit.dp(32), kit.dp(32)).apply { marginStart = kit.dp(2) })
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = kit.dp(6) })
            }
            box.addView(kit.button("+ добавить", primary = false) {
                list += "" to ""
                changed()
                rebuild()
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = kit.dp(6) })
        }
        rebuild()
        return box
    }

    fun statusColor(kit: Kit, status: Int, error: Boolean): Int = when {
        error -> 0xFFFE2C55.toInt()
        status == 0 -> kit.palette.textSecondary
        status in 200..299 -> 0xFF20B26C.toInt()
        status in 300..399 -> 0xFFF7B500.toInt()
        else -> 0xFFFE2C55.toInt()
    }
}
