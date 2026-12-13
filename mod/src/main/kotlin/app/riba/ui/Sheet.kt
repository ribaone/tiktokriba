package app.riba.ui

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import app.riba.core.Diary

/**
 * A bottom sheet in TikTok's type and the current theme's colours: an
 * optional [header] (a picture, a name), a title, a text, choices grouped on
 * rounded cards (each with its icon in a tinted circle), and pill buttons.
 */
class Sheet private constructor(
    private val activity: Activity,
    private val title: String?,
    private val groups: List<Group>,
    private val body: String? = null,
    private val buttons: List<Button> = emptyList(),
    private val header: ((Kit) -> View)? = null,
) : Dialog(activity) {
    class Option(val title: String, val subtitle: String?, val icon: (Int) -> Drawable, val danger: Boolean = false, val action: () -> Unit)

    /** Choices on one card, under an optional caption. */
    class Group(val title: String?, val options: List<Option>)

    /** A full-width button under the choices: filled in the accent colour when [primary]. */
    class Button(val label: String, val primary: Boolean = false, val action: () -> Unit = {})

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val palette = Palette.ofTheme(activity)
        val kit = Kit(activity, palette)
        val radius = kit.dp(24).toFloat()
        val surface = blend(palette.card, palette.text, if (palette.dark) 0.08f else 0.05f)

        val root = kit.vertical().apply {
            background = GradientDrawable().apply {
                setColor(palette.card)
                cornerRadii = floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f)
            }
            // The grab handle.
            addView(View(activity).apply { background = kit.rounded(palette.divider, 2) },
                LinearLayout.LayoutParams(kit.dp(36), kit.dp(4)).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    topMargin = kit.dp(10)
                    bottomMargin = kit.dp(10)
                })
            header?.let { addView(it(kit), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)) }
            if (title != null) {
                addView(kit.text(title, Tux.Font.TITLE).apply {
                    gravity = Gravity.CENTER
                    setPadding(kit.dp(20), kit.dp(4), kit.dp(20), kit.dp(10))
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
                        gravity = if (header != null || title != null) Gravity.CENTER_HORIZONTAL else Gravity.START
                        setPadding(kit.dp(24), 0, kit.dp(24), kit.dp(12))
                        setLineSpacing(0f, 1.2f)
                        setTextIsSelectable(true)
                    })
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
            for (group in groups) {
                if (group.options.isEmpty()) continue
                if (group.title != null) {
                    addView(kit.text(group.title, Tux.Font.CAPTION_SEMIBOLD, palette.textSecondary).apply {
                        setPadding(kit.dp(28), kit.dp(8), kit.dp(28), kit.dp(6))
                    })
                }
                val card = kit.vertical().apply {
                    background = kit.rounded(surface, 16)
                    clipToOutline = true
                }
                group.options.forEachIndexed { i, option ->
                    if (i > 0) card.addView(View(activity).apply { setBackgroundColor(palette.divider) },
                        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxOf(1, kit.dp(0.5f))).apply { marginStart = kit.dp(64) })
                    card.addView(row(kit, palette, option))
                }
                addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    setMargins(kit.dp(12), 0, kit.dp(12), kit.dp(10))
                })
            }
            buttons.forEachIndexed { i, button ->
                addView(pill(kit, palette, surface, button), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, kit.dp(48)).apply {
                    setMargins(kit.dp(16), kit.dp(if (i == 0) 6 else 8), kit.dp(16), 0)
                })
            }
            setOnApplyWindowInsetsListener { v, insets ->
                @Suppress("DEPRECATION")
                v.setPadding(0, 0, 0, kit.dp(16) + insets.systemWindowInsetBottom)
                insets
            }
        }
        setContentView(root)
        window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.45f)
            setWindowAnimations(android.R.style.Animation_InputMethod)
        }
    }

    private fun row(kit: Kit, palette: Palette, option: Option) = LinearLayout(activity).apply {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = kit.dp(60)
        setPadding(kit.dp(14), kit.dp(10), kit.dp(14), kit.dp(10))
        background = kit.ripple()
        setOnClickListener {
            dismiss()
            runCatching(option.action).onFailure { Diary.e("ui", "sheet action failed", it) }
        }
        val tint = if (option.danger) Palette.PINK else palette.accent
        addView(FrameLayout(activity).apply {
            background = kit.rounded(withAlpha(tint, 0x26), 18)
            addView(ImageView(activity).apply { setImageDrawable(option.icon(tint)) },
                FrameLayout.LayoutParams(kit.dp(20), kit.dp(20), Gravity.CENTER))
        }, LinearLayout.LayoutParams(kit.dp(36), kit.dp(36)).apply { marginEnd = kit.dp(14) })
        addView(kit.vertical(kit.text(option.title, Tux.Font.P1_SEMIBOLD, if (option.danger) Palette.PINK else palette.text).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }).apply {
            if (option.subtitle != null) addView(kit.text(option.subtitle, Tux.Font.CAPTION, palette.textSecondary).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, kit.dp(2), 0, 0)
            })
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    }

    private fun pill(kit: Kit, palette: Palette, surface: Int, button: Button) =
        kit.text(button.label, Tux.Font.P1_SEMIBOLD, if (button.primary) palette.onAccent else palette.text).apply {
            gravity = Gravity.CENTER
            setPadding(kit.dp(16), 0, kit.dp(16), 0)
            background = kit.ripple(kit.rounded(if (button.primary) palette.accent else surface, 24), kit.rounded(0xFFFFFFFF.toInt(), 24))
            setOnClickListener {
                dismiss()
                runCatching(button.action).onFailure { Diary.e("ui", "sheet button failed", it) }
            }
        }

    companion object {
        fun show(activity: Activity, title: String?, options: List<Option>, body: String? = null, buttons: List<Button> = emptyList()) =
            show(activity, title, listOf(Group(null, options)), body, buttons, null)

        fun show(
            activity: Activity,
            title: String?,
            groups: List<Group>,
            body: String?,
            buttons: List<Button>,
            header: ((Kit) -> View)?,
        ) {
            activity.runOnUiThread {
                runCatching { Sheet(activity, title, groups, body, buttons, header).show() }
                    .onFailure { Diary.e("ui", "could not show a sheet", it) }
            }
        }

        fun withAlpha(color: Int, alpha: Int) = (color and 0x00FFFFFF) or (alpha shl 24)

        fun blend(base: Int, over: Int, amount: Float): Int {
            fun ch(shift: Int) = (((base shr shift) and 0xFF) * (1 - amount) + ((over shr shift) and 0xFF) * amount).toInt() and 0xFF
            return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
        }
    }
}
