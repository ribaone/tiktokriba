package app.riba.ui

import android.app.Activity
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast

/**
 * A bottom sheet of facts over any TikTok screen: a handle, a title, then
 * sections of rows (icon, name, value). Rows without a value are left out,
 * sections without rows too; a tap on a row copies its value. Subclasses fill
 * it in [fill].
 */
abstract class InfoSheet(protected val activity: Activity) : Dialog(activity) {
    protected val palette: Palette = Palette.ofTheme(activity)
    protected val kit = Kit(activity, palette)
    protected val s: Strings = Strings.of(activity.resources)
    private val content = kit.vertical().apply { setPadding(0, 0, 0, kit.dp(12)) }

    protected abstract fun title(): String

    protected abstract fun fill()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val radius = kit.dp(12).toFloat()
        val root = kit.vertical().apply {
            background = GradientDrawable().apply {
                setColor(palette.background)
                cornerRadii = floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f)
            }
            setPadding(0, kit.dp(8), 0, 0)
            addView(View(activity).apply { background = kit.rounded(palette.divider, 2) },
                LinearLayout.LayoutParams(kit.dp(36), kit.dp(4)).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    bottomMargin = kit.dp(8)
                })
            addView(kit.text(title(), Tux.Font.P1_SEMIBOLD).apply {
                gravity = Gravity.CENTER
                setPadding(kit.dp(16), kit.dp(4), kit.dp(16), kit.dp(8))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(ScrollView(activity).apply {
                isVerticalScrollBarEnabled = false
                addView(content)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            setOnApplyWindowInsetsListener { v, insets ->
                @Suppress("DEPRECATION")
                v.setPadding(0, kit.dp(8), 0, insets.systemWindowInsetBottom)
                insets
            }
        }

        fill()

        setContentView(root)
        window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, (activity.resources.displayMetrics.heightPixels * 0.75).toInt())
            setGravity(Gravity.BOTTOM)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.4f)
            setWindowAnimations(android.R.style.Animation_InputMethod)
        }
    }

    /** Builds the sheet's content again, after more became known. */
    protected fun refill() {
        if (!isShowing) return
        content.removeAllViews()
        fill()
    }

    /** A grey line of text at this point of the sheet (loading, or where something came from). */
    protected fun status(text: String) {
        content.addView(kit.note(text))
    }

    /** A row with [value], or null without one; a tap copies the value. */
    protected fun row(title: String, value: String?, icon: (Int) -> Drawable): View? {
        if (value.isNullOrBlank()) return null
        return kit.row(title, null, icon(palette.text), value = value, end = null) { copy(value) }
    }

    /** A captioned card of the rows that have values, with an optional note under it; nothing when no row has a value. */
    protected fun section(title: String, vararg rows: View?, note: String? = null) {
        val present = rows.filterNotNull()
        if (present.isNotEmpty()) content.addView(kit.group(title, *present.toTypedArray(), note = note))
    }

    protected fun copy(value: String) {
        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("TikTok", value))
        if (Build.VERSION.SDK_INT < 33) Toast.makeText(activity, s.copied, Toast.LENGTH_SHORT).show()
    }
}
