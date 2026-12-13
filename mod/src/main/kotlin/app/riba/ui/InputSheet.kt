package app.riba.ui

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import app.riba.core.Diary

/**
 * A bottom sheet that asks for a line of text: a title, a multi-line field and a
 * button that sends it. Typed text shorter than [minLength] keeps the button off.
 * It starts from [Extra.value]; [Extra.refuse] says what is wrong with a text,
 * which then stays in the field.
 */
class InputSheet private constructor(
    private val activity: Activity,
    private val title: String,
    private val hint: String,
    private val button: String,
    private val minLength: Int,
    private val extra: Extra,
    private val send: (String) -> Unit,
) : Dialog(activity) {
    class Extra(
        val value: String = "",
        val note: String? = null,
        /** Keeps spaces at the ends of the text. */
        val exact: Boolean = false,
        /** One line with the number keyboard. */
        val number: Boolean = false,
        /** With [number]: a minus is allowed. */
        val signed: Boolean = false,
        val max: Int = 0,
        val buttons: List<Sheet.Button> = emptyList(),
        val refuse: (String) -> String? = { null },
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val palette = Palette.ofTheme(activity)
        val kit = Kit(activity, palette)
        val radius = kit.dp(12).toFloat()
        val field = EditText(activity).apply {
            this.hint = this@InputSheet.hint
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            minLines = 3
            maxLines = 8
            if (extra.number) {
                inputType = InputType.TYPE_CLASS_NUMBER or (if (extra.signed) InputType.TYPE_NUMBER_FLAG_SIGNED else 0)
                setSingleLine()
            }
            gravity = Gravity.TOP or Gravity.START
            setTextColor(palette.text)
            setHintTextColor(palette.textSecondary)
            background = kit.rounded(palette.divider, 8)
            setPadding(kit.dp(12), kit.dp(10), kit.dp(12), kit.dp(10))
            if (extra.max > 0) filters = arrayOf(InputFilter.LengthFilter(extra.max))
            setText(extra.value)
            setSelection(text.length)
        }
        val problem = kit.text("", Tux.Font.CAPTION, Palette.PINK).apply { visibility = View.GONE }
        val go = kit.button(button) {
            val text = field.text.toString().let { if (extra.exact) it else it.trim() }
            if (text.trim().length < minLength) return@button
            extra.refuse(text)?.let {
                problem.text = it
                problem.visibility = View.VISIBLE
                return@button
            }
            dismiss()
            runCatching { send(text) }.onFailure { Diary.e("ui", "input action failed", it) }
        }
        val root = kit.vertical().apply {
            background = GradientDrawable().apply {
                setColor(palette.card)
                cornerRadii = floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f)
            }
            setPadding(kit.dp(16), kit.dp(8), kit.dp(16), kit.dp(16))
            addView(View(activity).apply { background = kit.rounded(palette.divider, 2) },
                LinearLayout.LayoutParams(kit.dp(36), kit.dp(4)).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    bottomMargin = kit.dp(8)
                })
            addView(kit.text(title, Tux.Font.P1_SEMIBOLD).apply {
                gravity = Gravity.CENTER
                setPadding(0, kit.dp(4), 0, kit.dp(12))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            if (extra.note != null) {
                addView(kit.text(extra.note, Tux.Font.CAPTION, palette.textSecondary).apply {
                    maxLines = 8
                    ellipsize = TextUtils.TruncateAt.END
                    setLineSpacing(0f, 1.15f)
                    setPadding(0, 0, 0, kit.dp(10))
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
            addView(field, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(problem, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = kit.dp(8) })
            addView(go, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, kit.dp(44)).apply { topMargin = kit.dp(12) })
            for (more in extra.buttons) {
                addView(kit.button(more.label, more.primary) {
                    dismiss()
                    runCatching(more.action).onFailure { Diary.e("ui", "input button failed", it) }
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, kit.dp(44)).apply { topMargin = kit.dp(8) })
            }
            setOnApplyWindowInsetsListener { v, insets ->
                @Suppress("DEPRECATION")
                v.setPadding(kit.dp(16), kit.dp(8), kit.dp(16), kit.dp(16) + insets.systemWindowInsetBottom)
                insets
            }
        }
        setContentView(root)
        window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.4f)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
            setWindowAnimations(android.R.style.Animation_InputMethod)
        }
        field.requestFocus()
    }

    companion object {
        fun show(activity: Activity, title: String, hint: String, button: String, minLength: Int = 1, extra: Extra = Extra(), send: (String) -> Unit) {
            activity.runOnUiThread {
                runCatching { InputSheet(activity, title, hint, button, minLength, extra, send).show() }
                    .onFailure { Diary.e("ui", "could not show an input sheet", it) }
            }
        }
    }
}
