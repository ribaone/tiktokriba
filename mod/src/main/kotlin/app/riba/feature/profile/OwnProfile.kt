package app.riba.feature.profile

import app.riba.core.Account
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Prefs
import app.riba.feature.Feature
import app.riba.hook.HookCall
import app.riba.hook.Hooks
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.Collections
import java.util.Locale
import java.util.WeakHashMap

/**
 * Your own profile as only this phone shows it: a verified check and the
 * follower, following and like counts you set. Nothing is sent: only what
 * TikTok's screens read back is changed, and only for the signed-in account.
 *
 * TikTok has two sources for these (real names throughout):
 *
 * - The User model (getFollowerCount, getFollowingCount, getTotalFavorited,
 *   getCustomVerify), read by older screens and the account switcher.
 * - The server-built profile header. Each cell parses its RelationData from
 *   JSON (the cell component and the like and following protocols, each in
 *   its one method taking a gson JsonObject) and shows getNumber(), or
 *   formats getTotalFavorite() itself. Whose profile it is lives in the
 *   page's ProfileCommonInfo (UserProfileInfo.uid), which the components and
 *   protocols hand out from a no-argument method. The check next to the name
 *   is UserAccountInfo.isVerified() of that same ProfileCommonInfo.
 *
 * So after a cell parses its data, the data is tied to its owner; the
 * RelationData getters ask the owner whose page it is. The real values stay
 * in the objects: switching a number off shows the real one at the next bind.
 */
object OwnProfile : Feature {
    override val id = "ownprofile"

    private const val USER = "com.ss.android.ugc.aweme.profile.model.User"
    private const val RELATION_DATA = "com.ss.android.ugc.profile.platform.business.header.business.info.business.relationinfo.data.RelationData"
    private const val COMMON_INFO = "com.ss.android.ugc.profile.platform.base.data.ProfileCommonInfo"
    private const val ACCOUNT_INFO = "com.ss.android.ugc.profile.platform.base.data.UserAccountInfo"
    private val PARSERS = listOf(
        "com.ss.android.ugc.profile.platform.business.header.business.info.business.relationinfo.base.RelationInfoBaseUIComponent",
        "com.ss.android.ugc.profile.platform.base.component.BaseUIComponent",
        "com.ss.android.ugc.profile.platform.standard.protocol.ProfilePlatformProtocol",
        "com.ss.android.ugc.profile.business.ur.platform.business.RelationLikeProtocol",
        "com.ss.android.ugc.profile.business.ur.platform.business.RelationFollowingProtocol",
        "com.ss.android.ugc.profile.business.ur.platform.business.RelationFollowerProtocol",
    )

    /** What a verified check says when TikTok asks why (the User model's customVerify). */
    private const val VERIFIED = "Verified account"

    private lateinit var env: Env
    private lateinit var getUid: Method

    @Volatile private var verified = false
    @Volatile private var followers: Long? = null
    @Volatile private var following: Long? = null
    @Volatile private var likes: Long? = null
    @Volatile private var hideCounts = false
    @Volatile private var exactCounts = false

    /** The signed-in uid and when it was read: looked up again every few seconds, not on every getter call. */
    @Volatile private var own: String? = null
    @Volatile private var ownAt = 0L

    /** Header data -> the component or protocol that parsed it. */
    private val owners = Collections.synchronizedMap(WeakHashMap<Any, WeakReference<Any>>())
    /** UserAccountInfo objects that belong to your own page. */
    private val ownAccounts = Collections.synchronizedMap(WeakHashMap<Any, Boolean>())

    private var relationData: Class<*>? = null
    private var dataFields: Map<String, Field> = emptyMap()
    private var commonInfo: Class<*>? = null
    private var profileInfoOf: Method? = null
    private var uidOf: Method? = null
    private val commonOf = java.util.concurrent.ConcurrentHashMap<Class<*>, java.util.Optional<Method>>()
    private val relationFields = java.util.concurrent.ConcurrentHashMap<Class<*>, List<Field>>()
    /** Classes already written to the diary once. */
    private val logged = Collections.synchronizedSet(HashSet<String>())

    override fun wants(env: Env) = env.isMainProcess

    override fun install(env: Env): Boolean {
        this.env = env
        reload()
        val user = installUser(env)
        val header = runCatching { installHeader(env) }.getOrElse { Diary.e(id, "header hooks failed", it); 0 }
        val format = runCatching { installFormat(env) }.getOrElse { Diary.e(id, "count format hook failed", it); 0 }
        Diary.i(id, "User getters: $user of 4, header hooks: $header, count format: $format")
        return user + header + format > 0
    }

