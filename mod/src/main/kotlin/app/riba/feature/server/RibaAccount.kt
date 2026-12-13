package app.riba.feature.server

import android.os.Handler
import android.os.HandlerThread
import app.riba.core.Account
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Prefs
import app.riba.core.Reflect
import app.riba.core.RibaApi
import app.riba.feature.Feature
import org.json.JSONObject

/**
 * The phone's account on the Riba server: the TikTok account signed in here.
 *
 * Signing in proves the account with a comment only it can leave: the server
 * hands out a few random words and a video (POST /v1/session/init), the mod
 * leaves them as a comment there through TikTok's own API, tells the server
 * the comment's id (POST /v1/session/verify, repeated while TikTok does not
 * show it yet) and deletes the comment whatever came of it. A sign-in that
 * fails waits before the next one, longer each time, so nobody's account
 * fills with comments.
 *
 * The token is kept per TikTok account; every start and every 10 minutes the
 * mod asks GET /v1/account for what the server holds (badge, SCAM, admin
 * rights). A token the server no longer takes is dropped and the mod signs in
 * again.
 */
object RibaAccount : Feature {
    override val id = "account"

    private const val EVERY_MS = 10 * 60_000L
    private const val RETRY_MS = 60_000L
    /** How often the server is asked whether it sees the sign-in comment. */
    private const val LOOKS = 6
    /** The wait after a failed sign-in, doubled after each one in a row, up to [SIGN_IN_WAIT_MAX_MS]. */
    private const val SIGN_IN_WAIT_MS = 15 * 60_000L
    private const val SIGN_IN_WAIT_MAX_MS = 6 * 60 * 60_000L

    private val thread by lazy { HandlerThread("riba-account").apply { start() } }
    val handler by lazy { Handler(thread.looper) }

    /** The signed-in account as the server sees it (Account in the API), or null. */
    @Volatile var account: JSONObject? = null
        private set

    @Volatile private var uid: String? = null

    /** This account's Riba token, or null when not signed in. */
    fun token(): String? = uid?.let(Prefs::ribaToken)

    /** The admin rights linked to this TikTok account (empty when it is no admin). */
    fun permissions(): Set<String> {
        val admin = account?.optJSONObject("admin") ?: return emptySet()
        val list = admin.optJSONArray("permissions") ?: return emptySet()
        return (0 until list.length()).map(list::getString).toSet()
    }

    fun can(permission: String) = permission in permissions()

    /** The badges this account owns (admins give them), oldest first. */
    fun ownedBadges(): List<Profiles.Badge> {
        val list = account?.optJSONArray("badges") ?: return emptyList()
        return (0 until list.length()).map { Profiles.parseBadge(list.getJSONObject(it)) }
    }

    /** The badge shown next to the name, or null for none. */
    fun shownBadge(): String? = account?.optJSONObject("profile")?.optJSONObject("badge")?.optString("id")

    /** The avatar frames this account owns (admins and promo codes give them), oldest first. */
    fun ownedFrames(): List<Profiles.Badge> {
        val list = account?.optJSONArray("frames") ?: return emptyList()
        return (0 until list.length()).map { Profiles.parseBadge(list.getJSONObject(it)) }
    }

    /** The name effects this account owns: each unlocks one animation of the name. */
    fun ownedEffects(): List<Profiles.Badge> {
        val list = account?.optJSONArray("effects") ?: return emptyList()
        return (0 until list.length()).map { Profiles.parseBadge(list.getJSONObject(it)) }
    }

    /** What this account may do with its name: a gradient (supporters), and which animations ("none" always). */
    class StyleRights(val gradient: Boolean, val animations: Set<String>)

    fun styleRights(): StyleRights {
        val rights = account?.optJSONObject("styleRights")
            ?: return StyleRights(ownedBadges().any { it.id == ProfileBadge.SUPPORTER }, setOf("none") + ownedEffects().mapNotNull { it.effect })
        val list = rights.optJSONArray("animations")
        val animations = (0 until (list?.length() ?: 0)).map { list!!.optString(it) }.toSet() + "none"
        return StyleRights(rights.optBoolean("gradient"), animations)
    }

