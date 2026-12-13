package app.riba.feature.server

import android.graphics.Color
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.PorterDuff
import android.graphics.Shader
import android.os.Build
import android.os.SystemClock
import android.text.Spannable
import android.text.Spanned
import android.text.TextPaint
import android.text.style.CharacterStyle
import android.text.style.UpdateAppearance
import android.view.Choreographer
import android.widget.TextView
import app.riba.core.Prefs
import java.util.WeakHashMap
import kotlin.math.PI
import kotlin.math.sin

/**
 * A name drawn the way its owner chose on the Riba server (Profiles.NameStyle):
 * in one colour or a gradient, with a glow, and moving. It is a span over the
 * name in TikTok's own view, so the name keeps its font, size and place.
 *
 * Moving names are redrawn about 30 times a second while they are on screen,
 * all by one frame callback that stops when none is shown; with
 * Prefs.styleMotion off they are drawn still. A TextView with an Editor
 * (selectable or editable text) draws its text from cached blocks that
 * invalidate() alone does not redraw: those blocks are marked dirty first.
 */
object NameStyles {
    /** How long one round of each movement takes. */
    private const val FLOW_MS = 2600L
    private const val SHIMMER_MS = 2400L
    private const val PULSE_MS = 1800L
    private const val RAINBOW_MS = 4000L

    /**
     * The style over a name [width] pixels wide, drawn where TikTok draws names
     * in [ink] (its colours are made readable there: Contrast). [motion]: off,
     * the name is drawn still. [left]: where the name starts in its view's text
     * layout (a centred title starts further in), set once the view is laid
     * out; the gradient is placed from there.
     */
    class Span(
        val style: Profiles.NameStyle, private val width: Float, private val ink: Int = Color.WHITE, motion: Boolean = true,
    ) : CharacterStyle(), UpdateAppearance {
        var left = 0f
        private val animation = if (motion) style.animation else "none"
        private val matrix = Matrix()
        // One colour flowing runs between it and a lighter shade of it.
        private val chosen: IntArray = style.colors.let {
            if (it.size > 1) it.toIntArray() else intArrayOf(it[0], if (animation == "flow") lighter(it[0]) else it[0])
        }
        private val graded = style.colors.size > 1 || animation == "flow"
        private var colors = readable(chosen)
        private var gradient: LinearGradient? = if (graded) gradient(colors, width.coerceAtLeast(1f)) else null
        /** The rainbow's turn last drawn, in steps of 4°. */
        private var turn = -1
        private val shine: LinearGradient? = if (animation == "shimmer") LinearGradient(
            0f, 0f, width.coerceAtLeast(1f) * 0.4f, 0f,
            intArrayOf(0x00FFFFFF, 0xCCFFFFFF.toInt(), 0x00FFFFFF), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP,
        ) else null
        private val composed: Shader? =
            if (shine != null && Build.VERSION.SDK_INT >= 28) ComposeShader(gradient ?: solid(colors[0]), shine, PorterDuff.Mode.SRC_ATOP) else null

        val moves get() = animation != "none"

        private fun readable(colors: IntArray) = IntArray(colors.size) { Contrast.readable(colors[it], ink) }

        override fun updateDrawState(tp: TextPaint) {
            val now = SystemClock.uptimeMillis()
            if (animation == "rainbow") {
                // The colours go round the colour wheel together, keeping their distance on it.
                val step = ((now % RAINBOW_MS) * 90 / RAINBOW_MS).toInt()
                if (step != turn) {
                    turn = step
                    colors = readable(IntArray(chosen.size) { turned(chosen[it], step * 4f) })
                    gradient = if (graded) gradient(colors, width.coerceAtLeast(1f)) else null
                }
            }
            val base = gradient
            if (base != null) {
                // Flowing, the colours run along the name and come back round (the gradient mirrors, so no seam).
                val shift = if (animation == "flow") (now % FLOW_MS) / FLOW_MS.toFloat() * width * 2 else 0f
                matrix.setTranslate(left + shift, 0f)
                base.setLocalMatrix(matrix)
            }
            if (composed != null && shine != null) {
                // The light crosses the name, then waits a little off its end before coming again.
                val t = (now % SHIMMER_MS) / SHIMMER_MS.toFloat()
                matrix.setTranslate(left - width * 0.4f + t * width * 1.8f, 0f)
                shine.setLocalMatrix(matrix)
                tp.shader = composed
            } else if (base != null) {
                tp.shader = base
            } else {
                tp.shader = null
            }
            // A shader is drawn through the paint's alpha: opaque, whatever grey TikTok drew the name in.
            tp.color = if (tp.shader != null) Color.WHITE else colors[0]
            // Pulsing drawn still keeps a steady glow.
            val glows = style.glow || style.animation == "pulse"
            if (glows) {
                val strength = if (animation == "pulse") (0.55f + 0.45f * sin(2 * PI * (now % PULSE_MS) / PULSE_MS).toFloat()) else 1f
                val radius = tp.textSize * 0.28f * strength.coerceAtLeast(0.15f)
                val alpha = (if (style.glow) 0xD0 else 0x90) * strength
                tp.setShadowLayer(radius, 0f, 0f, (colors[0] and 0xFFFFFF) or (alpha.toInt().coerceIn(0, 255) shl 24))
            }
        }

        private fun gradient(colors: IntArray, width: Float) = LinearGradient(0f, 0f, width, 0f, colors, null, Shader.TileMode.MIRROR)

        private fun solid(color: Int) = LinearGradient(0f, 0f, 1f, 0f, color, color, Shader.TileMode.CLAMP)
    }

