package app.riba.core

import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

/**
 * Small reflection helpers for TikTok's models, which keep their real getter
 * names (Aweme.getVideo, UrlModel.getUrlList, ...). Lookups are cached.
 */
object Reflect {
    /** Found methods; a class without one maps to [NONE] (the map takes no nulls). */
    private val methods = ConcurrentHashMap<Pair<Class<*>, String>, Any>()
    private val NONE = Any()

    /** obj.name() for a public no-argument method, or null if there is none or it throws. */
    fun call(obj: Any?, name: String): Any? {
        obj ?: return null
        val m = methods.getOrPut(obj.javaClass to name) {
            runCatching { obj.javaClass.getMethod(name) }.getOrNull() ?: NONE
        } as? Method ?: return null
        return runCatching { m.invoke(obj) }.getOrNull()
    }

    /** The first instance field of [type] declared on [obj]'s class or a superclass. */
    fun fieldOfType(obj: Any, type: Class<*>): Field? {
        var c: Class<*>? = obj.javaClass
        while (c != null && c != Any::class.java) {
            c.declaredFields.firstOrNull { !java.lang.reflect.Modifier.isStatic(it.modifiers) && type.isAssignableFrom(it.type) }
                ?.let { return it.apply { isAccessible = true } }
            c = c.superclass
        }
        return null
    }

    fun field(obj: Any, name: String): Field? {
        var c: Class<*>? = obj.javaClass
        while (c != null) {
            runCatching { return c.getDeclaredField(name).apply { isAccessible = true } }
            c = c.superclass
        }
        return null
    }
}
