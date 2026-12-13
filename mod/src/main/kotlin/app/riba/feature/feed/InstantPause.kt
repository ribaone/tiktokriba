package app.riba.feature.feed

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Prefs
import app.riba.core.Reflect
import app.riba.feature.Feature
import app.riba.hook.Hooks
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * Taps in the feed: no double tap (a tap pauses at once, two taps don't like)
 * and two taps at the left or right edge seek back or forward.
 *
 * The feed's touch listeners (anchor "feed.touch": an onTouch that reads
 * getDoubleTapTimeout and keeps two MotionEvents, the last press and the last
 * release) call it a double tap when a press comes soon after that release, and
 * hold a single tap back until the double tap's time since the press is over.
 * No double tap: before a press both kept events are forgotten, and before a
 * release the kept press is made old enough for nothing to be left to wait.
 *
 * Seeking: at the edges a tap still waits for a second one (also with no double
 * tap), for the double tap time from its release (the kept press is made as
 * new as the release, TikTok counts from it). The second press at the same edge seeks the player playing now (anchor
 * "player.current") instead of liking: the kept events are forgotten before it,
 * and its release reaches the listener as a cancel, so no pause follows. More
 * taps in a row seek further.
 */
object InstantPause : Feature {
    override val id = "tap"

    /** Longer than any phone's double tap time, 300 ms as a rule. */
    private const val LONG_AGO = 1_000L
    /** The part of the width on each side where two taps seek. */
    private const val EDGE = 0.3f
    /** Taps closer together than this are one touch bouncing (as TikTok counts). */
    private const val MIN_GAP = 40L

    private var current: Method? = null

    // The last release that was a tap at an edge, and the press now down.
    private var lastUp = 0L
    private var lastSide = 0
    private var downX = 0f
    private var downY = 0f
    private var seeking = false
    private var upSeeks = false
    private var lastEvent = -1L
    private var lastAction = -1
    /** Seconds sought in this run of taps, for the label. */
    private var run = 0
    private var runSide = 0

    override fun wants(env: Env) = env.isMainProcess