    /** [color] turned [degrees] round the colour wheel; greys get colour first, or they would stay grey. */
    private fun turned(color: Int, degrees: Float): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(color, hsv)
        hsv[0] = (hsv[0] + degrees) % 360f
        if (hsv[1] < 0.35f) {
            hsv[1] = 0.75f
            hsv[2] = maxOf(hsv[2], 0.85f)
        }
        return Color.HSVToColor(hsv)
    }

    private fun lighter(color: Int): Int {
        fun ch(shift: Int) = ((color shr shift) and 0xFF).let { it + (255 - it) * 45 / 100 } shl shift
        return (0xFF shl 24) or ch(16) or ch(8) or ch(0)
    }

    /**
     * Puts [style] over the first [length] characters of [text] (the name),
     * replacing a style put there before. [label] measures the name, and its
     * text colour tells what background it is on. [motion]: whether it moves.
     */
    fun paint(text: Spannable, length: Int, style: Profiles.NameStyle?, label: TextView, motion: Boolean = Prefs.styleMotion) {
        text.getSpans(0, text.length, Span::class.java).forEach(text::removeSpan)
        if (style == null || length <= 0) return
        val width = label.paint.measureText(text, 0, length)
        val span = Span(style, width, label.currentTextColor, motion)
        text.setSpan(span, 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        label.post { place(label) }
        if (span.moves) animate(label)
    }

    /** [text] without our style. */
    fun strip(text: CharSequence): CharSequence {
        if (text !is Spanned || text.getSpans(0, text.length, Span::class.java).isEmpty()) return text
        val copy = android.text.SpannableStringBuilder(text)
        copy.getSpans(0, copy.length, Span::class.java).forEach(copy::removeSpan)
        return copy
    }

    /** The gradient starts where the name does in [label]'s layout. */
    fun place(label: TextView) {
        val text = label.text as? Spanned ?: return
        val layout = label.layout ?: return
        text.getSpans(0, text.length, Span::class.java).forEach { span ->
            span.left = layout.getPrimaryHorizontal(text.getSpanStart(span))
        }
        label.invalidate()
    }

    /** Views with a moving name, redrawn on each tick while any is shown. */
    private val moving = WeakHashMap<TextView, Unit>()
    private var ticking = false
    private var skip = false

    private val tick = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            skip = !skip
            var any = false
            for (view in moving.keys.toList()) {
                val spans = (view.text as? Spanned)?.let { it.getSpans(0, it.length, Span::class.java) }
                if (spans.isNullOrEmpty() || spans.none { it.moves }) {
                    moving.remove(view)
                    continue
                }
                if (!view.isAttachedToWindow) continue
                any = true
                if (!skip && view.isShown) redraw(view, spans)
            }
            ticking = any
            if (any) Choreographer.getInstance().postFrameCallback(this)
        }
    }

    private val editorField by lazy { runCatching { TextView::class.java.getDeclaredField("mEditor").apply { isAccessible = true } }.getOrNull() }
    private var dirtyBlocks: java.lang.reflect.Method? = null
    private var noDirtyBlocks = false

    /**
     * Draws [view] again with its name's next look. With an Editor the text's
     * cached blocks are marked dirty (Editor.invalidateTextDisplayList, hidden);
     * failing that, setting the spans again makes TextView do it itself.
     */
    private fun redraw(view: TextView, spans: Array<Span>) {
        val editor = runCatching { editorField?.get(view) }.getOrNull()
        if (editor != null) {
            val dirty = dirtyBlocks ?: if (noDirtyBlocks) null else runCatching {
                editor.javaClass.getDeclaredMethod("invalidateTextDisplayList").apply { isAccessible = true }
            }.getOrNull().also { dirtyBlocks = it; noDirtyBlocks = it == null }
            val done = dirty != null && runCatching { dirty.invoke(editor) }.isSuccess
            if (!done) (view.text as? Spannable)?.let { text ->
                for (span in spans) {
                    val start = text.getSpanStart(span)
                    if (start >= 0) text.setSpan(span, start, text.getSpanEnd(span), text.getSpanFlags(span))
                }
            }
        }
        view.invalidate()
    }

    /** Keeps [label] redrawn while its name moves. Main thread. */
    fun animate(label: TextView) {
        if (app.riba.BuildConfig.DEV && !moving.containsKey(label)) app.riba.core.Diary.i(
            "namestyles", "moving name in ${label.javaClass.name}: layout ${label.layout?.javaClass?.simpleName}, " +
                "editor ${runCatching { editorField?.get(label) != null }.getOrNull()}, attached ${label.isAttachedToWindow}",
        )
        moving[label] = Unit
        if (!ticking) {
            ticking = true
            Choreographer.getInstance().postFrameCallback(tick)
        }
        // A view that comes back on screen (a list scrolled back) starts the ticks again.
        if (label.getTag(WATCHED) != true) {
            label.setTag(WATCHED, true)
            label.addOnAttachStateChangeListener(object : android.view.View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: android.view.View) {
                    if (moving.containsKey(label) && !ticking) {
                        ticking = true
                        Choreographer.getInstance().postFrameCallback(tick)
                    }
                }

                override fun onViewDetachedFromWindow(v: android.view.View) {}
            })
        }
    }

    private const val WATCHED = 0x52494e53 // "RINS": the view has our attach listener
}
