package app.riba.feature.streak

import app.riba.core.Diary
import app.riba.core.Env
import java.lang.reflect.Method
import java.lang.reflect.ParameterizedType
import java.lang.reflect.Proxy
import java.lang.reflect.WildcardType
import java.util.concurrent.atomic.AtomicBoolean

/**
 * TikTok's streaks (the fire next to a chat), read and kept going through
 * TikTok's own objects.
 *
 * Reading: TikTok keeps every streak in its IM database; one object, its
 * streak store, reads them as StreakData for the kinds of chat it is asked
 * about. The patcher finds the static field that holds the store and the name
 * of that read (anchors "streak.store", "streak.list"); the kinds are the
 * constants of the enum in the read's generic signature (user chats, group chats).
 *
 * Keeping a streak: the spark TikTok's own chat action bar sends, through
 * ILightInteractionPlatformService, which TikTok's service registry hands out.
 *
 * Times in StreakData are seconds, on the phone's clock, as TikTok compares them.
 */
object Streaks {
    /**
     * What [spark] reports when TikTok answered with nothing sent: the chat was not
     * loaded from its database yet (TikTok hands the send a chat with shortId 0).
     */
    const val NOT_LOADED = "TikTok sent nothing (chat not loaded)"

    /** The light interaction TikTok sends for a streak; the same key its action bar uses. */
    private const val SPARK = "spark_v1"

    private const val STREAK_DATA = "com.ss.android.ugc.aweme.im.streak.api.StreakData"
    private const val ACCOUNT = "com.ss.android.ugc.aweme.AccountUtilsService"
    private const val REGISTRY = "com.ss.android.ugc.aweme.framework.services.PluggableExtentionKt"
    private const val USER_DEPS = "com.ss.android.ugc.aweme.im.chatlist.impl.model.SessionConverterDeps"
    private const val IM_USER = "com.ss.android.ugc.aweme.im.contacts.api.model.IMUser"
    private const val LIGHT_INTERACTION = "com.ss.android.ugc.aweme.im.lightinteract.api.platform.service.ILightInteractionPlatformService"
    /** TikTok's streak service (real name): what the chat list asks for a chat's streak. */
    private const val STREAK_SERVICE = "com.ss.android.ugc.aweme.im.streak.api.IStreakService"

    enum class State {
        /** Already kept for this day: nothing to do until the next one starts. */
        SAFE,

        /** Needs today's part, or it ends at [Streak.endAt]. */
        AT_RISK,

        /** Ended. */
        LOST,

        /** No streak (yet) or nothing TikTok would show. */
        NONE,
    }

    class Streak(
        val convId: String,
        val days: Int,
        val activeStart: Long,
        val activeBefore: Long,
        val endAt: Long,
        /** Each person in the chat, by uid, with when (seconds) they last did their part. */
        val lastPart: Map<Long, Long>,
    ) {
        /** What TikTok shows for this streak now. */
        fun state(now: Long): State = when {
            days == 0 || lastPart.isEmpty() -> State.NONE
            now >= endAt -> State.LOST
            now >= activeBefore -> State.AT_RISK
            now >= activeStart -> State.SAFE
            else -> State.NONE
        }

        /** Whether the streak needs a part from [me] now: at risk, and mine is not in yet. */
        fun needsMe(me: Long, now: Long): Boolean = state(now) == State.AT_RISK && (lastPart[me] ?: 0L) < activeBefore

        /** The other person, in a chat of two. */
        fun peer(me: Long): Long? = lastPart.keys.singleOrNull { it != me }

        override fun toString() =
            "Streak(conv=$convId, days=$days, activeStart=$activeStart, activeBefore=$activeBefore, endAt=$endAt, lastPart=$lastPart)"
    }

    private var storeField: java.lang.reflect.Field? = null
    private var list: Method? = null
    private var kinds: List<Any> = emptyList()
    private var streakData: Class<*>? = null
    private var account: Any? = null
    private var accountUid: Method? = null
    private var registry: Method? = null
    private var lightInteraction: Class<*>? = null
    private var send: Method? = null
    private var userDeps: Any? = null
    private var userLookup: Method? = null
    private var streakService: Class<*>? = null
    private var current: Method? = null

    /** Finds everything; returns what is missing, empty when all is there. */
    val ready: Boolean get() = storeField != null && list != null && send != null && accountUid != null

