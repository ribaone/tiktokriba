package app.riba.feature.streak

import android.os.Handler
import android.os.HandlerThread
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Prefs
import app.riba.feature.Feature
import java.util.Calendar

/**
 * Keeps streaks going: while TikTok runs, every so often it looks at every
 * streak and, for each one that needs the user's part today and has not got
 * it, sends TikTok's own streak spark into that chat. At most once a day per
 * chat; chats the user excluded are left alone. Off unless the user turns it on.
 */
object AutoStreak : Feature {
    override val id = "streak"

    /** TikTok syncs streaks shortly after it starts; look after that. */
    private const val FIRST_LOOK_MS = 90_000L
    private const val EVERY_MS = 15 * 60_000L
    /** Sends that failed for real, per chat and period; a chat not loaded yet does not count. */
    private const val MAX_ATTEMPTS = 3
    /** Tries per chat and period in all, those included: a cap for a chat that never loads. */
    private const val MAX_TRIES = 40
    /** The next look after a chat was not loaded: soon, it often is a minute later. */
    private const val RETRY_MS = 3 * 60_000L

    private val thread by lazy { HandlerThread("riba-streak").apply { start() } }
    private val handler by lazy { Handler(thread.looper) }

    override fun wants(env: Env) = env.isMainProcess

    override fun install(env: Env): Boolean {
        val missing = Streaks.init(env)
        if (missing.isNotEmpty()) {
            Diary.w(id, "missing: ${missing.joinToString()}")
            return false
        }
        handler.postDelayed(looker, FIRST_LOOK_MS)
        Diary.i(id, "ready")
        return true
    }

    private val looker = object : Runnable {
        override fun run() {
            runCatching { look() }.onFailure { Diary.e(id, "look failed", it) }
            handler.removeCallbacks(this)
            handler.postDelayed(this, EVERY_MS)
        }
    }

    /** Looks again in [delay] instead of at the usual time. */
    private fun lookIn(delay: Long) {
        handler.removeCallbacks(looker)
        handler.postDelayed(looker, delay)
    }

    /** Runs [block] on the streak thread: reading streaks touches TikTok's database. */
    fun post(block: () -> Unit) {
        handler.post { runCatching(block).onFailure { Diary.e(id, "failed", it) } }
    }

    private fun look() {
        if (!Prefs.autoStreak) {
            Diary.i(id, "looked: off")
            return
        }
        val me = Streaks.me() ?: return
        val now = System.currentTimeMillis() / 1000
        val day = today()
        val tried = Prefs.streakTried(day)
        val excluded = Prefs.streakExcluded
        val all = Streaks.all()
        fun outOfTries(s: Streaks.Streak) =
            Prefs.streakAttempts(day, failedKey(s)) >= MAX_ATTEMPTS || Prefs.streakAttempts(day, key(s)) >= MAX_TRIES
        val due = all.filter { it.needsMe(me, now) && key(it) !in tried && it.convId !in excluded && !outOfTries(it) }
        // One line per look, so a streak left alone can be told from one never seen.
        Diary.i(id, "looked: ${all.size} streak(s), ${due.size} due; " + all.joinToString { s ->
            "${s.days}d ${s.state(now)}" + when {
                s.convId in excluded -> " excluded"
                key(s) in tried -> " sent this period"
                outOfTries(s) -> " out of tries"
                s.state(now) == Streaks.State.AT_RISK && !s.needsMe(me, now) -> " mine in"
                else -> ""
            }
        })
        if (app.riba.BuildConfig.DEV) all.forEach { Diary.i(id, "now=$now $it") }
        if (due.isEmpty()) return
        Diary.i(id, "${due.size} streak(s) need a spark")
        for (streak in due) {
            // Counted before sending: a send TikTok never answers must not repeat without end.
            Prefs.markStreakAttempt(day, key(streak))
            send(streak, day, me)
        }
    }

    /**
     * Sends the spark into the chat. When TikTok has not loaded that chat yet it
     * sends nothing; then the spark goes to the other person by uid, which makes
     * TikTok find the chat itself, and if that sends nothing too, the next look
     * comes in a few minutes. Only a real failure uses up one of the day's tries.
     */
    private fun send(streak: Streaks.Streak, day: String, me: Long) {
        fun kept(how: String) {
            Prefs.markStreakTried(day, key(streak))
            Diary.i(id, "kept ${streak.convId} (${streak.days} days)$how")
        }
        fun failed(detail: String) {
            if (detail == Streaks.NOT_LOADED) {
                Diary.w(id, "could not keep ${streak.convId}: chat not loaded; trying again in ${RETRY_MS / 60_000} min")
                lookIn(RETRY_MS)
                return
            }
            Prefs.markStreakAttempt(day, failedKey(streak))
            val attempt = Prefs.streakAttempts(day, failedKey(streak))
            val next = if (attempt < MAX_ATTEMPTS) "will try again in ${EVERY_MS / 60_000} min" else "no more tries today"
            Diary.w(id, "could not keep ${streak.convId} (failure $attempt): $detail; $next")
        }
        Streaks.spark(streak.convId, null) { ok, detail ->
            when {
                ok -> kept("")
                detail != Streaks.NOT_LOADED -> failed(detail)
                else -> {
                    val peer = streak.peer(me)
                    if (peer == null) failed(detail)
                    else post { Streaks.spark(null, peer.toString()) { ok2, detail2 -> if (ok2) kept(" by uid") else failed(detail2) } }
                }
            }
        }
    }

    /**
     * A streak's period: TikTok's day for a streak starts when the last one ended
     * (11:00 for one chat, midnight for another), not at the phone's midnight, so
     * "sent already" is kept per chat and period, not per chat and date.
     */
    private fun key(streak: Streaks.Streak) = "${streak.convId}@${streak.activeBefore}"

    /** The real failures of [key]'s period. */
    private fun failedKey(streak: Streaks.Streak) = "${key(streak)}!failed"

    /** The phone's local date: what is kept is dropped when it changes. */
    private fun today(): String = Calendar.getInstance().let {
        "%04d-%02d-%02d".format(it.get(Calendar.YEAR), it.get(Calendar.MONTH) + 1, it.get(Calendar.DAY_OF_MONTH))
    }
}
