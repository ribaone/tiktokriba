package app.riba.ui.page

import android.app.AlertDialog
import android.view.View
import android.widget.Toast
import app.riba.BuildConfig
import app.riba.core.Diary
import app.riba.core.Prefs
import app.riba.feature.streak.AutoStreak
import app.riba.feature.streak.Streaks
import app.riba.ui.Glyph
import app.riba.ui.Page
import app.riba.ui.RibaScreen
import app.riba.ui.Strings
import java.text.DateFormat
import java.util.Calendar

/** Auto-streak: the switch, the streaks TikTok knows of, and (dev builds) test sends. */
class StreaksPage : Page() {
    override fun title(strings: Strings) = strings.streaks

    /** Loaded off the main thread; null until then. */
    private var loaded: Loaded? = null

    private class Loaded(val me: Long?, val streaks: List<Streaks.Streak>, val names: Map<Long, String>)

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        val root = kit.vertical()

        root.addView(
            kit.group(
                null,
                kit.toggle(s.autoStreak, s.autoStreakHint, Glyph.flame(p.text), Prefs.autoStreak) { Prefs.autoStreak = it },
                note = s.streaksNote,
            ),
        )

        val state = loaded
        if (state == null) {
            load(screen)
            root.addView(kit.group(s.sectionYourStreaks, kit.row(s.loading, end = null)))
        } else {
            val now = System.currentTimeMillis() / 1000
            val streaks = state.streaks.sortedByDescending { it.days }
            fun who(streak: Streaks.Streak) = state.me?.let { me -> streak.peer(me)?.let { state.names[it] ?: it.toString() } } ?: streak.convId
            fun status(streak: Streaks.Streak) = s.streakDays(streak.days) + " · " + when (streak.state(now)) {
                Streaks.State.SAFE -> s.streakSafe
                Streaks.State.AT_RISK -> s.streakAtRisk(whenText(s, streak.endAt))
                Streaks.State.LOST -> s.streakLost
                Streaks.State.NONE -> s.streakNone
            }
            val rows = when {
                state.me == null -> listOf(kit.row(s.signedOut, end = null))
                streaks.isEmpty() -> listOf(kit.row(s.streaksEmpty, end = null))
                // Each chat can be left out of auto-streak.
                else -> streaks.map { streak ->
                    kit.toggle("🔥 ${who(streak)}", status(streak), null, streak.convId !in Prefs.streakExcluded) { on ->
                        Prefs.streakExcluded = if (on) Prefs.streakExcluded - streak.convId else Prefs.streakExcluded + streak.convId
                    }
                }
            }
            root.addView(kit.group(s.sectionYourStreaks, *rows.toTypedArray(), note = s.streaksListNote))

            if (BuildConfig.DEV && state.me != null && streaks.isNotEmpty()) {
                val sends = streaks.map { streak ->
                    kit.row(s.sparkTo(who(streak)), streak.convId, Glyph.flame(p.text), end = null) { confirmSpark(screen, streak.convId, who(streak)) }
                }
                root.addView(kit.group(s.sectionDevSend, *sends.toTypedArray()))
            }
        }

        if (BuildConfig.DEV) {
            root.addView(
                kit.group(
                    s.sectionDev,
                    kit.row(s.sparkSelf, s.sparkSelfHint, Glyph.flame(p.text), end = null) {
                        val me = Streaks.me()?.toString() ?: return@row toast(screen, s.signedOut)
                        spark(screen, null, me)
                    },
                    kit.row(s.dumpStreaks, icon = Glyph.document(p.text), end = null) {
                        AutoStreak.post {
                            Diary.i("streak", "me=${Streaks.me()}, now=${System.currentTimeMillis() / 1000}")
                            Streaks.all().forEach { Diary.i("streak", it.toString()) }
                            screen.activity.runOnUiThread { toast(screen, "OK") }
                        }
                    },
                ),
            )
        }
        return root
    }

    private fun load(screen: RibaScreen) {
        AutoStreak.post {
            val me = Streaks.me()
            val streaks = if (me != null && Streaks.ready) Streaks.all() else emptyList()
            val names = if (me == null) emptyMap() else streaks.mapNotNull { it.peer(me) }.associateWith { Streaks.name(it) }
                .filterValues { it != null }.mapValues { it.value!! }
            screen.activity.runOnUiThread {
                loaded = Loaded(me, streaks, names)
                screen.refresh()
            }
        }
    }

    private fun confirmSpark(screen: RibaScreen, convId: String, who: String) {
        val s = screen.strings
        AlertDialog.Builder(screen.activity, dialogTheme(screen))
            .setTitle(s.sparkHere)
            .setMessage(who)
            .setNegativeButton(s.cancel, null)
            .setPositiveButton(s.send) { _, _ -> spark(screen, convId, null) }
            .show()
    }

    private fun spark(screen: RibaScreen, convId: String?, uid: String?) {
        val s = screen.strings
        AutoStreak.post {
            Streaks.spark(convId, uid) { ok, detail ->
                screen.activity.runOnUiThread { toast(screen, if (ok) s.sparkSent else s.sparkFailed(detail.take(120))) }
            }
        }
    }

    private fun toast(screen: RibaScreen, text: String) = Toast.makeText(screen.activity, text, Toast.LENGTH_SHORT).show()

    /** "11:00", "tomorrow, 11:00" or a date, for a moment in the next days. */
    private fun whenText(s: Strings, seconds: Long): String {
        val at = Calendar.getInstance().apply { timeInMillis = seconds * 1000 }
        val today = Calendar.getInstance()
        val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(at.time)
        fun dayOf(c: Calendar) = c.get(Calendar.YEAR) * 400 + c.get(Calendar.DAY_OF_YEAR)
        return when (dayOf(at) - dayOf(today)) {
            0 -> s.todayAt(time)
            1 -> s.tomorrowAt(time)
            else -> DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(at.time)
        }
    }

    private fun dialogTheme(screen: RibaScreen) = if (screen.palette.dark) {
        android.R.style.Theme_DeviceDefault_Dialog_Alert
    } else {
        android.R.style.Theme_DeviceDefault_Light_Dialog_Alert
    }
}
