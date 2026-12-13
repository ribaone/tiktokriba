package app.riba.feature.profile

import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Prefs
import app.riba.feature.Feature
import app.riba.hook.Hooks

/**
 * Two, three or four columns in a profile's video grid. Each profile list
 * asks one no-argument method of its own for the count before it makes its
 * WrapGridLayoutManager (anchor "profile.columns"); that answer is replaced.
 */
object ProfileGrid : Feature {
    override val id = "profilegrid"

    override fun wants(env: Env) = env.isMainProcess && Prefs.profileColumns != 3

    override fun install(env: Env): Boolean {
        val methods = env.target.anchor("profile.columns")?.split(',').orEmpty().mapNotNull { ref ->
            val cls = env.findClass(ref.substringBefore('#')) ?: return@mapNotNull null
            runCatching { cls.getDeclaredMethod(ref.substringAfter('#')) }.getOrNull()
        }
        val hooked = methods.count { m ->
            Hooks.after(m) { call -> if (call.result is Int) call.result = Prefs.profileColumns.coerceIn(1, 6) } != null
        }
        Diary.i(id, "$hooked of ${methods.size} column method(s)")
        return hooked > 0
    }
}