    @Volatile private var catalog: Pair<Long, List<Profiles.Badge>>? = null

    /**
     * Items the server lists for anyone (GET /v1/catalog), with how to get each:
     * [then] runs on the main thread with them, or null when the server did not answer.
     * Kept for 10 minutes.
     */
    fun loadCatalog(then: (List<Profiles.Badge>?) -> Unit) {
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        catalog?.takeIf { System.currentTimeMillis() - it.first < 10 * 60_000L }?.let { kept -> return then(kept.second) }
        handler.post {
            val list = runCatching { RibaApi.get("/v1/catalog") }.getOrNull()?.takeIf { it.ok }?.json?.optJSONArray("items")
            val items = list?.let { (0 until it.length()).mapNotNull { i -> runCatching { Profiles.parseBadge(it.getJSONObject(i)) }.getOrNull() } }
            if (items != null) catalog = System.currentTimeMillis() to items else Diary.w(id, "catalog: no answer")
            main.post { then(items) }
        }
    }

    /** The frame around the avatar, or null for none. */
    fun shownFrame(): Profiles.Badge? = account?.optJSONObject("profile")?.optJSONObject("frame")?.let(Profiles::parseBadge)

    /** How the name is drawn for everyone, or null for TikTok's own. */
    fun nameStyle(): Profiles.NameStyle? = account?.optJSONObject("profile")?.optJSONObject("nameStyle")?.let(Profiles.NameStyle::parse)

    /** This account's profile as everyone sees it, from what the server last said. */
    fun profile(): Profiles.Profile? = account?.optJSONObject("profile")?.let { runCatching { Profiles.parse(it) }.getOrNull() }

    /**
     * Shows [badgeId] (one of [ownedBadges]) next to the name, or none with null.
     * [then] gets whether the server took it, on the main thread.
     */
    fun chooseBadge(badgeId: String?, then: (Boolean) -> Unit) =
        change("/v1/account/badge", JSONObject().put("badgeId", badgeId ?: JSONObject.NULL), "badge", then)

    /** Puts [frameId] (one of [ownedFrames]) around the avatar, or none with null. */
    fun chooseFrame(frameId: String?, then: (Boolean) -> Unit) =
        change("/v1/account/frame", JSONObject().put("frameId", frameId ?: JSONObject.NULL), "frame", then)

    /** Draws the name in [style] for everyone with the mod, or TikTok's own way with null. */
    fun saveNameStyle(style: Profiles.NameStyle?, then: (Boolean) -> Unit) =
        change("/v1/account/name-style", JSONObject().put("nameStyle", style?.toJson() ?: JSONObject.NULL), "name style", then)

    /** PUTs [body] to [path], which answers with the account; [then] gets whether the server took it, on the main thread. */
    private fun change(path: String, body: JSONObject, what: String, then: (Boolean) -> Unit) {
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        handler.post {
            val token = token()
            val reply = if (token == null) null else runCatching { RibaApi.put(path, body, token) }.getOrNull()
            if (reply?.ok == true) {
                account = reply.json
                // The answer carries the profile as everyone sees it now: no need to wait for the cache to run out.
                val profile = reply.json?.optJSONObject("profile")?.let { runCatching { Profiles.parse(it) }.getOrNull() }
                if (profile != null) ProfileBadge.changed(profile) else uid?.let { ProfileBadge.refresh(it) }
            } else {
                Diary.w(id, "could not change the $what: ${reply?.status} ${reply?.errorCode}")
            }
            main.post { then(reply?.ok == true) }
        }
    }

    /** What activating a promo code came to. */
    sealed class Promo {
        class Done(val badge: Profiles.Badge) : Promo()
        object NotFound : Promo()
        /** This account activated the code before. */
        object Redeemed : Promo()
        /** No activations left. */
        object Used : Promo()
        object Owned : Promo()
        object Limited : Promo()
        object Offline : Promo()
    }