    fun init(env: Env): List<String> {
        val missing = mutableListOf<String>()
        streakData = env.findClass(STREAK_DATA) ?: run { missing += "StreakData"; null }

        val holder = env.target.anchor("streak.store")
        val read = env.target.anchor("streak.list")
        if (holder == null || read == null) {
            missing += "anchor streak.store"
        } else {
            runCatching {
                val (cls, field) = holder.split('#', limit = 2)
                val f = env.findClass(cls)!!.getDeclaredField(field).apply { isAccessible = true }
                val owner = f.type
                val m = owner.getDeclaredMethod(read, List::class.java).apply { isAccessible = true }
                // The kinds of chat: List<? extends Kind>.
                val arg = (m.genericParameterTypes[0] as ParameterizedType).actualTypeArguments[0]
                val kind = ((arg as? WildcardType)?.upperBounds?.firstOrNull() ?: arg) as Class<*>
                kinds = kind.enumConstants.orEmpty().filter { (it as Enum<*>).name in setOf("USER", "CONVERSATION") }
                list = m
                storeField = f
                if (kinds.isEmpty()) missing += "chat kinds in ${kind.name}"
            }.onFailure {
                Diary.w("streak", "streak store", it)
                missing += "streak store"
            }
        }

        runCatching {
            val cls = env.findClass(ACCOUNT)!!
            account = cls.getDeclaredConstructor().newInstance()
            accountUid = cls.getMethod("getCurUserId")
        }.onFailure { missing += "account" }

        // Names are a nicety: without them the list shows uids.
        runCatching {
            val cls = env.findClass(USER_DEPS)!!
            val imUser = env.findClass(IM_USER)!!
            userLookup = cls.methods.single { it.parameterTypes.contentEquals(arrayOf(String::class.java)) && it.returnType == imUser }
            userDeps = cls.getDeclaredConstructor().newInstance()
        }.onFailure { Diary.w("streak", "no user names", it) }

        runCatching {
            registry = env.findClass(REGISTRY)!!.getMethod("pluggableSpiForReal", Class::class.java)
            val service = env.findClass(LIGHT_INTERACTION)!!
            lightInteraction = service
            // send(interaction, convId, uid, extra, tracking, reference, attachment, video, index, callback, header)
            val candidates = service.methods.filter { m ->
                val p = m.parameterTypes
                p.size == 11 && m.returnType == Void.TYPE &&
                    p[0] == String::class.java && p[1] == String::class.java && p[2] == String::class.java &&
                    p[3] == Map::class.java && p[4] == Map::class.java && p[9].isInterface
            }
            send = candidates.singleOrNull() ?: error("${candidates.size} send methods")
        }.onFailure {
            Diary.w("streak", "light interaction", it)
            missing += "spark"
        }
        // The store's list is what the IM database had at its last full sync, which can be
        // days old (TikTok 48 keeps it no longer up to date); each chat's streak as TikTok
        // shows it comes from the streak service: (convId, boolean) -> StreakData.
        runCatching {
            val service = env.findClass(STREAK_SERVICE)!!
            current = service.methods.single { m ->
                m.returnType == streakData && m.parameterTypes.contentEquals(arrayOf(String::class.java, java.lang.Boolean.TYPE))
            }
            streakService = service
        }.onFailure { Diary.w("streak", "no live streak lookup: the list may be out of date", it) }
        return missing
    }

    /** The signed-in account's uid, or null when nobody is signed in. */
    fun me(): Long? = runCatching { (accountUid?.invoke(account) as? String)?.toLongOrNull()?.takeIf { it > 0 } }.getOrNull()

    /** Every streak TikTok knows of, as of its last sync. */
    fun all(): List<Streak> {
        val store = storeField?.get(null) ?: return emptyList()
        val raw = list?.invoke(store, kinds) as? List<*> ?: return emptyList()
        val service = streakService?.let { runCatching { registry?.invoke(null, it) }.getOrNull() }
        // The store answers per kind of chat, so a streak can come back more than once.
        return raw.mapNotNull { it?.let(::read) }.distinctBy { it.convId }.map { stored ->
            val live = service?.let { runCatching { current?.invoke(it, stored.convId, false) }.getOrNull() }
            live?.let(::read)?.takeIf { it.convId == stored.convId } ?: stored
        }
    }

