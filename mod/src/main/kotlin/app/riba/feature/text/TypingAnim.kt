package app.riba.feature.text

import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.text.Editable
import android.text.Spannable
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.ReplacementSpan
import android.util.AttributeSet
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.BounceInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.Interpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.EditText
import android.widget.TextView
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Prefs
import app.riba.feature.Feature
import app.riba.hook.Hooks
import java.lang.ref.WeakReference
import kotlin.math.roundToInt

/**
 * Letters typed into any text field (TikTok's comments, messages, search, and
 * the mod's own fields) appear with a short animation: fading in, rising,
 * popping and so on, or the user's own mix ([Style]). Each new letter gets a
 * [Letter] span that draws it moved, scaled, turned and faded, while it keeps
 * its real width, so the text around it does not jump. The span is set again
 * on each frame, which is what makes TextView redraw that part of its cached
 * text, and is taken off when the animation ends.
 *
 * Only what the user types is animated: the field has focus and the change is
 * a few letters (a paste or a draft put back by TikTok is not). The keyboard
 * often replaces the whole word it is composing; only the part that differs
 * from the word before counts as new. Scripts whose letters join or change
 * shape next to each other (Arabic, Indic) are left alone, as are emoji,
 * which other spans draw.
 */
object TypingAnim : Feature {
    override val id = "typinganim"

    /** At most this many new letters at once count as typing. */
    private const val MAX_TYPED = 12

    /**
     * One way letters appear. [rise] is how far below their place they start,
     * in text heights (negative: above); [scale] and [alpha] are where size and
     * opacity start (1 = normal); [turn] is the starting angle in degrees.
     */
    data class Style(val duration: Int, val rise: Float, val scale: Float, val turn: Float, val alpha: Float, val ease: String) {
        fun encode() = "$duration,${(rise * 100).roundToInt()},${(scale * 100).roundToInt()},${turn.roundToInt()},${(alpha * 100).roundToInt()},$ease"

        fun interpolator(): Interpolator = when (ease) {
            EASE_OVERSHOOT -> OvershootInterpolator(2.2f)
            EASE_BOUNCE -> BounceInterpolator()
            EASE_LINEAR -> LinearInterpolator()
            EASE_SMOOTH -> AccelerateDecelerateInterpolator()
            else -> DecelerateInterpolator(1.6f)
        }

        companion object {
            fun decode(value: String): Style? {
                val parts = value.split(',')
                if (parts.size != 6) return null
                val n = parts.take(5).map { it.toIntOrNull() ?: return null }
                return Style(
                    n[0].coerceIn(MIN_DURATION, MAX_DURATION), n[1].coerceIn(-150, 150) / 100f, n[2].coerceIn(0, 300) / 100f,
                    n[3].coerceIn(-360, 360).toFloat(), n[4].coerceIn(0, 100) / 100f, parts[5].takeIf { it in EASES } ?: EASE_SOFT,
                )
            }
        }
    }

    const val OFF = "off"
    const val CUSTOM = "custom"
    const val MIN_DURATION = 80
    const val MAX_DURATION = 1200
    const val EASE_SOFT = "soft"
    const val EASE_SMOOTH = "smooth"
    const val EASE_OVERSHOOT = "overshoot"
    const val EASE_BOUNCE = "bounce"
    const val EASE_LINEAR = "linear"
    val EASES = listOf(EASE_SOFT, EASE_SMOOTH, EASE_OVERSHOOT, EASE_BOUNCE, EASE_LINEAR)

    /** The ready-made styles, in the order the settings list them. */
    val PRESETS: List<Pair<String, Style>> = listOf(
        "fade" to Style(220, 0f, 1f, 0f, 0f, EASE_SOFT),
        "rise" to Style(260, 0.45f, 1f, 0f, 0f, EASE_SOFT),
        "drop" to Style(420, -0.6f, 1f, 0f, 0.2f, EASE_BOUNCE),
        "pop" to Style(320, 0f, 0.2f, 0f, 0f, EASE_OVERSHOOT),
        "zoom" to Style(240, 0f, 2.2f, 0f, 0f, EASE_SOFT),
        "spin" to Style(380, 0f, 0.3f, -180f, 0f, EASE_SOFT),
        "jelly" to Style(360, 0.25f, 0.6f, 12f, 0.3f, EASE_OVERSHOOT),
    )

    /** What the user made, or a starting point for it. */
    val DEFAULT_CUSTOM = Style(300, 0.6f, 0.5f, -20f, 0f, EASE_OVERSHOOT)

    fun custom(): Style = Style.decode(Prefs.typingCustom) ?: DEFAULT_CUSTOM

    /** The style chosen now, or null when letters just appear. */
    fun current(): Style? = when (val id = Prefs.typingAnim) {
        OFF -> null
        CUSTOM -> custom()
        else -> PRESETS.firstOrNull { it.first == id }?.second
    }

    override fun wants(env: Env) = env.isMainProcess

