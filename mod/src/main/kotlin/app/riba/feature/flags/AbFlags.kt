package app.riba.feature.flags

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Prefs
import app.riba.feature.Feature
import app.riba.hook.Hooks
import app.riba.ui.Strings
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap

/**
 * TikTok's A/B experiments: the recommended preset (on by default, also
 * numbers and text) and a tick for each yes/no one on the A/B page.
 *
 * TikTok keeps a list of its flags (Map<String, ConfigItem>; ConfigItem says a
 * flag's type, its default and whether it is an A/B experiment) and reads every
 * flag through one class, with one method for the settings path and one for the
 * experiment path. The patcher finds both (flags.registry, flags.read). With
 * flags set, the reads are hooked and a set flag gets the user's answer.
 * Without any, nothing is hooked.
 *
 * Changes take effect from the next start: TikTok reads many flags once. Some
 * experiments are unfinished and crash TikTok; after three crashes in a row the
 * set flags stop being applied (they stay saved) and the user is told.
 */
object AbFlags : Feature {
    override val id = "flags"

    private const val CONFIG_ITEM = "com.bytedance.ies.abmock.ConfigItem"
    private const val SETTINGS_MANAGER = "com.bytedance.ies.abmock.SettingsManager"
    private const val CRASHES_TO_GIVE_UP = 3

    /** One flag from TikTok's list: its type (BOOLEAN, INT, LONG, DOUBLE, FLOAT, STRING, STRING_ARRAY, OBJECT) and default. */
    class Flag(val key: String, val type: String, val isAb: Boolean, val default: Any?) {
        val yesNo: Boolean get() = type == "BOOLEAN"
    }

    /** What TikTok itself answered, per flag read since the start (only while hooked). */
    private val seen = ConcurrentHashMap<String, Any>()
    private var overrides: Map<String, Any> = emptyMap()
    private val bypass = ThreadLocal<Boolean>()
    private val applied = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var registry: Map<String, Flag>? = null

    @Volatile
    private var catalogue: List<Flag>? = null

    override fun wants(env: Env) = env.isMainProcess

    override fun install(env: Env): Boolean {
        val set = (if (Prefs.flagsOn) effective() else emptyMap()) + app.riba.feature.upload.UploadQuality.flags()
        if (set.isEmpty()) return true
        if (!crashGuard(env)) return true

        val reader = env.target.anchor("flags.read")?.let(env::findClass)
        if (reader == null) {
            Diary.w(id, "TikTok's flag reader not found")
            return false
        }
        overrides = set
        val hooked = reader.declaredMethods.filter(::isRead).count { m ->
            Hooks.after(m) { call ->
                if (bypass.get() == true) return@after
                val key = call.args[0] as? String ?: return@after
                val own = call.result
                if (own != null) seen[key] = own
                val want = overrides[key] ?: return@after
                val fit = fitted(own, want) ?: (want as? String)?.let { json(key, own, it, call.args.firstNotNullOfOrNull { a -> a as? Class<*> }) }
                fit?.let {
                    call.result = it
                    if (applied.add(key)) Diary.i(id, "$key: TikTok $own, now $it")
                }
            } != null
        }
        if (hooked == 0) {
            Diary.w(id, "could not hook the flag reader")
            return false
        }
        Diary.i(id, "${set.size} flag(s) set, ${Prefs.flagOverrides.size} by hand")
        return true
    }

    /** What is applied: the recommended preset if on, and over it what the user set by hand. */
    fun effective(): Map<String, Any> =
        (if (Prefs.recommendedPreset) Presets.RECOMMENDED else emptyMap()) + Prefs.flagOverrides

    /** A value as yes/no: numbers other than 0 are yes. */
    fun asYesNo(value: Any?): Boolean? = value as? Boolean ?: (value as? Number)?.let { it.toLong() != 0L }

    /** (String key, Object default, ..., Class, loader) -> Object: the settings and the experiment paths. */
    private fun isRead(m: Method): Boolean {
        val p = m.parameterTypes
        return !Modifier.isStatic(m.modifiers) && m.returnType == Any::class.java && p.size >= 4 &&
            p[0] == String::class.java && p[1] == Any::class.java && Class::class.java in p
    }

    /**
     * A set value in the type TikTok asked for: the same flag is read as a number
     * in one place and as yes/no in another. Null leaves TikTok's answer (objects).
     */
    private fun fitted(own: Any?, want: Any): Any? {
        if (want is Change) return want.of(own)
        // Typed by hand, numbers come as text.
        val number = want as? Number ?: (want as? String)?.trim()?.let { it.toLongOrNull() ?: it.toDoubleOrNull() }
        return when (own) {
            is Boolean -> want as? Boolean ?: number?.let { it.toLong() != 0L } ?: (want as? String)?.trim()?.toBooleanStrictOrNull()
            is Int -> number?.toInt() ?: (want as? Boolean)?.let { if (it) 1 else 0 }
            is Long -> number?.toLong() ?: (want as? Boolean)?.let { if (it) 1L else 0L }
            is Float -> number?.toFloat()
            is Double -> number?.toDouble()
            is String -> want as? String ?: want.toString()
            is Array<*> -> (want as? String)?.let(::stringArray)
            else -> null
        }
    }

