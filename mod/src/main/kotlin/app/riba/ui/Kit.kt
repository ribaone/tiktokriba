package app.riba.ui

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Builders for the mod's screens, laid out the way TikTok lays out its
 * settings: grey captions, rows grouped on cards, a leading icon, a chevron.
 * Text is TikTok's own (see [Tux]) when [native]; everything is code, there is
 * no layout xml.
 */
class Kit(val context: Context, val palette: Palette, private val native: Boolean = true) {
    fun dp(value: Float): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, value, context.resources.displayMetrics,
    ).toInt()

    fun dp(value: Int): Int = dp(value.toFloat())

    /** Card corners: Material 3's large ones on the mod's own (not TikTok-measured) screens when a Material scheme is on. */
    val cardRadius: Int get() = if (!native && app.riba.feature.theme.ThemeEngine.schemes != null) 20 else 8

    private val inset get() = palette.inset

    fun text(value: CharSequence, font: Int = Tux.Font.BODY, color: Int = palette.text): TextView =
        Tux.text(context, font, native).apply {
            text = value
            setTextColor(color)
            includeFontPadding = false
        }

    fun vertical(vararg children: View) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        children.forEach(::addView)
    }

    fun ripple(content: Drawable? = null, mask: Drawable = ColorDrawable(0xFFFFFFFF.toInt())): Drawable =
        RippleDrawable(ColorStateList.valueOf(palette.ripple), content, mask)

    fun rounded(color: Int, radiusDp: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
    }

    fun icon(drawable: Drawable, sizeDp: Int = 24) = ImageView(context).apply {
        setImageDrawable(drawable)
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
    }

    fun matchParent(top: Int = 0) = matchWidth(top = top, side = 0)

    private fun matchWidth(top: Int = 0, bottom: Int = 0, side: Int = inset) =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            setMargins(side, top, side, bottom)
        }

    /** A caption and the rows under it, on one card. */
    fun group(title: String?, vararg rows: View, note: String? = null): View = vertical().apply {
        if (title != null) {
            addView(text(title, Tux.Font.CAPTION_SEMIBOLD, palette.textSecondary).apply {
                setPadding(dp(16), dp(20), dp(16), dp(8))
            }, matchWidth())
        } else {
            addView(View(context), LinearLayout.LayoutParams(1, dp(12)))
        }
        val card = vertical().apply {
            background = rounded(palette.card, if (palette.card == palette.background) 0 else cardRadius)
            clipToOutline = true
            rows.forEachIndexed { i, row ->
                if (i > 0) addView(divider())
                addView(row)
            }
        }
        addView(card, matchWidth())
        if (note != null) addView(this@Kit.note(note), matchWidth())
    }

    /** Secondary paragraph under a card. */
    fun note(value: String) = text(value, Tux.Font.CAPTION, palette.textSecondary).apply {
        setPadding(dp(16), dp(8), dp(16), dp(4))
        setLineSpacing(0f, 1.15f)
    }

    /** A settings row: icon, title (and subtitle), then a value and an end glyph. */
    fun row(
        title: String,
        subtitle: String? = null,
        icon: Drawable? = null,
        value: String? = null,
        end: Drawable? = Glyph.chevron(palette.textSecondary),
        onClick: (() -> Unit)? = null,
    ) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(56)
        setPadding(dp(16), dp(12), dp(12), dp(12))
        if (onClick != null) {
            background = ripple()
            isClickable = true
            setOnClickListener { onClick() }
        }
        if (icon != null) {
            addView(this@Kit.icon(icon), LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(12) })
        }
        val labels = vertical(text(title, Tux.Font.BODY)).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            if (subtitle != null) {
                addView(text(subtitle, Tux.Font.CAPTION, palette.textSecondary).apply { setPadding(0, dp(3), 0, 0) })
            }
        }
        addView(labels)
        if (value != null) {
            addView(text(value, Tux.Font.P1, palette.textSecondary).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                maxWidth = dp(170)
                setPadding(dp(8), 0, dp(2), 0)
            })
        }
        if (end != null) addView(this@Kit.icon(end, 20))
    }

    /** A row with TikTok's pill switch on the right; the whole row toggles it. */
    fun toggle(title: String, subtitle: String?, icon: Drawable?, checked: Boolean, onChange: (Boolean) -> Unit): View {
        val pill = Pill(checked)
        return row(title, subtitle, icon, end = null) {
            pill.toggle()
            onChange(pill.on)
        }.apply {
            val m3 = app.riba.feature.theme.ThemeEngine.schemes != null
            addView(pill, LinearLayout.LayoutParams(dp(if (m3) 52 else 44), dp(if (m3) 32 else 26)).apply { marginStart = dp(8) })
        }
    }

    fun divider() = View(context).apply {
        setBackgroundColor(palette.divider)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxOf(1, dp(0.5f))).apply {
            marginStart = dp(52)
        }
    }

    /** Filled button in the accent colour, or a quiet one on the card colour. */
    fun button(label: String, primary: Boolean = true, onClick: () -> Unit) =
        text(label, Tux.Font.P1_SEMIBOLD, if (primary) palette.onAccent else palette.text).apply {
            gravity = Gravity.CENTER
            minHeight = dp(44)
            setPadding(dp(16), 0, dp(16), 0)
            background = ripple(rounded(if (primary) palette.accent else palette.card, 8), rounded(0xFFFFFFFF.toInt(), 8))
            setOnClickListener { onClick() }
        }

    /** One choice of a few, side by side on a pill. */
    fun <T> segments(options: List<Pair<T, String>>, chosen: T, pick: (T) -> Unit) = LinearLayout(context).apply {
        background = rounded(palette.card, 22)
        setPadding(dp(4), dp(4), dp(4), dp(4))
        for ((option, label) in options) {
            val on = option == chosen
            addView(text(label, Tux.Font.P1_SEMIBOLD, if (on) palette.onAccent else palette.text).apply {
                gravity = Gravity.CENTER
                minHeight = dp(38)
                background = if (on) rounded(palette.accent, 19) else ripple(mask = rounded(0xFFFFFFFF.toInt(), 19))
                setOnClickListener { if (!on) pick(option) }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    /** Names side by side, the chosen one underlined, as over the videos in a TikTok profile. */
    fun <T> tabs(options: List<Pair<T, String>>, chosen: T, pick: (T) -> Unit) = vertical().apply {
        addView(LinearLayout(context).apply {
            for ((option, label) in options) {
                val on = option == chosen
                addView(vertical().apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    background = ripple()
                    setOnClickListener { if (!on) pick(option) }
                    addView(text(label, Tux.Font.P1_SEMIBOLD, if (on) palette.text else palette.textSecondary).apply {
                        gravity = Gravity.CENTER
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(42)))
                    addView(View(context).apply { if (on) background = rounded(palette.text, 1) }, LinearLayout.LayoutParams(dp(36), dp(2)))
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
        })
        addView(View(context).apply { setBackgroundColor(palette.divider) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxOf(1, dp(0.5f))))
    }

    /** A small pill: a filter that is on when filled; [opens] has an arrow down, for one that opens a list. */
    fun chip(label: String, on: Boolean, opens: Boolean = false, onClick: () -> Unit) = LinearLayout(context).apply {
        val ink = if (on) palette.background else palette.text
        gravity = Gravity.CENTER_VERTICAL
        background = ripple(rounded(if (on) palette.text else palette.card, 17), rounded(0xFFFFFFFF.toInt(), 17))
        setPadding(dp(14), 0, dp(if (opens) 8 else 14), 0)
        minimumHeight = dp(34)
        setOnClickListener { onClick() }
        addView(text(label, Tux.Font.CAPTION_SEMIBOLD, ink).apply { maxLines = 1 })
        if (opens) addView(icon(Glyph.chevron(ink), 16).apply { rotation = 90f }, LinearLayout.LayoutParams(dp(16), dp(16)).apply { marginStart = dp(2) })
    }

    /** A text field on the card colour, [minLines] tall when [multiLine]. */
    fun field(value: String, hint: String, max: Int, multiLine: Boolean = false, minLines: Int = 5, changed: (String) -> Unit) = EditText(context).apply {
        this.hint = hint
        setText(value)
        setSelection(value.length)
        inputType = if (multiLine) {
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        } else {
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        if (multiLine) {
            this.minLines = minLines
            maxLines = 12
            gravity = Gravity.TOP or Gravity.START
        } else {
            isSingleLine = true
        }
        filters = arrayOf(InputFilter.LengthFilter(max))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        setTextColor(palette.text)
        setHintTextColor(palette.textSecondary)
        background = rounded(palette.card, 12)
        setPadding(dp(14), dp(12), dp(14), dp(12))
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(t: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(t: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(t: Editable?) = changed(t?.toString().orEmpty())
        })
    }

    fun fullWidth(top: Int = 0) = matchWidth(top = top, side = dp(16))

    /** A pill-shaped switch, drawn: the thumb slides, the track takes the accent colour. */
    inner class Pill(initial: Boolean) : View(context) {
        var on = initial
            private set

        /** The "on" colour, when not the screen's accent (previews). */
        var onColor: Int? = null
        private var position = if (initial) 1f else 0f
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rect = RectF()

        fun toggle() {
            on = !on
            ValueAnimator.ofFloat(position, if (on) 1f else 0f).apply {
                duration = 150
                addUpdateListener {
                    position = it.animatedValue as Float
                    invalidate()
                }
            }.start()
        }

        override fun onDraw(canvas: Canvas) {
            val m3 = app.riba.feature.theme.ThemeEngine.schemes
            if (m3 != null && onColor == null) return material(canvas, if (palette.dark) m3.second else m3.first)
            val h = height.toFloat()
            rect.set(0f, 0f, width.toFloat(), h)
            paint.color = blend(Palette.withAlpha(palette.text, 0x29), onColor ?: palette.accent, position)
            canvas.drawRoundRect(rect, h / 2, h / 2, paint)
            val r = h / 2 - dp(2)
            paint.color = 0xFFFFFFFF.toInt()
            canvas.drawCircle(h / 2 + position * (width - h), h / 2, r, paint)
        }

        /**
         * Material 3's switch: an outlined track with a small thumb when off, a
         * filled track with a large thumb and a check when on.
         */
        private fun material(canvas: Canvas, s: app.riba.feature.theme.Scheme) {
            val h = height.toFloat()
            val w = width.toFloat()
            val t = position
            rect.set(0f, 0f, w, h)
            paint.style = Paint.Style.FILL
            paint.color = blend(s.containerHighest, s.primary, t)
            canvas.drawRoundRect(rect, h / 2, h / 2, paint)
            if (t < 1f) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = dp(2).toFloat()
                paint.color = Palette.withAlpha(s.outline, ((1 - t) * 255).toInt())
                rect.inset(dp(1).toFloat(), dp(1).toFloat())
                canvas.drawRoundRect(rect, h / 2, h / 2, paint)
            }
            paint.style = Paint.Style.FILL
            val r = (dp(8) + (dp(12) - dp(8)) * t)
            val cx = h / 2 + t * (w - h)
            paint.color = blend(s.outline, s.onPrimary, t)
            canvas.drawCircle(cx, h / 2, r, paint)
            if (t > 0.5f) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = dp(2).toFloat()
                paint.strokeCap = Paint.Cap.ROUND
                paint.color = Palette.withAlpha(s.onPrimaryContainer, ((t - 0.5f) * 2 * 255).toInt())
                val u = dp(1).toFloat()
                canvas.drawLine(cx - 5 * u, h / 2, cx - 1.5f * u, h / 2 + 3.5f * u, paint)
                canvas.drawLine(cx - 1.5f * u, h / 2 + 3.5f * u, cx + 5 * u, h / 2 - 3.5f * u, paint)
                paint.style = Paint.Style.FILL
            }
        }

        private fun blend(a: Int, b: Int, t: Float): Int {
            fun ch(shift: Int) = (((a shr shift) and 0xFF) * (1 - t) + ((b shr shift) and 0xFF) * t).toInt() shl shift
            return ch(24) or ch(16) or ch(8) or ch(0)
        }
    }
}