    override fun install(env: Env): Boolean {
        current = env.target.anchor("player.current")?.split('#')?.takeIf { it.size == 2 }?.let { (cls, name) ->
            runCatching { env.findClass(cls)?.getDeclaredMethod(name)?.apply { isAccessible = true } }.getOrNull()
        }
        if (current == null) Diary.w(id, "no player: edge seeking is off")
        val classes = env.target.anchor("feed.touch")?.split(',')?.mapNotNull(env::findClass).orEmpty()
        val hooked = classes.count { cls ->
            val kept = cls.declaredFields.filter { it.type == MotionEvent::class.java && !Modifier.isStatic(it.modifiers) }.onEach { it.isAccessible = true }
            val touch = cls.declaredMethods.firstOrNull { it.name == "onTouch" && it.parameterTypes.size == 2 && it.parameterTypes[1] == MotionEvent::class.java }
            touch != null && Hooks.before(touch) { call ->
                val noDouble = Prefs.noDoubleTap
                val edges = Prefs.edgeSeek && current != null
                if (!noDouble && !edges) return@before
                val event = call.args[1] as? MotionEvent ?: return@before
                val listener = call.thisObject ?: return@before
                val view = call.args[0] as? View
                val side = if (edges && view != null) side(view, event.rawX) else 0
                // One touch may pass through two of these listeners (one wraps another): decided once.
                val first = event.eventTime != lastEvent || event.actionMasked != lastAction
                if (first) {
                    lastEvent = event.eventTime
                    lastAction = event.actionMasked
                }
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        if (first) {
                            downX = event.rawX
                            downY = event.rawY
                            val gap = event.eventTime - lastUp
                            // A second tap at the same edge is a seek even if the player could not
                            // be moved: it is never turned into a pause.
                            seeking = side != 0 && side == lastSide && gap in MIN_GAP..ViewConfiguration.getDoubleTapTimeout().toLong()
                            if (seeking) seek(side, view!!)
                            if (app.riba.BuildConfig.DEV && side != 0) Diary.i(id, "edge press: side $side, last $lastSide, gap $gap, seek $seeking, ${listener.javaClass.simpleName} on ${view?.javaClass?.simpleName} ${view?.width}")
                        }
                        if (seeking || noDouble) kept.forEach { it.set(listener, null) }
                    }
                    MotionEvent.ACTION_UP -> {
                        if (first) {
                            val slop = view?.let { ViewConfiguration.get(it.context).scaledTouchSlop * 3f } ?: 0f
                            val tap = side != 0 && kotlin.math.hypot(event.rawX - downX, event.rawY - downY) <= slop &&
                                event.eventTime - event.downTime < ViewConfiguration.getLongPressTimeout()
                            lastUp = event.eventTime
                            lastSide = if (tap) side else 0
                            upSeeks = seeking
                            seeking = false
                        }
                        if (upSeeks) {
                            call.args[1] = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
                        } else if (side != 0) {
                            // TikTok waits for a second tap counting from the press; we count from the
                            // release: its wait starts at the release too, so both agree.
                            kept.forEach { fresh(it, listener, event.eventTime) }
                        } else if (noDouble) {
                            kept.forEach { age(it, listener, event.eventTime) }
                        }
                    }
                }
            } != null
        }
        Diary.i(id, "$hooked of ${classes.size} touch listener(s)")
        return hooked > 0
    }

    /**
     * -1 at the left edge, 1 at the right, 0 between: by where the finger is on
     * the screen, whichever of the video's layers got the touch.
     */
    private fun side(view: View, x: Float): Int {
        val w = view.rootView?.width?.takeIf { it > 0 } ?: view.resources.displayMetrics.widthPixels
        return when {
            x < w * EDGE -> -1
            x > w * (1 - EDGE) -> 1
            else -> 0
        }
    }

    private fun fresh(field: Field, listener: Any, now: Long) {
        val press = field.get(listener) as? MotionEvent ?: return
        field.set(listener, MotionEvent.obtain(now, now, press.action, press.x, press.y, press.metaState))
    }

    private fun age(field: Field, listener: Any, now: Long) {
        val press = field.get(listener) as? MotionEvent ?: return
        val time = minOf(press.eventTime, now - LONG_AGO)
        field.set(listener, MotionEvent.obtain(time, time, press.action, press.x, press.y, press.metaState))
    }

    /** Moves the playing video [side] × the chosen seconds; false when nothing plays (photos). */
    private fun seek(side: Int, view: View): Boolean {
        val player = runCatching { current?.invoke(null) }.getOrNull() ?: return false.also { Diary.w(id, "seek: no player playing") }
        val duration = (Reflect.call(player, "getDuration") as? Number)?.toLong()?.takeIf { it > 0 }
            ?: return false.also { Diary.w(id, "seek: the player has no length") }
        val position = (Reflect.call(player, "getCurrentPosition") as? Number)?.toLong() ?: return false.also { Diary.w(id, "seek: no position") }
        val step = Prefs.edgeSeekSeconds * 1000L
        val target = (position + side * step).coerceIn(0L, maxOf(0L, duration - 300))
        val ok = runCatching { player.javaClass.getMethod("seek", java.lang.Float.TYPE).invoke(player, target * 100f / duration) }
            .onFailure { Diary.e(id, "seek failed", it) }.isSuccess
        if (ok) {
            run = if (runSide == side && Label.shown) run + Prefs.edgeSeekSeconds else Prefs.edgeSeekSeconds
            runSide = side
            Label.show(view, side, run)
        }
        return ok
    }

    /** "« 10 s" at the side that was tapped, fading out. */
    private object Label : Drawable() {
        private val back = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x40000000 }
        private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
            setShadowLayer(6f, 0f, 0f, 0x80000000.toInt())
        }
        private var text = ""
        private var side = 1
        private var fade = 0f
        private var animator: ValueAnimator? = null
        private var host: View? = null
        val shown get() = animator?.isRunning == true

        /** Drawn over the whole window (above every layer of the video), over the area of [view]. */
        fun show(view: View, side: Int, seconds: Int) {
            this.side = side
            text = if (side < 0) "«  $seconds" else "$seconds  »"
            val root = view.rootView ?: view
            if (host !== root) {
                host?.overlay?.remove(this)
                host = root
                root.overlay.add(this)
            }
            val at = IntArray(2)
            view.getLocationInWindow(at)
            setBounds(0, at[1], root.width, at[1] + view.height)
            ink.textSize = view.resources.displayMetrics.density * 20
            animator?.cancel()
            animator = ValueAnimator.ofFloat(1f, 0f).apply {
                duration = 700
                startDelay = 150
                addUpdateListener { fade = it.animatedValue as Float; invalidateSelf() }
                start()
            }
            fade = 1f
            invalidateSelf()
        }

        override fun draw(canvas: Canvas) {
            if (fade <= 0f) return
            val b = bounds
            val w = b.width() * EDGE
            val r = RectF(if (side < 0) b.left - w else b.right - w, b.top.toFloat() + b.height() * 0.1f, if (side < 0) b.left + w else b.right + w, b.bottom - b.height() * 0.1f)
            back.alpha = (0x40 * fade).toInt()
            canvas.drawOval(r, back)
            ink.alpha = (255 * fade).toInt()
            val x = if (side < 0) b.left + w / 2 else b.right - w / 2
            canvas.drawText(text, x, b.exactCenterY(), ink)
        }

        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(colorFilter: ColorFilter?) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
}
