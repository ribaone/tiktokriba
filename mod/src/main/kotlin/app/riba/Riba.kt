package app.riba

import android.app.Activity
import android.app.Application
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ContentProvider
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.os.Process
import android.widget.Toast
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.KillSwitch
import app.riba.core.Prefs
import app.riba.core.StubProvider
import app.riba.core.StubReceiver
import app.riba.core.StubService
import app.riba.core.Target
import app.riba.feature.features
import app.riba.hook.Hooks
import app.riba.ui.KillSwitchActivity
import app.riba.ui.SetupActivity
import app.riba.ui.Strings
import java.io.File

/**
 * Where TikTok Riba starts. The patcher puts guards in front of TikTok's
 * Application.attachBaseContext and onCreate and its AppComponentFactory;
 * they call the static methods here before any of TikTok's own code runs.
 */
object Riba {
    @Volatile
    private var started = false

    lateinit var env: Env
        private set

    val version: String get() = BuildConfig.RIBA_VERSION

    /**
     * Starts the mod. Returns whether TikTok may run: false engages the kill
     * switch, and TikTok's own attachBaseContext and onCreate are then skipped.
     */
    @JvmStatic
    fun attach(app: Application, base: Context): Boolean {
        if (started) return !stopped
        started = true
        val failures = mutableListOf<String>()
        var bypass = false
        try {
            val process = processName()
            val main = process == base.packageName
            Diary.init(base, keepFile = main)
            Prefs.init(base)
            bypass = KillSwitch.takeBypass(base)
            env = Env(app, base, process, Target.load(base))
            Diary.i(
                "start",
                "TikTok Riba $version, TikTok ${env.target.tiktokVersion}, " +
                    "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), process $process" +
                    if (bypass) ", started once without the kill switch" else "",
            )

            if (!bypass && Prefs.setupPending && canHold()) {
                // First run: TikTok waits, the setup screen is shown in its place (SetupActivity).
                Diary.i("setup", "first run: TikTok waits for the setup screen")
                holding = true
                attachBase(app, base)
                return false
            }

            if (Hooks.load()) {
                if (main) env.trackActivities()
                for (feature in features) {
                    if (!feature.wants(env)) continue
                    val ok = runCatching { feature.install(env) }
                        .onFailure { Diary.e(feature.id, "failed to start", it) }
                        .getOrDefault(false)
                    if (!ok) {
                        val required = runCatching { feature.required(env) }.getOrDefault(true)
                        if (required) failures += "${feature.id}: did not start"
                        else Diary.w(feature.id, "did not start")
                    }
                }
            } else {
                failures += "hooks: libriba / LSPlant did not start"
            }
        } catch (t: Throwable) {
            Diary.e("start", "unexpected failure", t)
            failures += "start: $t"
        }

        if (failures.isEmpty()) return true
        if (bypass) {
            Diary.w("kill", "not stopping TikTok (started once without protection): ${failures.joinToString("; ")}")
            return true
        }
        stop(app, base, failures)
        return false
    }

    /** TikTok is held stopped for the first-run screen. */
    @Volatile
    private var holding = false

    private val stopped: Boolean get() = KillSwitch.engaged || holding

    /** Guard of Application.onCreate. */
    @JvmStatic
    fun allowed(): Boolean = !stopped

    // Guards of AppComponentFactory: null lets TikTok's own component be made.
    @JvmStatic
    fun stubActivity(): Activity? = when {
        KillSwitch.engaged -> KillSwitchActivity()
        holding -> SetupActivity()
        else -> null
    }

    @JvmStatic
    fun stubService(): Service? = if (stopped) StubService() else null

    @JvmStatic
    fun stubReceiver(): BroadcastReceiver? = if (stopped) StubReceiver() else null

    @JvmStatic
    fun stubProvider(): ContentProvider? = if (stopped) StubProvider() else null

    /** Whether TikTok's components can be swapped for the mod's (Android 9+, the factory guarded). */
    private fun canHold(): Boolean =
        Build.VERSION.SDK_INT >= 28 && runCatching { env.target.guardsComponents }.getOrDefault(false)

    /**
     * TikTok's attachBaseContext will not run; the Application still needs its
     * base. Set as the field ContextWrapper.attachBaseContext would set: calling
     * that method through reflection lands in TikTok's override, that is in the
     * guard, which skips it again.
     */
    private fun attachBase(app: Application, base: Context) {
        runCatching {
            ContextWrapper::class.java.getDeclaredField("mBase").apply { isAccessible = true }.set(app, base)
        }.onFailure { Diary.e("kill", "could not attach the base context", it) }
    }

    private fun stop(app: Application, base: Context, failures: List<String>) {
        KillSwitch.engage(failures)
        attachBase(app, base)

        // Without the factory guards (Android < 9, or no factory in the manifest) the
        // screen cannot be shown in place of TikTok's; say it and end the process.
        if (!canHold()) {
            runCatching {
                val s = Strings.of(base.resources)
                Toast.makeText(base, "${s.modName}: ${s.killTitle}", Toast.LENGTH_LONG).show()
            }
            Process.killProcess(Process.myPid())
        }
    }

    private fun processName(): String =
        if (Build.VERSION.SDK_INT >= 28) {
            Application.getProcessName()
        } else {
            runCatching { File("/proc/self/cmdline").readText().trimEnd('\u0000') }.getOrDefault("?")
        }
}
