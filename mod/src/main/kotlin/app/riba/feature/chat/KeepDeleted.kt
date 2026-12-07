package app.riba.feature.chat

import android.view.View
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Prefs
import app.riba.core.Reflect
import app.riba.feature.Feature
import app.riba.feature.streak.Streaks
import app.riba.hook.Hooks
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap

/**
 * Messages the other person unsends stay readable, faded.
 *
 * When a message is unsent, TikTok keeps it on the phone and only marks it
 * (isRecalled(), real name). The chat gives each message to the first protocol
 * whose check (getMsgHandlerCheck(), real name) accepts it, and that protocol
 * must make its row: the "unsent" protocol (anchor "im.recall": the one whose
 * cell is RecallMessagePowerCell) comes first and shows a placeholder. With the
 * switch on, its check turns down other people's unsent messages, so they reach
 * the protocol for their type and keep the cell they had; once bound, that cell
 * is drawn at [Prefs.deletedAlpha]. A message is turned down only when one of
 * the type checks (anchor "im.typecheck") takes it, so every message still
 * finds a protocol. Your own unsent messages stay unsent.
 */
object KeepDeleted : Feature {
    override val id = "deleted"

    private const val POWER_CELL = "com.bytedance.ies.powerlist.PowerCell"
    private const val FADED = 0x52494242 // "RIBB": a view this feature faded

    private var messageClass: Class<*>? = null
    /** Per row-item class, the field holding its IM message; NONE when it has none (a map cannot hold null). */
    private val messageField = ConcurrentHashMap<Class<*>, Any>()
    private val NONE = Any()

    override fun wants(env: Env) = env.isMainProcess

    override fun install(env: Env): Boolean {
        val protocol = env.target.anchor("im.recall")?.let(env::findClass)
        val map = protocol?.declaredMethods?.firstOrNull { it.name == "mapToPowerItem" && it.parameterTypes.size == 3 }
        val getCheck = protocol?.declaredMethods?.firstOrNull { it.name == "getMsgHandlerCheck" && it.parameterTypes.isEmpty() }
        val typeCheck = env.target.anchor("im.typecheck")?.let(env::findClass)
        val cell = env.findClass(POWER_CELL)
        if (map == null || getCheck == null || typeCheck == null || cell == null) {
            Diary.w(id, "no unsent-message protocol (anchors im.recall, im.typecheck)")
            return false
        }
        val message = map.parameterTypes[1]
        messageClass = message
        val isRecalled = message.getMethod("isRecalled")
        val sender = message.getMethod("getSender")
        val checkType = getCheck.returnType
        val accepts: Method = checkType.methods.single { it.returnType == java.lang.Boolean.TYPE && it.parameterTypes.size == 1 }

        // Every type check TikTok makes: a turned-down message must be taken by one.
        val typeChecks = Collections.synchronizedMap(WeakHashMap<Any, Boolean>())
        typeCheck.declaredConstructors.forEach { c -> Hooks.after(c) { call -> call.thisObject?.let { typeChecks[it] = true } } }
        fun takenByType(msg: Any): Boolean = synchronized(typeChecks) { typeChecks.keys.toList() }.any { check ->
            runCatching { accepts.invoke(check, msg) == true }.getOrDefault(false)
        }

        val wrapped = Collections.synchronizedMap(WeakHashMap<Any, Any>())
        val passed = Hooks.after(getCheck) { call ->
            val original = call.result ?: return@after
            call.result = wrapped.getOrPut(original) {
                Proxy.newProxyInstance(checkType.classLoader, arrayOf(checkType)) { proxy, m, args ->
                    when {
                        m.name == accepts.name && m.parameterTypes.size == 1 && m.returnType == java.lang.Boolean.TYPE -> {
                            val msg = args!![0]
                            val claims = accepts.invoke(original, msg) == true
                            claims && !(msg != null && passOn(msg, isRecalled, sender) && takenByType(msg))
                        }
                        m.name == "equals" -> proxy === args?.getOrNull(0)
                        m.name == "hashCode" -> System.identityHashCode(proxy)
                        m.name == "toString" -> "riba:$original"
                        else -> m.invoke(original, *(args ?: emptyArray()))
                    }
                }
            }
        } != null

        val bind = cell.declaredMethods.firstOrNull { it.name == "onBindViewHolder" }
        val itemField = runCatching { cell.getDeclaredField("item").apply { isAccessible = true } }.getOrNull()
        val faded = if (bind != null && itemField != null) {
            Hooks.after(bind) { call ->
                val holder = call.thisObject ?: return@after
                val view = Reflect.field(holder, "itemView")?.get(holder) as? View ?: return@after
                val msg = itemField.get(holder)?.let(::messageOf)
                val unsent = msg != null && Prefs.keepDeleted && isRecalled.invoke(msg) == true
                if (unsent) {
                    view.alpha = Prefs.deletedAlpha
                    view.setTag(FADED, true)
                } else if (view.getTag(FADED) != null) {
                    view.alpha = 1f
                    view.setTag(FADED, null)
                }
            } != null
        } else {
            false
        }
        Diary.i(id, "protocol: $passed, fading: $faded")
        return passed
    }

    /** Someone else's unsent message, with the switch on. */
    private fun passOn(msg: Any, isRecalled: Method, sender: Method): Boolean {
        if (!Prefs.keepDeleted) return false
        if (runCatching { isRecalled.invoke(msg) == true }.getOrDefault(false).not()) return false
        val me = Streaks.me() ?: return false
        return runCatching { sender.invoke(msg) as? Long }.getOrNull() != me
    }

    /** The IM message a chat row is about, if it is one. */
    private fun messageOf(item: Any): Any? {
        val type = messageClass ?: return null
        if (type.isInstance(item)) return item
        val f = messageField.getOrPut(item.javaClass) {
            var c: Class<*>? = item.javaClass
            var found: Field? = null
            while (c != null && found == null) {
                found = c.declaredFields.firstOrNull { type.isAssignableFrom(it.type) }?.apply { isAccessible = true }
                c = c.superclass
            }
            found ?: NONE
        }
        return (f as? Field)?.get(item)
    }
}
