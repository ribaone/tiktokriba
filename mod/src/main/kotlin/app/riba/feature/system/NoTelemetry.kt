package app.riba.feature.system

import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Prefs
import app.riba.feature.Feature
import app.riba.hook.Hooks
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicLong

/**
 * Lets you choose what TikTok's analytics may send; what is switched off stays on the phone.
 *
 * Every analytics event TikTok records goes in through a few public static
 * entry points of its event SDK, AppLog (com.bytedance.applog.AppLog, the older
 * com.ss.android.common.applog.AppLog, and AppLogNewUtils.onEventV3); with its
 * switch off, those calls return without recording anything. The third-party
 * trackers in the app each have their own switch: AppsFlyer (start / logEvent)
 * and Firebase Analytics (logEvent and user properties).
 *
 * Device registration is a separate path and is not touched: TikTok does not
 * work without it. TikTok also tunes For You from watch events, so with
 * TikTok's own event log off the recommendations may get worse; everything is
 * sent by default, as in plain TikTok.
 */
object NoTelemetry : Feature {
    override val id = "telemetry"

    private val EVENT_SDKS = listOf(
        "com.bytedance.applog.AppLog",
        "com.ss.android.common.applog.AppLog",
        "com.ss.android.common.lib.AppLogNewUtils",
    )
    private const val APPSFLYER = "com.appsflyer.AppsFlyerLib"
    private const val FIREBASE = "com.google.firebase.analytics.FirebaseAnalytics"

    private val dropped = AtomicLong()

    override fun wants(env: Env) = true

    override fun install(env: Env): Boolean {
        var hooked = 0
        for (name in EVENT_SDKS) {
            val cls = env.findClass(name) ?: continue
            cls.declaredMethods.filter { isEventEntry(it) }.forEach { if (drop(it) { !Prefs.sendAppLog }) hooked++ }
        }
        // AppsFlyerLib is abstract; its instance is the SDK's own implementation.
        env.findClass(APPSFLYER)?.let { lib ->
            val impl = runCatching { lib.getMethod("getInstance").invoke(null)?.javaClass }.getOrNull()
            impl?.declaredMethods?.filter { it.name == "start" || it.name == "logEvent" }?.forEach { if (drop(it) { !Prefs.sendAppsFlyer }) hooked++ }
        }
        env.findClass(FIREBASE)?.declaredMethods
            ?.filter { it.name == "logEvent" || it.name == "setUserProperty" || it.name == "setUserId" }
            ?.forEach { if (drop(it) { !Prefs.sendFirebase }) hooked++ }

        if (hooked == 0) Diary.w(id, "no analytics entry points found")
        else if (env.isMainProcess) Diary.i(id, "$hooked entry points")
        return hooked > 0
    }

    /** The SDK's public event calls: static onEvent… / onEventV3… / onMiscEvent / onEventInternal. */
    private fun isEventEntry(m: Method): Boolean =
        Modifier.isStatic(m.modifiers) && m.returnType == Void.TYPE &&
            (m.name.startsWith("onEvent") || m.name == "onMiscEvent")

    private fun drop(m: Method, keep: () -> Boolean): Boolean = Hooks.before(m) { call ->
        if (!keep()) return@before
        call.result = null
        if (dropped.incrementAndGet() == 1L) Diary.i(id, "analytics are kept on the phone (first: ${m.declaringClass.simpleName}.${m.name})")
    } != null
}
