package app.riba.feature.feed

import android.view.MotionEvent
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Prefs
import app.riba.feature.Feature
import app.riba.hook.Hooks
import java.lang.reflect.Field
import java.lang.reflect.Modifier

/**
 * No double tap in the feed: a tap pauses at once, and two taps are a pause and
 * a resume instead of a like.
 *
 * The feed's touch listeners (anchor "feed.touch": an onTouch that reads
 * getDoubleTapTimeout and keeps two MotionEvents, the last press and the last
 * release) call it a double tap when a press comes soon after that release, and
 * hold a single tap back until the double tap's time since the press is over.
 * So before a press both kept events are forgotten, and before a release the
 * kept press is made old enough for nothing to be left to wait.
 */
object InstantPause : Feature {
    override val id = "tap"

    /** Longer than any phone's double tap time, 300 ms as a rule. */
    private const val LONG_AGO = 1_000L

    override fun wants(env: Env) = env.isMainProcess

    override fun install(env: Env): Boolean {
        val classes = env.target.anchor("feed.touch")?.split(',')?.mapNotNull(env::findClass).orEmpty()
        val hooked = classes.count { cls ->
            val kept = cls.declaredFields.filter { it.type == MotionEvent::class.java && !Modifier.isStatic(it.modifiers) }.onEach { it.isAccessible = true }
            val touch = cls.declaredMethods.firstOrNull { it.name == "onTouch" && it.parameterTypes.size == 2 && it.parameterTypes[1] == MotionEvent::class.java }
            touch != null && Hooks.before(touch) { call ->
                if (!Prefs.noDoubleTap) return@before
                val event = call.args[1] as? MotionEvent ?: return@before
                val listener = call.thisObject ?: return@before
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> kept.forEach { it.set(listener, null) }
                    MotionEvent.ACTION_UP -> kept.forEach { age(it, listener, event.eventTime) }
                }
            } != null
        }
        Diary.i(id, "$hooked of ${classes.size} touch listener(s)")
        return hooked > 0
    }

    private fun age(field: Field, listener: Any, now: Long) {
        val press = field.get(listener) as? MotionEvent ?: return
        val time = minOf(press.eventTime, now - LONG_AGO)
        field.set(listener, MotionEvent.obtain(time, time, press.action, press.x, press.y, press.metaState))
    }
}
