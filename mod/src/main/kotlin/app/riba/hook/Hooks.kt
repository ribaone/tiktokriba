package app.riba.hook

import app.riba.core.Diary
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Member
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * One call of a hooked method, as the hooks see it.
 *
 * Setting [result] or [throwable] in [MethodHook.before] means the original is
 * not called at all; in [MethodHook.after] it replaces what the original gave.
 */
class HookCall internal constructor(
    val member: Member,
    val thisObject: Any?,
    val args: Array<Any?>,
    private val original: Method,
) {
    internal var decided = false
        private set

    var result: Any? = null
        set(value) {
            field = value
            throwable = null
            decided = true
        }

    var throwable: Throwable? = null
        set(value) {
            field = value
            decided = true
        }

    @Suppress("UNCHECKED_CAST")
    fun <T> arg(index: Int): T = args[index] as T

    /** Calls the real method (with the current [args]), bypassing every hook. */
    fun invokeOriginal(): Any? = try {
        original.invoke(thisObject, *args)
    } catch (e: InvocationTargetException) {
        throw e.targetException
    }

    internal fun runOriginal() {
        try {
            result = original.invoke(thisObject, *args)
        } catch (e: InvocationTargetException) {
            throwable = e.targetException
        }
    }
}

abstract class MethodHook {
    open fun before(call: HookCall) {}
    open fun after(call: HookCall) {}
}

fun interface Unhook {
    fun unhook()
}

/**
 * The hook API every feature uses. A member is hooked in ART once; any number
 * of [MethodHook]s can sit on it. A hook that throws is written to the diary
 * and skipped: TikTok never sees our exceptions.
 */
object Hooks {
    private val hooked = ConcurrentHashMap<Member, HookedMember>()

    @Volatile
    private var loaded = false

    val ready: Boolean get() = loaded && NativeBridge.isReady()

    internal fun load(): Boolean {
        if (loaded) return ready
        loaded = runCatching { System.loadLibrary("riba") }
            .onFailure { Diary.e("hooks", "libriba.so did not load", it) }
            .isSuccess
        return ready
    }

    fun hook(member: Member, hook: MethodHook): Unhook? {
        if (!ready) return null
        val record = hooked[member] ?: synchronized(this) {
            hooked[member] ?: HookedMember.install(member)?.also { hooked[member] = it }
        } ?: return null
        record.hooks += hook
        return Unhook { record.hooks -= hook }
    }

    /** Every declared method of [cls] called [name], whatever its parameters. */
    fun hookAll(cls: Class<*>, name: String, hook: MethodHook): Int =
        cls.declaredMethods.count { it.name == name && hook(it, hook) != null }

    fun before(member: Member, block: (HookCall) -> Unit) = hook(member, object : MethodHook() {
        override fun before(call: HookCall) = block(call)
    })

    fun after(member: Member, block: (HookCall) -> Unit) = hook(member, object : MethodHook() {
        override fun after(call: HookCall) = block(call)
    })

    /** Makes ART run [member] interpreted, so a hooked method inlined into it is honoured. */
    fun deoptimize(member: Member): Boolean = ready && NativeBridge.deoptimize(member)
}

/** What LSPlant calls instead of the target: one per hooked member. */
internal class HookedMember private constructor(private val member: Member) {
    val hooks = CopyOnWriteArrayList<MethodHook>()
    private lateinit var original: Method
    private val isStatic = Modifier.isStatic(member.modifiers)

    /** Entry point for LSPlant's generated stub: `Object callback(Object[])`. */
    fun callback(raw: Array<Any?>): Any? {
        val thisObject = if (isStatic) null else raw[0]
        val args = if (isStatic) raw else raw.copyOfRange(1, raw.size)
        val call = HookCall(member, thisObject, args, original)

        val snapshot = hooks.toTypedArray()
        var ran = 0
        for (hook in snapshot) {
            try {
                hook.before(call)
            } catch (t: Throwable) {
                Diary.e("hooks", "before ${member.name}", t)
            }
            ran++
            if (call.decided) break
        }
        if (!call.decided) call.runOriginal()
        for (i in ran - 1 downTo 0) {
            val result = call.result
            val throwable = call.throwable
            try {
                snapshot[i].after(call)
            } catch (t: Throwable) {
                Diary.e("hooks", "after ${member.name}", t)
                if (throwable != null) call.throwable = throwable else call.result = result
            }
        }
        call.throwable?.let { throw it }
        return call.result
    }

    companion object {
        private val callbackMethod: Method =
            HookedMember::class.java.getDeclaredMethod("callback", Array<Any?>::class.java)

        fun install(member: Member): HookedMember? {
            val record = HookedMember(member)
            val backup = NativeBridge.hook(member, record, callbackMethod)
            if (backup !is Method) {
                Diary.e("hooks", "could not hook $member")
                return null
            }
            backup.isAccessible = true
            record.original = backup
            return record
        }
    }
}