    override fun install(env: Env): Boolean {
        // Every EditText constructor ends in this one, TikTok's subclasses included.
        val init = runCatching {
            EditText::class.java.getDeclaredConstructor(android.content.Context::class.java, AttributeSet::class.java, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
        }.getOrNull() ?: return false.also { Diary.w(id, "no EditText constructor") }
        return Hooks.after(init) { call ->
            val field = call.thisObject as? EditText ?: return@after
            runCatching { field.addTextChangedListener(Watcher(field)) }.onFailure { Diary.w(id, "could not watch a field", it) }
        } != null
    }

    /** Finds the letters each change adds and gives them a [Letter]. */
    private class Watcher(field: TextView) : TextWatcher {
        private val view = WeakReference(field)
        private var old: String = ""
        private var from = -1
        private var to = -1

        override fun beforeTextChanged(text: CharSequence?, start: Int, count: Int, after: Int) {
            from = -1
            old = ""
            if (after == 0 || after > MAX_TYPED + count || text == null) return
            old = if (count in 1..64) text.subSequence(start, start + count).toString() else ""
        }

        override fun onTextChanged(text: CharSequence?, start: Int, before: Int, count: Int) {
            from = -1
            if (count == 0 || text == null) return
            val field = view.get() ?: return
            if (!field.hasFocus() || current() == null) return
            val now = text.subSequence(start, start + count)
            var same = 0
            while (same < old.length && same < now.length && old[same] == now[same]) same++
            if (count - same !in 1..MAX_TYPED) return
            from = start + same
            to = start + count
        }

        override fun afterTextChanged(text: Editable?) {
            val field = view.get()
            if (from < 0 || text == null || field == null || to > text.length) return
            val style = current() ?: return
            val begin = from
            from = -1
            val started = SystemClock.uptimeMillis()
            var added = false
            var i = begin
            while (i < to) {
                val c = text[i]
                val next = i + 1
                if (animatable(c) && text.getSpans(i, next, ReplacementSpan::class.java).isEmpty() &&
                    text.getSpans(i, next, android.text.style.ImageSpan::class.java).isEmpty()) {
                    text.setSpan(Letter(style, started), i, next, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    added = true
                }
                i = next
            }
            if (added) Ticker.start(field, text)
        }
    }

    /** Letters drawn on their own without changing how the text looks next to them. */
    private fun animatable(c: Char): Boolean {
        if (c.isSurrogate() || c.isWhitespace() || c.isISOControl()) return false
        return when (Character.UnicodeScript.of(c.code)) {
            Character.UnicodeScript.LATIN, Character.UnicodeScript.CYRILLIC, Character.UnicodeScript.GREEK,
            Character.UnicodeScript.COMMON, Character.UnicodeScript.ARMENIAN, Character.UnicodeScript.GEORGIAN,
            Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA,
            Character.UnicodeScript.HANGUL -> c.code !in 0x2000..0x2BFF // arrows, symbols and the like may be emoji
            else -> false
        }
    }

    /** One letter on its way in. Its width is the letter's own, measured with the field's paint. */
    private class Letter(val style: Style, val started: Long) : ReplacementSpan() {
        private val ease = style.interpolator()

        fun progress(now: Long) = ((now - started).toFloat() / style.duration).coerceIn(0f, 1f)

        override fun getSize(paint: Paint, text: CharSequence, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
            if (fm != null) paint.getFontMetricsInt(fm)
            return paint.measureText(text, start, end).roundToInt()
        }

        override fun draw(canvas: Canvas, text: CharSequence, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint) {
            val t = progress(SystemClock.uptimeMillis())
            if (t >= 1f) {
                canvas.drawText(text, start, end, x, y.toFloat(), paint)
                return
            }
            val e = ease.getInterpolation(t)
            val width = paint.measureText(text, start, end)
            val height = paint.textSize
            val scale = style.scale + (1f - style.scale) * e
            val alpha = (style.alpha + (1f - style.alpha) * t.coerceAtMost(1f)).coerceIn(0f, 1f)
            val cx = x + width / 2
            val cy = y - height * 0.35f
            val oldAlpha = paint.alpha
            canvas.save()
            canvas.translate(0f, style.rise * height * (1f - e))
            canvas.rotate(style.turn * (1f - e), cx, cy)
            canvas.scale(scale, scale, cx, cy)
            paint.alpha = (oldAlpha * alpha).roundToInt()
            canvas.drawText(text, start, end, x, y.toFloat(), paint)
            paint.alpha = oldAlpha
            canvas.restore()
        }
    }

    /**
     * Each frame, sets every running [Letter] of a field again, which makes the
     * TextView redraw those letters, and takes off the finished ones.
     */
    private class Ticker(field: TextView, private val text: Spannable) : Runnable {
        private val view = WeakReference(field)

        override fun run() {
            val field = view.get() ?: return
            if (field.text !== text) return done(field)
            val now = SystemClock.uptimeMillis()
            var running = false
            for (letter in text.getSpans(0, text.length, Letter::class.java)) {
                val start = text.getSpanStart(letter)
                val end = text.getSpanEnd(letter)
                if (start < 0) continue
                if (letter.progress(now) >= 1f || !field.isAttachedToWindow) text.removeSpan(letter)
                else {
                    text.setSpan(letter, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    running = true
                }
            }
            if (running) field.postOnAnimation(this) else done(field)
        }

        private fun done(field: TextView) {
            if (tickers[field] === this) tickers.remove(field)
        }

        companion object {
            /** Main thread only: the ticker running for each field. */
            private val tickers = java.util.WeakHashMap<TextView, Ticker>()

            fun start(field: TextView, text: Spannable) {
                val running = tickers[field]
                if (running != null && running.text === text) return
                val ticker = Ticker(field, text)
                tickers[field] = ticker
                field.postOnAnimation(ticker)
            }
        }
    }
}