    private const val PROMO_TRIES = 5
    private const val PROMO_WINDOW_MS = 60_000L
    private val promoTries = ArrayDeque<Long>()

    /** Tries left this minute (the oldest falls away a minute after it was made). */
    private fun promoTriesLeft(): Int = synchronized(promoTries) {
        val at = android.os.SystemClock.elapsedRealtime()
        while (promoTries.isNotEmpty() && at - promoTries.first() >= PROMO_WINDOW_MS) promoTries.removeFirst()
        PROMO_TRIES - promoTries.size
    }

    /**
     * Activates [code]: the server puts the badge it gives in this account's
     * inventory. A code works a set number of times, once per account. Five tries a minute: the server counts them too and refuses
     * the sixth, this only spares asking it. [then] runs on the main thread.
     */
    fun redeemPromo(code: String, then: (Promo) -> Unit) {
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        handler.post {
            val allowed = promoTriesLeft() > 0
            val result = if (!allowed) Promo.Limited else {
                synchronized(promoTries) { promoTries.addLast(android.os.SystemClock.elapsedRealtime()) }
                val token = token()
                val reply = if (token == null) null else runCatching {
                    RibaApi.post("/v1/promo/redeem", JSONObject().put("code", code), token)
                }.getOrNull()
                val json = reply?.json
                when {
                    reply == null -> Promo.Offline
                    reply.ok && json != null -> {
                        json.optJSONObject("account")?.let { mine ->
                            account = mine
                            mine.optJSONObject("profile")?.let { runCatching { Profiles.parse(it) }.getOrNull() }?.let(ProfileBadge::changed)
                        }
                        Promo.Done(Profiles.parseBadge(json.getJSONObject("badge")))
                    }
                    reply.status == 429 -> Promo.Limited
                    reply.errorCode == "promo_not_found" -> Promo.NotFound
                    reply.errorCode == "promo_redeemed" -> Promo.Redeemed
                    reply.errorCode == "promo_used" -> Promo.Used
                    reply.errorCode == "badge_owned" -> Promo.Owned
                    else -> Promo.Offline.also { Diary.w(id, "promo: ${reply.status} ${reply.errorCode}") }
                }
            }
            Diary.i(id, "promo: ${result.javaClass.simpleName}")
            main.post { then(result) }
        }
    }

    /** Where the supporter badge is bought (GET /v1/donate); null fields are ways the owners turned off. */
    data class Donate(val funpay: String?, val crypto: String?, val other: String?)

    /** The server's last answer about [Donate], kept so the page opens with it at once. */
    @Volatile var donate: Donate? = null
        private set

    /** Asks the server where to pay; [then] runs on the main thread with the links, or null when it did not answer. */
    fun loadDonate(then: (Donate?) -> Unit) {
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        handler.post {
            val json = runCatching { RibaApi.get("/v1/donate") }.getOrNull()?.takeIf { it.ok }?.json
            fun link(name: String) = json?.optString(name)?.takeIf { !json.isNull(name) && (it.startsWith("https://") || it.startsWith("http://")) }
            val links = json?.let { Donate(link("funpay"), link("crypto"), link("other")) }
            if (links != null) donate = links else Diary.w(id, "donate: no answer")
            main.post { then(links) }
        }
    }

    /** Asks the server for the account now; [then] runs on the main thread with whether it answered. */
    fun reload(env: Env, then: (Boolean) -> Unit) {
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        handler.post {
            val ok = runCatching { refresh(env) }.onFailure { Diary.e(id, "refresh failed", it) }.getOrDefault(false)
            main.post { then(ok) }
        }
    }

    /** Asks for the account again on its own thread, without waiting for an answer. */
    fun refreshNow() = handler.post { runCatching { refresh(app.riba.Riba.env) } }

    /** This account's SCAM mark, if the server has one. */
    fun scam(): Profiles.Scam? = account?.optJSONObject("profile")?.let { runCatching { Profiles.parse(it).scam }.getOrNull() }

    override fun wants(env: Env) = env.isMainProcess

