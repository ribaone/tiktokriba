package app.riba.feature.system

import android.app.Activity
import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.app.Application
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import app.riba.Riba
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Prefs
import app.riba.feature.Feature
import app.riba.ui.CrashScreen
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * When TikTok closes with an error, the next start shows what happened, once.
 *
 * Java crashes: the mod's handler writes a report (time, process, thread, the
 * mod's and TikTok's versions, the stack) and hands the crash on to whatever
 * handler was there, TikTok's crash reporter included. TikTok installs its own
 * handler after the mod starts, so the mod's goes back in front of it when the
 * first screen opens. Native crashes and freezes leave no Java stack; Android
 * keeps why the process ended (ApplicationExitInfo), and that is reported.
 *
 * Only real crashes of the main process that happened while TikTok was on
 * screen are shown: a written report needs Android's word that the app died of
 * it then (an exception TikTok catches is not a crash), the system clearing
 * TikTok from memory is not a crash, and background deaths only go to the diary.
 */
object CrashReport : Feature {
    override val id = "crash"

    private const val FILE = "riba/last_crash.txt"

    override fun wants(env: Env) = true

    override fun install(env: Env): Boolean {
        guard(env)
        if (env.isMainProcess) {
            var shown = false
            env.app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
                override fun onActivityResumed(activity: Activity) {
                    guard(env)
                    if (shown) return
                    shown = true
                    // After TikTok's first screen has settled.
                    Handler(Looper.getMainLooper()).postDelayed({ showPending(env, activity) }, 1500)
                }

                override fun onActivityCreated(activity: Activity, state: Bundle?) {}
                override fun onActivityStarted(activity: Activity) {}
                override fun onActivityPaused(activity: Activity) {}
                override fun onActivityStopped(activity: Activity) {}
                override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) {}
                override fun onActivityDestroyed(activity: Activity) {}
            })
        }
        return true
    }

    private class Guard(val next: Thread.UncaughtExceptionHandler?, val env: Env) : Thread.UncaughtExceptionHandler {
        override fun uncaughtException(thread: Thread, error: Throwable) {
            runCatching { write(env, thread, error) }
            next?.uncaughtException(thread, error)
        }
    }

    /** Puts the mod's handler in front of the current one, unless it already is. */
    private fun guard(env: Env) {
        val current = Thread.getDefaultUncaughtExceptionHandler()
        if (current is Guard) return
        Thread.setDefaultUncaughtExceptionHandler(Guard(current, env))
    }

    private fun write(env: Env, thread: Thread, error: Throwable) {
        val file = File(env.base.filesDir, FILE).apply { parentFile?.mkdirs() }
        file.writeText(
            buildString {
                appendLine("time: ${stamp(System.currentTimeMillis())}")
                appendLine("TikTok Riba ${Riba.version}, TikTok ${env.target.tiktokVersion}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}")
                appendLine("process: ${env.process}, thread: ${thread.name}")
                appendLine()
                append(android.util.Log.getStackTraceString(error))
            },
        )
    }

    /** Fields of a crash worth showing: when, one line for the title, the report. */
    private class Crash(val time: Long, val headline: String, val report: String)

    /** A death TikTok's user saw: while it was on screen (or just visible). */
    private const val SEEN_IMPORTANCE = ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE

    /** The newest crash not shown yet, or null. */
    private fun pending(env: Env): Crash? {
        val seen = Prefs.lastCrashSeen
        val file = File(env.base.filesDir, FILE)
        val written = file.takeIf { it.exists() && it.lastModified() > seen }?.let { f ->
            val text = f.readText()
            val headline = text.lineSequence().dropWhile { it.isNotBlank() }.drop(1).firstOrNull().orEmpty()
            Crash(f.lastModified(), headline, text)
        }
        if (Build.VERSION.SDK_INT < 30) return written
        val am = env.base.getSystemService(ActivityManager::class.java)
        val exits = runCatching { am.getHistoricalProcessExitReasons(env.base.packageName, 0, 10) }.getOrNull().orEmpty()
            .filter { it.timestamp > seen && it.processName == env.base.packageName }
        // A written report counts only if Android says the app died of it then:
        // exceptions TikTok catches and lives on through are no crash.
        val confirmed = written?.takeIf { w ->
            exits.any { it.reason == ApplicationExitInfo.REASON_CRASH && kotlin.math.abs(it.timestamp - w.time) < 15_000 && it.importance <= SEEN_IMPORTANCE }
        }
        val other = exits.firstOrNull {
            it.importance <= SEEN_IMPORTANCE &&
                (it.reason == ApplicationExitInfo.REASON_CRASH_NATIVE || it.reason == ApplicationExitInfo.REASON_ANR ||
                    (it.reason == ApplicationExitInfo.REASON_CRASH && written == null))
        }?.let { info ->
            val kind = when (info.reason) {
                ApplicationExitInfo.REASON_CRASH_NATIVE -> "native crash"
                ApplicationExitInfo.REASON_ANR -> "not responding (ANR)"
                else -> "crash"
            }
            val text = buildString {
                appendLine("time: ${stamp(info.timestamp)}")
                appendLine("TikTok Riba ${Riba.version}, TikTok ${env.target.tiktokVersion}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}")
                appendLine("process: ${info.processName}, pid ${info.pid}")
                appendLine("$kind: ${info.description ?: "no description"}")
                if (info.reason == ApplicationExitInfo.REASON_ANR) {
                    runCatching { info.traceInputStream?.bufferedReader()?.use { it.readText().take(20_000) } }.getOrNull()?.let {
                        appendLine()
                        append(it)
                    }
                }
            }
            Crash(info.timestamp, if (info.description.isNullOrBlank()) kind else "$kind: ${info.description}", text)
        }
        // Background deaths are not shown, only noted.
        exits.filter { it.importance > SEEN_IMPORTANCE && it.reason in setOf(ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_ANR) }
            .forEach { Diary.w(id, "in the background, at ${stamp(it.timestamp)}: reason ${it.reason}, ${it.description}") }
        return listOfNotNull(confirmed, other).maxByOrNull { it.time }
    }

    private fun showPending(env: Env, activity: Activity) {
        val crash = runCatching { pending(env) }.onFailure { Diary.w(id, "could not read the last exit", it) }.getOrNull()
        // Everything up to now has been looked at, whatever was or wasn't shown: a crash
        // is never shown twice, nor one that file times and exit times disagree on.
        Prefs.lastCrashSeen = System.currentTimeMillis()
        crash ?: return
        Diary.w(id, "the last run ended: ${crash.headline}")
        if (activity.isFinishing) return
        CrashScreen.show(activity, crash.headline, crash.report)
    }

    private fun stamp(millis: Long) = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(Date(millis))
}
