package app.riba.core

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import java.lang.ref.WeakReference

/** What every feature is given when it starts. */
class Env(
    val app: Application,
    /** TikTok's base context: usable before the Application is fully set up. */
    val base: Context,
    val process: String,
    val target: Target,
) {
    val isMainProcess: Boolean get() = process == base.packageName

    val classLoader: ClassLoader get() = app.javaClass.classLoader ?: base.classLoader

    @Volatile
    private var resumed: WeakReference<Activity>? = null

    /** The activity on screen, if any. */
    val currentActivity: Activity? get() = resumed?.get()

    internal fun trackActivities() {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                resumed = WeakReference(activity)
            }

            override fun onActivityPaused(activity: Activity) {
                if (resumed?.get() === activity) resumed = null
            }

            override fun onActivityCreated(activity: Activity, state: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }

    /** Loads a TikTok class by name, or null if this TikTok has no such class. */
    fun findClass(name: String): Class<*>? = runCatching { Class.forName(name, false, classLoader) }.getOrNull()
}
