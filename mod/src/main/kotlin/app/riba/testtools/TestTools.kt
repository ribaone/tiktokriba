package app.riba.testtools

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import app.riba.core.Env
import app.riba.feature.Feature

/** The test tools' own settings, apart from the mod's. */
object TestPrefs {
    private const val FILE = "riba_testtools"
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).also {
            captureOn = it.getBoolean("capture", true)
            bodiesOn = it.getBoolean("bodies", false)
        }
    }

    // Read on every request: kept in fields, not looked up in the preferences each time.
    @Volatile private var captureOn = false
    @Volatile private var bodiesOn = false

    /** The tools at all: off by default, from the next start. */
    fun enabled(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean("enabled", false)

    fun setEnabled(context: Context, on: Boolean) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean("enabled", on).commit()
    }

    /** Monitor rows hidden by the user: hosts or path parts, one per line. */
    var hidden: List<String>
        get() = prefs?.getString("hidden", null)?.split('\n')?.filter { it.isNotBlank() } ?: emptyList()
        set(value) { prefs?.edit()?.putString("hidden", value.joinToString("\n"))?.apply() }

    /** Hide TikTok's own logs and analytics in the monitor. */
    var hideNoise: Boolean
        get() = prefs?.getBoolean("hide_noise", true) ?: true
        set(value) { prefs?.edit()?.putBoolean("hide_noise", value)?.apply() }

    /** Hide realtime acks and heartbeats. */
    var hideAcks: Boolean
        get() = prefs?.getBoolean("hide_acks", false) ?: false
        set(value) { prefs?.edit()?.putBoolean("hide_acks", value)?.apply() }

    /** Record requests into the monitor. */
    var capture: Boolean
        get() = captureOn
        set(value) {
            captureOn = value
            prefs?.edit()?.putBoolean("capture", value)?.apply()
        }

    /**
     * Keep answers' bodies. Off by default: to keep one, TikTok's answer is
     * read ahead and handed back as a copy, which slows every request and
     * broke some of TikTok's screens (search). Requests sent from the builder
     * keep theirs anyway.
     */
    var bodies: Boolean
        get() = bodiesOn
        set(value) {
            bodiesOn = value
            prefs?.edit()?.putBoolean("bodies", value)?.apply()
        }

    /** The floating button over TikTok. */
    var bubble: Boolean
        get() = prefs?.getBoolean("bubble", true) ?: false
        set(value) { prefs?.edit()?.putBoolean("bubble", value)?.apply() }

    /** Where the button was left, as fractions of the screen. */
    var bubbleX: Float
        get() = prefs?.getFloat("bubble_x", 1f) ?: 1f
        set(value) { prefs?.edit()?.putFloat("bubble_x", value)?.apply() }

    var bubbleY: Float
        get() = prefs?.getFloat("bubble_y", 0.35f) ?: 0.35f
        set(value) { prefs?.edit()?.putFloat("bubble_y", value)?.apply() }
}

/**
 * Test tools: a request monitor behind a floating button, a request builder
 * that sends and signs through TikTok's own stack, realtime packets, and the
 * list of TikTok's APIs with their parameters and answer models. Off by
 * default (TestPrefs.enabled); nothing is hooked until turned on.
 */
object TestTools : Feature {
    override val id = "testtools"

    override fun wants(env: Env) = env.isMainProcess && TestPrefs.enabled(env.base)

    /** Whether the tools run in this process (turned on before it started). */
    @Volatile var installed = false
        private set

    override fun install(env: Env): Boolean {
        installed = true
        TestPrefs.init(env.base)
        Saved.init(env.base)
        val ok = NetLog.install(env)
        Realtime.install(env)
        env.app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) = Bubble.attach(activity)
            override fun onActivityCreated(activity: Activity, state: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) = Bubble.detach(activity)
        })
        return ok
    }
}
