package app.riba.ui

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import app.riba.core.Diary

/**
 * A bottom sheet with a few labelled one-line fields (numbers, as text so that
 * "1.5k" can be typed) and a button that hands back what each holds.
 */
class NumbersSheet private constructor(
    private val activity: Activity,
    private val title: String,
    private val note: String?,
    private val fields: List<Pair<String, String>>,
    private val button: String,
    private val send: (List<String>) -> Unit,
) : Dialog(activity) {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val palette = Palette.ofTheme(activity)
        val kit = Kit(activity, palette)
        val radius = kit.dp(12).toFloat()
        val inputs = fields.map { (label, value) ->
            EditText(activity).apply {
                hint = label
                setText(value)
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                isSingleLine = true
                setTextColor(palette.text)
                setHintTextColor(palette.textSecondary)
                background = kit.rounded(palette.divider, 8)
                setPadding(kit.dp(12), kit.dp(10), kit.dp(12), kit.dp(10))
            }
        }
        val go = kit.button(button) {
            dismiss()
            runCatching { send(inputs.map { it.text.toString().trim() }) }.onFailure { Diary.e("ui", "numbers action failed", it) }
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
                setPadding(0, kit.dp(4), 0, kit.dp(8))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            note?.let {
                addView(kit.text(it, Tux.Font.CAPTION, palette.textSecondary).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, 0, 0, kit.dp(12))
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
            fields.zip(inputs).forEach { (field, input) ->
                addView(kit.text(field.first, Tux.Font.CAPTION, palette.textSecondary).apply { setPadding(kit.dp(4), kit.dp(6), 0, kit.dp(4)) })
                addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
            addView(go, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, kit.dp(44)).apply { topMargin = kit.dp(16) })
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
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            setWindowAnimations(android.R.style.Animation_InputMethod)
        }
    }

    companion object {
        /** [fields]: label and the value it starts with. */
        fun show(activity: Activity, title: String, note: String?, fields: List<Pair<String, String>>, button: String, send: (List<String>) -> Unit) {
            activity.runOnUiThread {
                runCatching { NumbersSheet(activity, title, note, fields, button, send).show() }
                    .onFailure { Diary.e("ui", "could not show a numbers sheet", it) }
            }
        }
    }
}