    override fun install(env: Env): Boolean {
        RibaApi.init(env)
        handler.postDelayed(object : Runnable {
            override fun run() {
                val next = runCatching { refresh(env) }.onFailure { Diary.e(id, "refresh failed", it) }.getOrDefault(false)
                handler.postDelayed(this, if (next) EVERY_MS else RETRY_MS)
            }
        }, 5_000)
        Diary.i(id, "talks to the API")
        return true
    }

    /** Signs in or refreshes; true when the server answered. */
    private fun refresh(env: Env): Boolean {
        val me = Account.uid(env) ?: run {
            account = null
            uid = null
            return false
        }
        if (uid != me) RibaFish.forget()
        uid = me
        Prefs.ribaToken(me)?.let { token ->
            val reply = RibaApi.get("/v1/account", token)
            when {
                reply.ok -> {
                    account = reply.json
                    RibaFish.daily(me, token)
                    return true
                }
                reply.status == 401 -> Prefs.setRibaToken(me, null)
                else -> return false
            }
        }
        if (!Prefs.ribaSignIn) return false
        if (System.currentTimeMillis() < Prefs.ribaSignInAfter(me)) return false
        val user = Account.user(env)
        val body = JSONObject().put("uid", me)
        (Reflect.call(user, "getUniqueId") as? String)?.takeIf { it.isNotBlank() }?.let { body.put("uniqueId", it) }
        (Reflect.call(user, "getNickname") as? String)?.takeIf { it.isNotBlank() }?.let { body.put("nickname", it.take(256)) }
        val init = RibaApi.post("/v1/session/init", body)
        val challenge = init.json?.takeIf { init.ok }
        if (challenge == null) {
            Diary.w(id, "could not start signing in: ${init.status} ${init.errorCode}")
            return false
        }
        val token = signIn(env, me, challenge)
        if (token == null) {
            val fails = Prefs.ribaSignInFails(me) + 1
            val wait = minOf(SIGN_IN_WAIT_MS shl minOf(fails - 1, 4), SIGN_IN_WAIT_MAX_MS)
            Prefs.setRibaSignIn(me, System.currentTimeMillis() + wait, fails)
            Diary.w(id, "not signed in ($fails in a row), next try in ${wait / 60_000} min")
            return false
        }
        Prefs.setRibaSignIn(me, 0, 0)
        Prefs.setRibaToken(me, token.getString("token"))
        account = token.getJSONObject("account")
        Diary.i(id, "signed in as $me (${token.optString("method")})")
        return true
    }

    /**
     * Leaves the challenge's words as a comment, has the server read it and
     * deletes it again. The server's answer with the token, or null.
     */
    private fun signIn(env: Env, me: String, challenge: JSONObject): JSONObject? {
        val sessionId = challenge.getString("sessionId")
        val cid = runCatching { TikTokComments.publish(env, challenge.getString("videoId"), challenge.getString("text")) }
            .getOrElse {
                Diary.w(id, "could not leave the sign-in comment", it)
                return null
            }
        Diary.i(id, "sign-in comment $cid left")
        try {
            for (look in 0 until LOOKS) {
                Thread.sleep(if (look == 0) 2_500L else 5_000L)
                // Signed out or switched accounts meanwhile: this sign-in is of no use.
                if (Account.uid(env) != me) return null
                val reply = RibaApi.post(
                    "/v1/session/verify", JSONObject().put("sessionId", sessionId).put("commentId", cid), readTimeoutMs = 45_000
                )
                if (reply.ok) return reply.json
                when (reply.errorCode) {
                    "not_verified_yet", "tiktok_unavailable", "too_often", "rate_limited" -> continue
                    null -> if (reply.status == -1) continue
                }
                Diary.w(id, "sign-in refused: ${reply.status} ${reply.errorCode}")
                return null
            }
            Diary.w(id, "TikTok did not show the sign-in comment in time")
            return null
        } finally {
            runCatching { TikTokComments.delete(env, cid) }
                .onSuccess { Diary.i(id, "sign-in comment $cid deleted") }
                .onFailure { Diary.w(id, "could not delete the sign-in comment $cid", it) }
        }
    }
}