    private fun installUser(env: Env): Int {
        val user = env.findClass(USER) ?: return 0.also { Diary.w(id, "no User model") }
        getUid = runCatching { user.getMethod("getUid") }.getOrNull() ?: return 0
        fun method(name: String) = user.declaredMethods.firstOrNull { it.name == name && it.parameterTypes.isEmpty() }
        var hooked = 0
        method("getFollowerCount")?.let { m -> if (Hooks.after(m) { call -> userCount(call, followers) } != null) hooked++ }
        method("getFollowingCount")?.let { m -> if (Hooks.after(m) { call -> userCount(call, following) } != null) hooked++ }
        method("getTotalFavorited")?.let { m -> if (Hooks.after(m) { call -> userCount(call, likes) } != null) hooked++ }
        method("getCustomVerify")?.let { m ->
            if (Hooks.after(m) { call ->
                    if (verified && (call.result as? String).isNullOrEmpty() && ownUser(call.thisObject)) call.result = VERIFIED
                } != null) hooked++
        }
        return hooked
    }

    private fun installHeader(env: Env): Int {
        val data = env.findClass(RELATION_DATA) ?: return 0.also { Diary.w(id, "no RelationData") }
        val common = env.findClass(COMMON_INFO) ?: return 0
        val account = env.findClass(ACCOUNT_INFO) ?: return 0
        relationData = data
        commonInfo = common
        dataFields = listOf("followerCount", "followingCount", "totalFavorite").associateWith { name ->
            data.getDeclaredField(name).apply { isAccessible = true }
        }
        profileInfoOf = common.getMethod("getUserProfileInfo")
        uidOf = profileInfoOf!!.returnType.getMethod("getUid")
        var hooked = 0

        // Who parsed which data: every method taking a gson JsonObject on the header's parsers.
        for (name in PARSERS) {
            val type = env.findClass(name) ?: continue
            type.declaredMethods.filter { m ->
                m.parameterTypes.size == 1 && m.parameterTypes[0].name.startsWith("com.google.gson.") && m.returnType == Void.TYPE &&
                    !java.lang.reflect.Modifier.isAbstract(m.modifiers)
            }.forEach { m -> if (Hooks.after(m) { call -> call.thisObject?.let(::parsed) } != null) hooked++ }
        }

        fun getter(name: String, kind: (Any) -> Char?) = data.getDeclaredMethod(name).let { m ->
            if (Hooks.after(m) { call -> headerCount(call, kind) } != null) hooked++
        }
        getter("getFollowerCount") { 'r' }
        getter("getFollowingCount") { 'g' }
        getter("getTotalFavorite") { 'l' }
        getter("getNumber", ::kindOf)

        // The check: the page's UserAccountInfo, when the page is yours, says verified.
        common.getMethod("getUserAccountInfo").let { m ->
            if (Hooks.after(m) { call ->
                    val info = call.result ?: return@after
                    if (verified && ownCommon(call.thisObject)) ownAccounts[info] = true
                } != null) hooked++
        }
        account.getMethod("isVerified").let { m ->
            if (Hooks.after(m) { call ->
                    if (verified && call.result != true && ownAccounts[call.thisObject] == true) call.result = true
                } != null) hooked++
        }
        return hooked
    }

    /** Reads the settings again after the page changes them. */
    fun reload() {
        verified = Prefs.ownVerified
        followers = Prefs.ownCount('r')
        following = Prefs.ownCount('g')
        likes = Prefs.ownCount('l')
        hideCounts = Prefs.hideCounts
        exactCounts = Prefs.exactCounts
    }

    /** Whether anything is set: the menu shows it. */
    val active: Boolean get() = verified || followers != null || following != null || likes != null

    private fun set(kind: Char) = when (kind) {
        'r' -> followers
        'g' -> following
        else -> likes
    }

    private fun userCount(call: HookCall, value: Long?) {
        value ?: return
        if (!ownUser(call.thisObject)) return
        call.result = if (call.result is Int) value.coerceAtMost(Int.MAX_VALUE.toLong()).toInt() else value
    }

    /** A header cell parsed its data: each RelationData it now holds is tied to it. */
    private fun parsed(owner: Any) {
        val data = relationData ?: return
        val fields = relationFields.getOrPut(owner.javaClass) {
            generateSequence(owner.javaClass as Class<*>?) { it.superclass }.flatMap { it.declaredFields.asSequence() }
                .filter { !java.lang.reflect.Modifier.isStatic(it.modifiers) && it.type.isAssignableFrom(data) && it.type != Any::class.java }
                .onEach { it.isAccessible = true }.toList()
        }
        for (field in fields) {
            val value = runCatching { field.get(owner) }.getOrNull() ?: continue
            if (!data.isInstance(value)) continue
            if (owners.put(value, WeakReference(owner)) == null && logged.add(owner.javaClass.name)) {
                Diary.i(id, "${owner.javaClass.simpleName} holds ${runCatching { kindOf(value) }.getOrNull() ?: "no count"}, own=${ownCommon(commonOfOwner(owner))}")
            }
        }
    }