    /** A list of strings typed as a JSON array, or one per comma. */
    internal fun stringArray(text: String): Array<String> {
        val t = text.trim()
        if (t.startsWith("[")) runCatching {
            val a = org.json.JSONArray(t)
            return Array(a.length()) { a.optString(it) }
        }
        return t.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toTypedArray()
    }

    /** A flag set to something made from TikTok's own answer. */
    class Change(val of: (Any?) -> Any?)

    private val objects = ConcurrentHashMap<String, Any>()

    /**
     * A flag that is an object: TikTok's own answer with the fields [want] (JSON)
     * names changed, made by TikTok's Gson; null leaves TikTok's answer.
     */
    private fun json(key: String, own: Any?, want: String, asked: Class<*>?): Any? {
        if (!want.startsWith("{")) return null
        val type = own?.javaClass ?: asked ?: return null
        if (type.isPrimitive || type.name.startsWith("java.")) return null
        objects[key]?.let { if (type.isInstance(it)) return it }
        return runCatching {
            val gsonType = Class.forName("com.google.gson.Gson", true, type.classLoader)
            val gson = gsonType.getDeclaredConstructor().newInstance()
            val utils = Class.forName("com.bytedance.mt.protector.impl.GsonProtectorUtils", true, type.classLoader)
            val now = own?.let { utils.getMethod("toJson", gsonType, Any::class.java).invoke(null, gson, it) as? String } ?: "{}"
            val merged = org.json.JSONObject(now)
            val change = org.json.JSONObject(want)
            change.keys().forEach { merged.put(it, change.get(it)) }
            utils.getMethod("fromJson", gsonType, String::class.java, Class::class.java).invoke(null, gson, merged.toString(), type)
        }.onFailure { Diary.w(id, "$key: could not make the object", it) }.getOrNull()?.also { objects[key] = it }
    }

    /** Every flag TikTok declares, by name. Slow the first time (~20 000 entries): call off the main thread. */
    fun registry(env: Env): Map<String, Flag> {
        registry?.let { return it }
        val item = env.findClass(CONFIG_ITEM) ?: return emptyMap()
        val isAb = item.getDeclaredField("isAB").apply { isAccessible = true }
        val type = item.getDeclaredField("type").apply { isAccessible = true }
        val value = item.getDeclaredField("defaultValue").apply { isAccessible = true }
        val out = HashMap<String, Flag>()
        for (cls in env.target.anchor("flags.registry")?.split(',')?.mapNotNull(env::findClass).orEmpty()) {
            for (f in cls.declaredFields) {
                if (!Modifier.isStatic(f.modifiers) || !Map::class.java.isAssignableFrom(f.type)) continue
                val map = runCatching { f.isAccessible = true; f.get(null) as? Map<*, *> }.getOrNull() ?: continue
                for ((k, v) in map.entries.toList()) {
                    if (k !is String || v == null) continue
                    out[k] = Flag(k, (type.get(v) as? Enum<*>)?.name ?: "?", isAb.getBoolean(v), value.get(v))
                }
            }
        }
        registry = out
        return out
    }

    /** Every flag TikTok declares, sorted by name. */
    fun everything(env: Env): List<Flag> = registry(env).values.sortedBy { it.key }

    /** Every yes/no A/B experiment, sorted by name. */
    fun catalogue(env: Env): List<Flag> {
        catalogue?.let { return it }
        return registry(env).values.filter { it.isAb && it.yesNo }.sortedBy { it.key }.also {
            catalogue = it
            Diary.i(id, "${it.size} yes/no A/B experiments in TikTok's list")
        }
    }

    private var settingsRead: Method? = null

    /**
     * What TikTok answers for a flag on its own: as it answered this run if it
     * asked, otherwise asked now through SettingsManager (a real name) with the
     * mod's answer kept out.
     */
    fun own(env: Env, flag: Flag): Boolean {
        (seen[flag.key] as? Boolean)?.let { return it }
        val fallback = flag.default as? Boolean ?: false
        val read = settingsRead ?: env.findClass(SETTINGS_MANAGER)?.declaredMethods?.firstOrNull { m ->
            Modifier.isStatic(m.modifiers) && m.returnType == java.lang.Boolean.TYPE &&
                m.parameterTypes.contentEquals(arrayOf(String::class.java, java.lang.Boolean.TYPE))
        }?.also { settingsRead = it } ?: return fallback
        bypass.set(true)
        return try {
            read.invoke(null, flag.key, fallback) as? Boolean ?: fallback
        } catch (t: Throwable) {
            fallback
        } finally {
            bypass.set(false)
        }
    }

    private val reads = ConcurrentHashMap<Class<*>, Method>()

