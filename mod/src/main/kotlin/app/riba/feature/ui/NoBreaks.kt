package app.riba.feature.ui

import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Prefs
import app.riba.feature.Feature
import app.riba.hook.Hooks

/**
 * No "you've been scrolling a while" reminders in the feed.
 *
 * TikTok puts them into the feed as components, each behind a trigger that
 * answers whether to show it now:
 *  - the anti-addiction toast and break video: feed cell triggers, whose
 *    "show for this video?" is the abstract (VideoItemParams) -> boolean of
 *    BaseCellTriggerComponent;
 *  - the screen-time ones (daily screen time, the "take a break" overlay,
 *    the bedtime meditation): ISleepHourComponentTrigger, whose two
 *    no-argument booleans say whether there is something to show.
 * All of them answer no. A time limit locked with a passcode (TimeUnlockActivity,
 * which a parent may have set through Family Pairing) is left alone.
 */
object NoBreaks : Feature {
    override val id = "breaks"

    private val CELL_TRIGGERS = listOf(
        "com.ss.android.ugc.aweme.feed.assem.addiction.AntiAddictionToastAssemTrigger",
        "com.ss.android.ugc.aweme.feed.assem.addiction.AntiAddictionVideoAssemTrigger",
    )
    private const val SLEEP_TRIGGER = "com.ss.android.ugc.aweme.compliance.api.services.digitalwellbeing.ISleepHourComponentTrigger"
    private val SLEEP_TRIGGERS = listOf(
        "com.ss.android.ugc.aweme.compliance.protection.timelock.ui.assem.STMDailyScreenTimeTrigger",
        "com.ss.android.ugc.aweme.compliance.protection.timelock.ui.assem.STMLynxOverlayTrigger",
        "com.ss.android.ugc.aweme.compliance.protection.timelock.ui.assem.STMMeditationTrigger",
    )

    override fun wants(env: Env) = env.isMainProcess

    override fun install(env: Env): Boolean {
        var hooked = FeedTriggers.hide(env, CELL_TRIGGERS) { Prefs.noBreaks }
        val checks = env.findClass(SLEEP_TRIGGER)?.declaredMethods
            ?.filter { it.returnType == java.lang.Boolean.TYPE && it.parameterTypes.isEmpty() }.orEmpty()
        for (name in SLEEP_TRIGGERS) {
            val cls = env.findClass(name) ?: continue
            for (check in checks) {
                val m = runCatching { cls.getDeclaredMethod(check.name) }.getOrNull() ?: continue
                if (Hooks.before(m) { call -> if (Prefs.noBreaks) call.result = false } != null) hooked++
            }
        }
        if (hooked == 0) Diary.w(id, "no reminder triggers found")
        else Diary.i(id, "$hooked reminder checks")
        return hooked > 0
    }
}
