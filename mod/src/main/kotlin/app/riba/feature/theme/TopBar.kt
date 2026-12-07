package app.riba.feature.theme

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.TextView
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Prefs
import app.riba.feature.Feature
import app.riba.hook.Hooks
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.Collections
import java.util.WeakHashMap

/**
 * TikTok's top bars as Material 3 top app bars.
 *
 * TikTok's screens put TUX's TuxNavBar (a real name) on top: a back arrow, a
 * centred title (Material has a centre-aligned top app bar too) and actions.
 *  - The title is Material's title large: 22sp, regular weight. TuxNavBar sets
 *    the title's TUX font (setTuxFont, a real name) on the view getTitleTV (a
 *    real name) hands out, so the size is put back after each of those. A
 *    title with a subtitle under it keeps TikTok's smaller size.
 *  - Once the page under the bar is scrolled, the bar fills with surface
 *    container, as Material's bars do, and goes back when the page is back at
 *    the top. The page is the first vertically scrollable view under the bar;
 *    the window's scroll events say when to look at it. The strip behind the
 *    status bar above the bar takes the same colour. Only a page that starts
 *    below the bar counts, so see-through bars over a picture are left alone,
 *    and so are bars whose colour TikTok changes itself.
 */
object TopBar : Feature {
    override val id = "topbar"

    private const val NAV = "com.bytedance.tux.navigation.TuxNavBar"
    private const val TEXT = "com.bytedance.tux.input.TuxTextView"

    /** Each title with its bar. */
    private val titles = Collections.synchronizedMap(WeakHashMap<TextView, WeakReference<View>>())
    private val bars = Collections.synchronizedMap(WeakHashMap<View, Bar>())
    private var subtitleOf: Method? = null
    private var setBackground: Method? = null
    private var getBackground: Method? = null
    private val ours = ThreadLocal<Boolean>()

    override fun wants(env: Env) = env.isMainProcess && Prefs.theme == ThemeEngine.MATERIAL

    override fun install(env: Env): Boolean {
        val nav = env.findClass(NAV) ?: return false.also { Diary.w(id, "no TuxNavBar") }
        val text = env.findClass(TEXT)
        var hooked = 0

        // Title size.
        val titleOf = runCatching { nav.getDeclaredMethod("getTitleTV").apply { isAccessible = true } }.getOrNull()
        subtitleOf = runCatching { nav.getDeclaredMethod("getSubtitleTV").apply { isAccessible = true } }.getOrNull()
        if (titleOf != null && Hooks.after(titleOf) { call ->
                val title = call.result as? TextView ?: return@after
                val bar = call.thisObject as? View ?: return@after
                if (titles[title]?.get() !== bar) titles[title] = WeakReference(bar)
                restyle(title, bar)
            } != null) hooked++
        val font = text?.let { runCatching { it.getMethod("setTuxFont", Int::class.javaPrimitiveType) }.getOrNull() }
        if (font != null && Hooks.after(font) { call ->
                val title = call.thisObject as? TextView ?: return@after
                val bar = titles[title]?.get() ?: return@after
                restyle(title, bar)
            } != null) hooked++

        // Colour on scroll.
        setBackground = runCatching { nav.getMethod("setNavBackground", Int::class.javaPrimitiveType) }.getOrNull()
        getBackground = nav.declaredMethods.firstOrNull { it.name.startsWith("getNavBackgroundColor") && it.parameterTypes.isEmpty() }?.apply { isAccessible = true }
        if (setBackground != null && getBackground != null) {
            for (c in nav.declaredConstructors) {
                if (Hooks.after(c) { call -> (call.thisObject as? View)?.let(::track) } != null) hooked++
            }
            if (Hooks.before(setBackground!!) { call ->
                    if (ours.get() == true) return@before
                    val bar = call.thisObject as? View ?: return@before
                    // TikTok colouring an attached bar itself: it has a colour scheme of its own here.
                    if (bar.isAttachedToWindow) bars[bar]?.giveUp("TikTok sets ${Integer.toHexString(call.args[0] as Int)}")
                } != null) hooked++
        }
        Diary.i(id, "top bars, $hooked hooks")
        return hooked > 0
    }