    /**
     * What TikTok answers for any flag on its own, as text: numbers and text as
     * they are, a list as a JSON array, an object as JSON (by TikTok's Gson).
     * As it answered this run, else asked through SettingsManager's read for
     * the type, else the default from its list. Null when nothing is known.
     */
    fun ownText(env: Env, flag: Flag): String? {
        val value = seen[flag.key] ?: ask(env, flag) ?: flag.default
        return when (value) {
            null -> null
            is Array<*> -> org.json.JSONArray(value.map { it?.toString() }).toString()
            is Boolean, is Number, is String -> value.toString()
            is Collection<*> -> org.json.JSONArray(value.map { it?.toString() }).toString()
            else -> toJson(value) ?: value.toString()
        }
    }

    private fun ask(env: Env, flag: Flag): Any? {
        val (type, fallback) = when (flag.type) {
            "BOOLEAN" -> java.lang.Boolean.TYPE to (flag.default as? Boolean ?: false)
            "INT" -> Integer.TYPE to ((flag.default as? Number)?.toInt() ?: 0)
            "LONG" -> java.lang.Long.TYPE to ((flag.default as? Number)?.toLong() ?: 0L)
            "DOUBLE" -> java.lang.Double.TYPE to ((flag.default as? Number)?.toDouble() ?: 0.0)
            "FLOAT" -> java.lang.Float.TYPE to ((flag.default as? Number)?.toFloat() ?: 0f)
            "STRING" -> String::class.java to (flag.default as? String ?: "")
            else -> return null
        }
        val read = reads[type] ?: env.findClass(SETTINGS_MANAGER)?.declaredMethods?.firstOrNull { m ->
            Modifier.isStatic(m.modifiers) && m.parameterTypes.contentEquals(arrayOf(String::class.java, type)) &&
                (m.returnType == type || (type == String::class.java && m.returnType == String::class.java))
        }?.also { reads[type] = it } ?: return null
        bypass.set(true)
        return try {
            read.invoke(null, flag.key, fallback)
        } catch (t: Throwable) {
            null
        } finally {
            bypass.set(false)
        }
    }

    /** An object as JSON, by TikTok's Gson. */
    private fun toJson(value: Any): String? = runCatching {
        val loader = value.javaClass.classLoader
        val gsonType = Class.forName("com.google.gson.Gson", true, loader)
        val gson = gsonType.getDeclaredConstructor().newInstance()
        val utils = Class.forName("com.bytedance.mt.protector.impl.GsonProtectorUtils", true, loader)
        utils.getMethod("toJson", gsonType, Any::class.java).invoke(null, gson, value) as? String
    }.getOrNull()

    /**
     * Counts crashes in a row since the flags last changed; at three it stops
     * applying them and says so. Returns whether to go on.
     */
    private fun crashGuard(env: Env): Boolean {
        val streak = if (lastExitCrashed(env)) Prefs.experimentCrashes + 1 else 0
        if (streak < CRASHES_TO_GIVE_UP) {
            Prefs.experimentCrashes = streak
            if (Build.VERSION.SDK_INT < 30) markSurvival(env)
            return true
        }
        Prefs.flagsOn = false
        Prefs.uploadQuality = false
        Prefs.experimentCrashes = 0
        Diary.w(id, "TikTok crashed $streak times in a row with flags set by hand; they are not applied now")
        onFirstScreen(env) { activity ->
            Handler(Looper.getMainLooper()).postDelayed({
                Toast.makeText(activity, Strings.of(activity.resources).flagsTurnedOff, Toast.LENGTH_LONG).show()
            }, 2_000)
        }
        return false
    }

    /** Whether TikTok's last exit since the previous check was a crash or a freeze. */
    private fun lastExitCrashed(env: Env): Boolean {
        if (Build.VERSION.SDK_INT < 30) return !Prefs.experimentSurvived
        val since = maxOf(Prefs.experimentsSince, Prefs.experimentsChecked)
        val exits = runCatching {
            env.base.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(env.base.packageName, 0, 10)
        }.getOrNull().orEmpty()
        Prefs.experimentsChecked = System.currentTimeMillis()
        val last = exits.firstOrNull { it.processName == env.base.packageName && it.timestamp > since } ?: return false
        return last.reason == ApplicationExitInfo.REASON_CRASH || last.reason == ApplicationExitInfo.REASON_CRASH_NATIVE ||
            last.reason == ApplicationExitInfo.REASON_ANR
    }

    /** Before Android 11 there is no exit reason: a start that kept a screen open for 20 seconds counts as fine. */
    private fun markSurvival(env: Env) {
        Prefs.experimentSurvived = false
        onFirstScreen(env) { Handler(Looper.getMainLooper()).postDelayed({ Prefs.experimentSurvived = true }, 20_000) }
    }

    private fun onFirstScreen(env: Env, block: (Activity) -> Unit) {
        env.app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                env.app.unregisterActivityLifecycleCallbacks(this)
                block(activity)
            }

            override fun onActivityCreated(activity: Activity, state: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }
}
