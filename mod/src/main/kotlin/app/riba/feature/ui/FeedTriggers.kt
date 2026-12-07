package app.riba.feature.ui

import app.riba.core.Env
import app.riba.hook.Hooks
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * TikTok's feed builds each extra piece of a video's screen (a reminder, a survey
 * bar, a feedback button…) as a component behind a trigger, a subclass of
 * BaseCellTriggerComponent, asked "show for this video?" through its one abstract
 * (VideoItemParams) -> boolean. Turning such a piece off is answering no.
 */
internal object FeedTriggers {
    private const val BASE = "com.ss.android.ugc.feed.platform.cell.BaseCellTriggerComponent"
    private const val VIDEO_ITEM = "com.ss.android.ugc.aweme.feed.model.VideoItemParams"

    private fun shouldShow(env: Env): Method? {
        val item = env.findClass(VIDEO_ITEM) ?: return null
        return env.findClass(BASE)?.declaredMethods?.singleOrNull {
            Modifier.isAbstract(it.modifiers) && it.returnType == java.lang.Boolean.TYPE && it.parameterTypes.contentEquals(arrayOf(item))
        }
    }

    /** Makes each trigger in [classes] answer no while [off] is true; returns how many were hooked. */
    fun hide(env: Env, classes: List<String>, off: () -> Boolean): Int {
        val m = shouldShow(env) ?: return 0
        return classes.count { name ->
            val own = env.findClass(name)?.let { runCatching { it.getDeclaredMethod(m.name, *m.parameterTypes) }.getOrNull() } ?: return@count false
            Hooks.before(own) { call -> if (off()) call.result = false } != null
        }
    }
}
