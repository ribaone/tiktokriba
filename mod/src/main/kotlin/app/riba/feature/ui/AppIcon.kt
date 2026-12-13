package app.riba.feature.ui

import android.app.Instrumentation
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.feature.Feature
import app.riba.hook.Hooks

/**
 * The app's icon, one of those the patcher added: each is a launcher
 * activity-alias of its own ("app.riba.icon.<name>"), switched on alone.
 * TikTok's own launcher alias (SplashActivity) is kept for intents that name
 * it, and an activity started from one of ours is shown to TikTok as started
 * from it, so a start from the icon counts as one.
 */
object AppIcon : Feature {
    override val id = "appicon"

    private lateinit var env: Env

    override fun wants(env: Env) = env.isMainProcess

    override fun install(env: Env): Boolean {
        this.env = env
        val prefix = env.target.iconAliasPrefix ?: return false.also { Diary.i(id, "no app icons in this build") }
        val launcher = env.target.iconLauncher ?: return false
        val m = runCatching {
            Instrumentation::class.java.getMethod("newActivity", ClassLoader::class.java, String::class.java, Intent::class.java)
        }.getOrNull() ?: return false
        return Hooks.before(m) { call ->
            val intent = call.args[2] as? Intent ?: return@before
            val component = intent.component ?: return@before
            if (component.className.startsWith(prefix)) intent.component = ComponentName(component.packageName, launcher)
        } != null
    }

    /** Icons to choose from: name -> drawable id. Empty when the build has none. */
    fun icons(): Map<String, Int> = if (::env.isInitialized) env.target.icons else emptyMap()

    private fun component(context: Context, name: String) = ComponentName(context.packageName, env.target.iconAliasPrefix + name)

    /** The icon switched on now. */
    fun current(context: Context): String? {
        val pm = context.packageManager
        return icons().keys.firstOrNull { name ->
            when (runCatching { pm.getComponentEnabledSetting(component(context, name)) }.getOrNull()) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
                PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> name == "riba"
                else -> false
            }
        }
    }

    /** Switches [name] on and every other icon off. */
    fun set(context: Context, name: String): Boolean = runCatching {
        val pm = context.packageManager
        pm.setComponentEnabledSetting(component(context, name), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
        for (other in icons().keys) {
            if (other == name) continue
            pm.setComponentEnabledSetting(component(context, other), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        }
        Diary.i(id, "icon $name")
        true
    }.onFailure { Diary.e(id, "switching the icon", it) }.getOrDefault(false)
}
