package app.riba.ui

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import app.riba.core.Diary

/** A bottom sheet of choices, in TikTok's type and the current theme's colours. */
class Sheet private constructor(
    private val activity: Activity,
    private val title: String?,
    private val options: List<Option>,
    private val body: String? = null,
    private val buttons: List<Button> = emptyList(),
) : Dialog(activity) {
    class Option(val title: String, val subtitle: String?, val icon: (Int) -> Drawable, val action: () -> Unit)

    /** A full-width button under the choices: filled in the accent colour when [primary]. */
    class Button(val label: String, val primary: Boolean = false, val action: () -> Unit = {})

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val palette = Palette.ofTheme(activity)
        val kit = Kit(activity, palette)
        val radius = kit.dp(12).toFloat()

        val root = kit.vertical().apply {
            background = GradientDrawable().apply {
                setColor(palette.card)
                cornerRadii = floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f)
            }
            setPadding(0, kit.dp(8), 0, kit.dp(8))
            // The grab handle.
            addView(View(activity).apply { background = kit.rounded(palette.divider, 2) },
                LinearLayout.LayoutParams(kit.dp(36), kit.dp(4)).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    bottomMargin = kit.dp(8)
                })
            if (title != null) {
                addView(kit.text(title, Tux.Font.P1_SEMIBOLD).apply {
                    gravity = Gravity.CENTER
                    setPadding(kit.dp(16), kit.dp(4), kit.dp(16), kit.dp(12))
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
            if (body != null) {
                // Long text scrolls within half the screen; the choices stay in view.
                val cap = activity.resources.displayMetrics.heightPixels / 2
                addView(object : android.widget.ScrollView(activity) {
                    override fun onMeasure(widthSpec: Int, heightSpec: Int) =
                        super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(cap, MeasureSpec.AT_MOST))
                }.apply {
                    addView(kit.text(body, Tux.Font.P1, palette.textSecondary).apply {
                        setPadding(kit.dp(16), 0, kit.dp(16), kit.dp(12))
                        setLineSpacing(0f, 1.15f)
                        setTextIsSelectable(true)
                    })
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
            for (option in options) {
                addView(kit.row(option.title, option.subtitle, option.icon(palette.text), end = null) {
                    dismiss()
                    runCatching(option.action).onFailure { Diary.e("ui", "sheet action failed", it) }
                })
            }
            buttons.forEachIndexed { i, button ->
                addView(kit.button(button.label, button.primary) {
                    dismiss()
                    runCatching(button.action).onFailure { Diary.e("ui", "sheet button failed", it) }
                }, kit.fullWidth(top = kit.dp(if (i == 0) 4 else 8)).apply { if (i == buttons.lastIndex) bottomMargin = kit.dp(8) })
            }
            setOnApplyWindowInsetsListener { v, insets ->
                @Suppress("DEPRECATION")
                v.setPadding(0, kit.dp(8), 0, kit.dp(8) + insets.systemWindowInsetBottom)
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
            setWindowAnimations(android.R.style.Animation_InputMethod)
        }
    }

    companion object {
        fun show(activity: Activity, title: String?, options: List<Option>, body: String? = null, buttons: List<Button> = emptyList()) {
            activity.runOnUiThread {
                runCatching { Sheet(activity, title, options, body, buttons).show() }
                    .onFailure { Diary.e("ui", "could not show a sheet", it) }
            }
        }
    }
}
