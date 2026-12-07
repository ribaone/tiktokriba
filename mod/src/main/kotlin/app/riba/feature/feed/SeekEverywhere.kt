package app.riba.feature.feed

import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Prefs
import app.riba.feature.Feature
import app.riba.hook.Hooks

/**
 * The seek bar on every video.
 *
 * TikTok decides per video whether its seek bar shows and tells the bar with
 * setSeekBarShowType(type): 0, 1, 2 (and 100+) draw it and let it be dragged,
 * 3 hides it, 4 keeps it draggable but invisible (what videos under 30 seconds
 * get). With the switch on, 3 and 4 become 0, what long videos get.
 * The method name is real; the class is obfuscated, so the patcher finds it
 * (anchor "seekbar": a LinearLayout that has setSeekBarShowType(int)).
 */
object SeekEverywhere : Feature {
    override val id = "seek"

    private const val HIDDEN = 3
    private const val INVISIBLE = 4
    private const val SHOWN = 0

    override fun wants(env: Env) = env.isMainProcess

    override fun install(env: Env): Boolean {
        val classes = env.target.anchor("seekbar")?.split(',')?.mapNotNull(env::findClass).orEmpty()
        if (classes.isEmpty()) {
            Diary.w(id, "no seek bar anchor")
            return false
        }
        val hooked = classes.count { cls ->
            val set = cls.declaredMethods.firstOrNull { it.name == "setSeekBarShowType" && it.parameterTypes.contentEquals(arrayOf(Int::class.javaPrimitiveType)) }
            set != null && Hooks.before(set) { call ->
                if (Prefs.seekEverywhere && (call.args[0] == HIDDEN || call.args[0] == INVISIBLE)) call.args[0] = SHOWN
            } != null
        }
        Diary.i(id, "$hooked seek bar(s)")
        return hooked > 0
    }
}
