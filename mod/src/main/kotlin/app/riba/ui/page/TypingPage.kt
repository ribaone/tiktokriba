package app.riba.ui.page

import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.SeekBar
import app.riba.core.Prefs
import app.riba.feature.text.TypingAnim
import app.riba.ui.Glyph
import app.riba.ui.Page
import app.riba.ui.RibaScreen
import app.riba.ui.Strings
import app.riba.ui.Tux
import kotlin.math.roundToInt

/**
 * How letters appear while typing (TypingAnim): none, a ready-made style, or
 * the user's own, set up with sliders. A field at the top tries the chosen
 * style at once: the animation reads the setting on every letter.
 */
class TypingPage : Page() {
    override fun title(strings: Strings) = strings.typing

    /** What was typed in the try-it field, kept across rebuilds. */
    private var typed = ""

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        val root = kit.vertical()
        screen.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)

        val field = EditText(screen.activity).apply {
            hint = s.typingTry
            setText(typed)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            isSingleLine = true
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(p.text)
            setHintTextColor(p.textSecondary)
            background = kit.rounded(p.card, 12)
            minHeight = kit.dp(64)
            setPadding(kit.dp(12), kit.dp(12), kit.dp(12), kit.dp(12))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(text: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(text: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(text: Editable?) {
                    typed = text?.toString().orEmpty()
                }
            })
        }
        root.addView(kit.text(s.typingTrySection, Tux.Font.CAPTION, p.textSecondary).apply {
            setPadding(kit.dp(32), kit.dp(16), kit.dp(16), kit.dp(8))
        })
        root.addView(field, kit.fullWidth())

        val chosen = Prefs.typingAnim
        fun choose(id: String) {
            if (id == Prefs.typingAnim) return
            Prefs.typingAnim = id
            screen.refresh()
        }
        fun mark(on: Boolean) = if (on) Glyph.check(p.accent) else null
        val rows = mutableListOf<View>()
        rows += kit.row(s.typingOff, end = mark(chosen == TypingAnim.OFF)) { choose(TypingAnim.OFF) }
        for ((id, _) in TypingAnim.PRESETS) rows += kit.row(s.typingStyle(id), end = mark(chosen == id)) { choose(id) }
        rows += kit.row(s.typingCustom, s.typingCustomHint, end = mark(chosen == TypingAnim.CUSTOM)) { choose(TypingAnim.CUSTOM) }
        root.addView(kit.group(s.typingStyles, *rows.toTypedArray(), note = s.typingNote))

        if (chosen == TypingAnim.CUSTOM) root.addView(custom(screen))
        return root
    }

    /** The sliders of the user's own style; each change is saved at once. */
    private fun custom(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        var style = TypingAnim.custom()
        fun save(next: TypingAnim.Style) {
            style = next
            Prefs.typingCustom = next.encode()
        }

        /** A labelled slider over [min]..[max], starting at [value]; [shown] writes the value for people. */
        fun slider(title: String, min: Int, max: Int, value: Int, shown: (Int) -> String, set: (Int) -> Unit): View {
            val label = kit.text(shown(value), Tux.Font.P1, p.textSecondary)
            val bar = SeekBar(screen.activity).apply {
                this.max = max - min
                progress = value.coerceIn(min, max) - min
                progressTintList = android.content.res.ColorStateList.valueOf(p.accent)
                thumbTintList = android.content.res.ColorStateList.valueOf(p.accent)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                        label.text = shown(progress + min)
                        if (fromUser) set(progress + min)
                    }
                    override fun onStartTrackingTouch(bar: SeekBar) {}
                    override fun onStopTrackingTouch(bar: SeekBar) {}
                })
            }
            return kit.vertical().apply {
                setPadding(kit.dp(16), kit.dp(12), kit.dp(16), kit.dp(8))
                addView(LinearLayout(screen.activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    addView(kit.text(title, Tux.Font.BODY), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                    addView(label)
                })
                addView(bar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = kit.dp(4) })
            }
        }

        val percent = { v: Int -> "$v%" }
        val signed = { v: Int -> if (v > 0) "+$v%" else "$v%" }
        val rows = mutableListOf<View>()
        rows += slider(s.typingDuration, TypingAnim.MIN_DURATION / 10, TypingAnim.MAX_DURATION / 10, style.duration / 10, { "${it * 10} ${s.typingMs}" }) {
            save(style.copy(duration = it * 10))
        }
        rows += slider(s.typingRise, -150, 150, (style.rise * 100).roundToInt(), signed) { save(style.copy(rise = it / 100f)) }
        rows += slider(s.typingScale, 0, 300, (style.scale * 100).roundToInt(), percent) { save(style.copy(scale = it / 100f)) }
        rows += slider(s.typingTurn, -360, 360, style.turn.roundToInt(), { "$it°" }) { save(style.copy(turn = it.toFloat())) }
        rows += slider(s.typingAlpha, 0, 100, (style.alpha * 100).roundToInt(), percent) { save(style.copy(alpha = it / 100f)) }
        rows += kit.row(s.typingEase, value = s.typingEaseName(style.ease)) {
            val all = TypingAnim.EASES
            save(style.copy(ease = all[(all.indexOf(style.ease) + 1) % all.size]))
            screen.refresh()
        }
        rows += kit.row(s.typingReset, end = null) {
            save(TypingAnim.DEFAULT_CUSTOM)
            screen.refresh()
        }
        return kit.group(s.typingCustomSection, *rows.toTypedArray())
    }
}