    private fun restyle(title: TextView, bar: View) {
        val subtitle = runCatching { subtitleOf?.invoke(bar) as? TextView }.getOrNull()
        if (subtitle != null && subtitle.visibility == View.VISIBLE && !subtitle.text.isNullOrEmpty()) return
        val size = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 22f, title.resources.displayMetrics)
        if (title.textSize != size) title.setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
        val face = title.typeface
        if (face != null && face.weight != 400) title.typeface = Typeface.create(face, 400, face.isItalic)
    }

    private fun track(bar: View) {
        if (bars.containsKey(bar)) return
        val b = Bar(bar)
        bars[bar] = b
        bar.addOnAttachStateChangeListener(b)
    }

    /** One bar: follows the page under it while attached. */
    private class Bar(bar: View) : View.OnAttachStateChangeListener, ViewTreeObserver.OnScrollChangedListener {
        private val bar = WeakReference(bar)
        private var page: WeakReference<View>? = null
        private var base: Int? = null
        private var scrolled = false
        private var t = 0f
        private var animator: ValueAnimator? = null
        private var strip: Strip? = null
        private var filled: Int? = null
        private var off = false

        override fun onViewAttachedToWindow(v: View) {
            if (off) return
            v.viewTreeObserver.addOnScrollChangedListener(this)
        }

        override fun onViewDetachedFromWindow(v: View) {
            v.viewTreeObserver.removeOnScrollChangedListener(this)
            animator?.cancel()
        }

        fun giveUp(why: String) {
            if (off) return
            Diary.i(id, "a top bar left as it is: $why")
            off = true
            animator?.cancel()
            bar.get()?.let { b ->
                b.viewTreeObserver.removeOnScrollChangedListener(this)
                strip?.let { s -> (b.parent as? View)?.takeIf { it.foreground === s }?.foreground = null }
            }
            strip = null
        }

        override fun onScrollChanged() {
            if (off) return
            val bar = bar.get() ?: return
            if (!bar.isShown) return
            runCatching {
                val now = (page?.get()?.takeIf { it.isShown && it.isAttachedToWindow } ?: findPage(bar)?.also { page = WeakReference(it) })
                    ?.canScrollVertically(-1) == true
                if (now != scrolled) {
                    scrolled = now
                    animate(bar, if (now) 1f else 0f)
                }
            }.onFailure {
                Diary.w(id, "top bar on scroll", it)
                giveUp("error")
            }
        }

        private fun animate(bar: View, to: Float) {
            if (base == null) {
                base = getBackground?.invoke(bar) as? Int ?: return giveUp("no colour")
            }
            animator?.cancel()
            animator = ValueAnimator.ofFloat(t, to).apply {
                duration = 150
                addUpdateListener { apply(bar, it.animatedValue as Float) }
                start()
            }
        }

        private fun apply(bar: View, at: Float) {
            t = at
            val s = ThemeEngine.schemeFor(bar.context) ?: return
            val color = ThemeEngine.fixed(blend(base ?: return, filled ?: filledFor(bar, s).also { filled = it }, at))
            ours.set(true)
            try {
                setBackground?.invoke(bar, color)
            } finally {
                ours.set(false)
            }
            // The strip behind the status bar, when the bar's parent leaves room for it above the bar.
            val parent = bar.parent as? ViewGroup ?: return
            if (bar.top <= 0) return
            val s0 = strip ?: Strip(bar).takeIf { parent.foreground == null }?.also { strip = it; parent.foreground = it } ?: return
            s0.color = color
            s0.alpha = (at * 255).toInt()
            s0.invalidateSelf()
        }

        /**
         * The colour of the scrolled bar: surface container, as Material has it
         * over a surface page. TikTok's pages are not all on surface, some are
         * nearly container already; then the next container up, so the bar still
         * stands apart (lighter in dark, darker in light).
         */
        private fun filledFor(bar: View, s: Scheme): Int {
            val page = (base?.takeIf { it ushr 24 == 0xFF } ?: behind(bar)) ?: return s.container
            val tone = Tones.tone(page)
            return listOf(s.container, s.containerHigh, s.containerHighest).firstOrNull {
                val t = Tones.tone(it)
                if (s.dark) t >= tone + 3 else t <= tone - 3
            } ?: s.containerHighest
        }

        /** The first opaque plain background under [bar]: its parents', then the window's. */
        private fun behind(bar: View): Int? {
            var v = bar.parent as? View
            while (v != null) {
                (v.background as? ColorDrawable)?.color?.takeIf { it ushr 24 == 0xFF }?.let { return it }
                v = v.parent as? View
            }
            return null
        }

        /** The page: the outermost view under the bar that scrolls vertically and is about as wide as the bar. */
        private fun findPage(bar: View): View? {
            val root = bar.parent as? ViewGroup ?: return null
            val barBottom = IntArray(2).also { bar.getLocationOnScreen(it) }[1] + bar.height
            val queue = ArrayDeque<View>()
            for (i in 0 until root.childCount) root.getChildAt(i).takeIf { it !== bar }?.let(queue::add)
            var seen = 0
            val at = IntArray(2)
            while (queue.isNotEmpty() && seen++ < 400) {
                val v = queue.removeFirst()
                if (!v.isShown) continue
                if (v.width >= bar.width * 9 / 10 && (v.canScrollVertically(1) || v.canScrollVertically(-1))) {
                    v.getLocationOnScreen(at)
                    if (at[1] >= barBottom - 2) return v
                }
                if (v is ViewGroup) for (i in 0 until v.childCount) queue.add(v.getChildAt(i))
            }
            return null
        }
    }

    /** The bar's colour over its parent from the top down to the bar: behind the status bar. */
    private class Strip(bar: View) : Drawable() {
        private val bar = WeakReference(bar)
        private val paint = Paint()
        var color = 0
        private var a = 0

        override fun draw(canvas: Canvas) {
            val b = bar.get() ?: return
            if (a == 0 || b.top <= 0) return
            paint.color = color
            paint.alpha = a
            canvas.drawRect(0f, 0f, bounds.width().toFloat(), b.top.toFloat(), paint)
        }

        override fun setAlpha(alpha: Int) {
            a = alpha
        }

        override fun getAlpha() = a
        override fun setColorFilter(colorFilter: ColorFilter?) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    /** [from] to [to] at [t], alpha included: a see-through bar fades in. */
    private fun blend(from: Int, to: Int, t: Float): Int {
        fun ch(shift: Int) = (((from ushr shift) and 0xFF) + (((to ushr shift) and 0xFF) - ((from ushr shift) and 0xFF)) * t).toInt()
        return (ch(24) shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }
}