    /** Which number a RelationData carries: the one count it has. */
    private fun kindOf(data: Any): Char? = when {
        dataFields["followerCount"]?.get(data) != null -> 'r'
        dataFields["totalFavorite"]?.get(data) != null -> 'l'
        dataFields["followingCount"]?.get(data) != null -> 'g'
        else -> null
    }

    private fun headerCount(call: HookCall, kind: (Any) -> Char?) {
        val hide = hideCounts
        val exact = exactCounts
        if (!hide && !exact && followers == null && following == null && likes == null) return
        val data = call.thisObject ?: return
        val k = runCatching { kind(data) }.getOrNull() ?: return
        val owner = owners[data]?.get()
        val own = owner != null && ownCommon(commonOfOwner(owner))
        val text = call.method.returnType == String::class.java
        if (!own && hide && owner != null) {
            // Someone else's page: a dash, as TikTok writes a count it does not have.
            call.result = if (text) "–" else null
            return
        }
        val value = if (own) set(k) else null
        if (value != null) {
            call.result = if (text) (if (exact) full(value) else compact(value)) else boxed(call, value)
            return
        }
        if (exact && text) {
            val field = when (k) {
                'r' -> "followerCount"
                'g' -> "followingCount"
                else -> "totalFavorite"
            }
            val real = runCatching { dataFields[field]?.get(data) as? Number }.getOrNull() ?: return
            call.result = full(real.toLong())
        }
    }

    /** TikTok's count formatter (anchor count.format): the number in full. */
    private fun installFormat(env: Env): Int {
        val ref = env.target.anchor("count.format") ?: return 0
        val cls = env.findClass(ref.substringBefore('#')) ?: return 0
        val m = cls.declaredMethods.firstOrNull {
            it.name == ref.substringAfter('#') && it.parameterTypes.size == 3 && it.parameterTypes[1] == Number::class.java
        } ?: return 0
        return if (Hooks.after(m) { call ->
                if (!exactCounts) return@after
                val n = (call.args[1] as? Number)?.toLong() ?: return@after
                if (n >= 0) call.result = full(n)
            } != null) 1 else 0
    }

    /** 1 234 567, grouped as the phone's language groups. */
    fun full(n: Long): String = String.format(Locale.getDefault(), "%,d", n)

    private val HookCall.method: Method get() = member as Method

    private fun boxed(call: HookCall, value: Long): Any = when (call.method.returnType) {
        java.lang.Long::class.java, java.lang.Long.TYPE -> value
        else -> value.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    /** The owner's ProfileCommonInfo, from its no-argument method returning one. */
    private fun commonOfOwner(owner: Any): Any? {
        val type = commonInfo ?: return null
        val method = commonOf.getOrPut(owner.javaClass) {
            java.util.Optional.ofNullable(
                generateSequence(owner.javaClass as Class<*>?) { it.superclass }.flatMap { it.declaredMethods.asSequence() }
                    .firstOrNull { it.parameterTypes.isEmpty() && it.returnType == type }?.apply { isAccessible = true },
            )
        }.orElse(null) ?: return null
        return runCatching { method.invoke(owner) }.getOrNull()
    }

    private fun ownCommon(common: Any?): Boolean {
        common ?: return false
        val info = runCatching { profileInfoOf?.invoke(common) }.getOrNull() ?: return false
        val uid = runCatching { uidOf?.invoke(info) as? String }.getOrNull() ?: return false
        return uid.isNotEmpty() && uid == ownUid()
    }

    private fun ownUser(user: Any?): Boolean {
        user ?: return false
        val uid = runCatching { getUid.invoke(user) as? String }.getOrNull() ?: return false
        return uid.isNotEmpty() && uid == ownUid()
    }

    private fun ownUid(): String? {
        val now = System.currentTimeMillis()
        if (own == null || now - ownAt > 5_000) {
            own = Account.uid(env)
            ownAt = now
        }
        return own
    }

    /** The signed-in account's real numbers, from the User model's fields (its getters answer with ours). */
    fun real(kind: Char): Long? {
        val user = Account.user(env) ?: return null
        val field = when (kind) {
            'r' -> "followerCount"
            'g' -> "followingCount"
            else -> "totalFavorited"
        }
        return runCatching {
            val f = user.javaClass.getDeclaredField(field).apply { isAccessible = true }
            (f.get(user) as? Number)?.toLong()
        }.getOrNull()
    }

    /** As TikTok writes counts: 9999, 12.3K, 4.5M, 1.2B. */
    fun compact(n: Long): String {
        fun short(v: Double, suffix: String) = String.format(Locale.US, "%.1f", v).removeSuffix(".0") + suffix
        return when {
            n >= 1_000_000_000 -> short(n / 1e9, "B")
            n >= 1_000_000 -> short(n / 1e6, "M")
            n >= 10_000 -> short(n / 1e3, "K")
            else -> n.toString()
        }
    }
}