    /** The name TikTok shows for [uid] (their display name), from its contact cache. */
    fun name(uid: Long): String? = runCatching {
        val user = userLookup?.invoke(userDeps, uid.toString()) ?: return null
        (user.javaClass.getMethod("getDisplayName").invoke(user) as? String)?.takeIf { it.isNotBlank() }
            ?: (user.javaClass.getMethod("getUniqueId").invoke(user) as? String)?.let { "@$it" }
    }.getOrNull()

    private fun read(data: Any): Streak? {
        val c = data.javaClass
        fun long(name: String) = runCatching { c.getField(name).getLong(data) }.getOrDefault(0L)
        val conv = runCatching { c.getField("convId").get(data) as? String }.getOrNull()?.takeIf { it.isNotBlank() } ?: return null
        val parts = (runCatching { c.getField("userStreak").get(data) as? List<*> }.getOrNull()).orEmpty()
            .filterNotNull()
            .associate { u -> u.javaClass.getField("uid").getLong(u) to u.javaClass.getField("timestamp").getLong(u) }
        return Streak(
            convId = conv,
            days = runCatching { c.getField("streak").getInt(data) }.getOrDefault(0),
            activeStart = long("activeStart"),
            activeBefore = long("activeBefore"),
            endAt = long("endAt"),
            lastPart = parts,
        )
    }

    /**
     * Sends TikTok's streak spark into the chat [convId], or, without one, to the
     * user [uid]. [done] gets whether TikTok reported it sent.
     */
    fun spark(convId: String?, uid: String?, done: (Boolean, String) -> Unit) {
        val m = send ?: return done(false, "no send")
        val service = registry?.invoke(null, lightInteraction) ?: return done(false, "no light interaction service")
        // The same tracking TikTok's action bar attaches to a spark.
        val tracking = hashMapOf(
            "interaction_type" to "quick_reaction",
            "interaction_name" to "spark",
            "message_from" to "spark",
        )
        val answered = AtomicBoolean(false)
        fun finish(ok: Boolean, detail: String) {
            if (answered.compareAndSet(false, true)) done(ok, detail)
        }
        // TikTok reports a send through this listener: the message added, then sent,
        // then a result for the whole send, (chat, messages, failures by message);
        // or (chat, message, error) when it failed.
        val callback = m.parameterTypes[9].let { type ->
            Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { proxy, method, args ->
                when (method.name) {
                    "equals" -> proxy === args?.get(0)
                    "hashCode" -> System.identityHashCode(proxy)
                    "toString" -> "riba spark listener"
                    else -> {
                        val p = method.parameterTypes
                        val a = args.orEmpty()
                        when {
                            p.size == 3 && List::class.java.isAssignableFrom(p[1]) && Map::class.java.isAssignableFrom(p[2]) -> {
                                // Sent only when a message went out: with the chat not loaded yet
                                // TikTok answers with no messages and no failures.
                                val sent = (a[1] as? List<*>).orEmpty()
                                val failures = a[2] as? Map<*, *>
                                when {
                                    !failures.isNullOrEmpty() -> finish(false, failures.values.joinToString())
                                    sent.isEmpty() -> finish(false, NOT_LOADED)
                                    else -> finish(true, "")
                                }
                            }
                            p.size == 3 -> finish(false, a[2]?.toString().orEmpty())
                        }
                        Diary.i("streak", "spark ${convId ?: uid}: ${method.name}(${a.joinToString { it?.toString()?.take(120) ?: "null" }})")
                        defaultOf(method.returnType)
                    }
                }
            }
        }
        runCatching { m.invoke(service, SPARK, convId, uid, null, tracking, null, null, null, null, callback, null) }
            .onFailure {
                Diary.e("streak", "spark ${convId ?: uid} failed", it)
                done(false, it.toString())
            }
    }

    private fun defaultOf(type: Class<*>): Any? = when (type) {
        java.lang.Boolean.TYPE -> false
        Integer.TYPE -> 0
        java.lang.Long.TYPE -> 0L
        java.lang.Float.TYPE -> 0f
        java.lang.Double.TYPE -> 0.0
        java.lang.Short.TYPE -> 0.toShort()
        java.lang.Byte.TYPE -> 0.toByte()
        Character.TYPE -> 0.toChar()
        else -> null
    }
}
