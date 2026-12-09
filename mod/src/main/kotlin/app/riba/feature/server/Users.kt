package app.riba.feature.server

import java.lang.reflect.Field
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap

/**
 * The TikTok User a list row's item is about: the item itself, or a field of
 * it, or a field of a field (a notice holding its user, a card holding its
 * model). Where it is is worked out once per item class and kept, so a bind
 * costs a few field reads.
 */
object Users {
    private const val DEPTH = 2
    private val paths = ConcurrentHashMap<Class<*>, List<Field>>()
    /** No user anywhere in items of this class. */
    private val NONE = emptyList<Field>()

    /** TikTok's User, or a stream's (livesdk has its own). */
    class Kinds(val types: List<Class<*>>) {
        fun isInstance(o: Any?) = o != null && types.any { it.isInstance(o) }
        fun isAssignableFrom(type: Class<*>) = types.any { it.isAssignableFrom(type) }
    }

    fun of(item: Any, user: Kinds): Any? {
        if (user.isInstance(item)) return item
        val path = paths.getOrPut(item.javaClass) { find(item.javaClass, user, DEPTH) ?: NONE }
        if (path.isEmpty()) return notice(item, user)
        var at: Any? = item
        for (field in path) at = at?.let { runCatching { field.get(it) }.getOrNull() } ?: break
        // A field typed User may be empty in this item (a notice keeps its people elsewhere).
        return at?.takeIf { user.isInstance(it) } ?: notice(item, user)
    }

    /** Notice rows' classes, and where their notice (MusNotice, real name) is in them; null: none. */
    private val notices = ConcurrentHashMap<Class<*>, java.util.Optional<Field>>()

    /**
     * A notification (activity: likes, comments, mentions, follows): the item
     * holds a MusNotice, whose templateNotice.uiTemplate.titleTemplate.fromUsers
     * (real names) are the people who did it, the first one named first. Its
     * userId is whom the notice is for: you.
     */
    private fun notice(item: Any, user: Kinds): Any? {
        val field = notices.getOrPut(item.javaClass) {
            java.util.Optional.ofNullable(fields(item.javaClass).firstOrNull { it.type.simpleName == "MusNotice" })
        }.orElse(null) ?: return null
        var at: Any? = runCatching { field.get(item) }.getOrNull()
        for (name in listOf("templateNotice", "uiTemplate", "titleTemplate", "fromUsers")) {
            at = at?.let { o -> runCatching { app.riba.core.Reflect.field(o, name)?.get(o) }.getOrNull() } ?: return null
        }
        return (at as? List<*>)?.firstOrNull()?.takeIf { user.isInstance(it) }
    }

    private fun find(type: Class<*>, user: Kinds, depth: Int): List<Field>? {
        val fields = fields(type)
        fields.firstOrNull { user.isAssignableFrom(it.type) }?.let { return listOf(it) }
        if (depth <= 1) return null
        for (field in fields) {
            if (!ours(field.type)) continue
            find(field.type, user, depth - 1)?.let { return listOf(field) + it }
        }
        return null
    }

    /** Instance fields of [type] and its parents, made readable. */
    private fun fields(type: Class<*>): List<Field> {
        val out = ArrayList<Field>()
        var c: Class<*>? = type
        while (c != null && c != Any::class.java) {
            c.declaredFields.filterTo(out) { !Modifier.isStatic(it.modifiers) && !it.type.isPrimitive }
            c = c.superclass
        }
        out.forEach { runCatching { it.isAccessible = true } }
        return out
    }

    /** TikTok's own models, worth looking into (not the platform's, not Kotlin's). */
    private fun ours(type: Class<*>) = !type.isPrimitive && !type.isArray && !type.isInterface &&
        type.name.let { it.startsWith("com.ss.") || it.startsWith("com.bytedance.") || it.startsWith("X.") }
}
