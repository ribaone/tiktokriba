package app.riba.feature.text

import android.os.Handler
import android.os.Looper
import app.riba.BuildConfig
import app.riba.core.Diary
import app.riba.core.Env
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * What tiktok.com's own page of an account says about it: some of it the app
 * never gets for other people (when the username and name were last changed,
 * the exact sign-up time, the account's region). The page (tiktok.com/@name, or
 * tiktok.com/share/user/<uid>, which redirects there) carries the account in its
 * hydration JSON: <script id="__UNIVERSAL_DATA_FOR_REHYDRATION__">, scope
 * "webapp.user-detail", the same thing the Riba server reads.
 *
 * Asked for only when someone opens a profile's info: from the Riba server, which
 * reads the page itself and remembers it for a day, or from this phone when the
 * server cannot answer (TikTok mostly turns phones away). Kept here too:
 * in memory and in TikTok's cache folder, 12 hours for an account found, 1 hour
 * for one that does not exist; a failure (a captcha page, no network) is not kept.
 */
object TikTokWeb {
    private const val TAG = "tiktokweb"
    private const val FOUND_MS = 12 * 3_600_000L
    private const val MISSING_MS = 3_600_000L
    private const val MAX_BYTES = 4 * 1024 * 1024
    private const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    private val HYDRATION = Regex("""<script\b[^>]*\bid="__UNIVERSAL_DATA_FOR_REHYDRATION__"[^>]*>([\s\S]*?)</script>""")

    /** The account as the page has it: userInfo.user, userInfo.stats and userInfo.statsV2. */
    class Account(val user: JSONObject, val stats: JSONObject, val exact: JSONObject) {
        fun text(key: String): String? = user.optString(key).trim().takeIf { it.isNotEmpty() }

        /** Seconds since 1970 under [key], or null. */
        fun seconds(key: String): Long? = user.optLong(key, 0L).takeIf { it > 0 }

        fun flag(key: String): Boolean? = if (user.has(key)) user.optBoolean(key) else null

        /** statsV2 has exact counts as strings; stats rounds them for display. */
        fun count(vararg keys: String): Long? = keys.firstNotNullOfOrNull { k ->
            exact.optString(k).takeIf { it.matches(Regex("\\d{1,18}")) }?.toLong() ?: stats.optLong(k, -1L).takeIf { it >= 0 && stats.has(k) }
        }

        fun toJson(): JSONObject = JSONObject().put("user", user).put("stats", stats).put("statsV2", exact)

        companion object {
            fun of(json: JSONObject) = Account(
                json.optJSONObject("user") ?: JSONObject(), json.optJSONObject("stats") ?: JSONObject(), json.optJSONObject("statsV2") ?: JSONObject(),
            )
        }
    }

    sealed class Result {
        class Found(val account: Account) : Result()
        object Missing : Result()
        class Failed(val reason: String) : Result()
    }

    private class Kept(val result: Result, val at: Long)

    private val memory = ConcurrentHashMap<String, Kept>()
    private val waiting = HashMap<String, MutableList<(Result) -> Unit>>()
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "riba-tiktokweb").apply { isDaemon = true } }
    private val main = Handler(Looper.getMainLooper())

    private fun fresh(kept: Kept?): Result? {
        kept ?: return null
        val age = System.currentTimeMillis() - kept.at
        val limit = when (kept.result) {
            is Result.Found -> FOUND_MS
            Result.Missing -> MISSING_MS
            is Result.Failed -> return null
        }
        return kept.result.takeIf { age in 0 until limit }
    }

    /** Kept and still fresh, without asking: for a sheet to show at once what is known. */
    fun cached(uid: String): Result? = fresh(memory[uid])

    /** [then] gets what tiktok.com says about [uid] (whose @username is [handle], if known), on the main thread. */
    fun get(env: Env, uid: String, handle: String?, then: (Result) -> Unit) {
        cached(uid)?.let { return then(it) }
        synchronized(waiting) {
            val list = waiting[uid]
            if (list != null) {
                list += then
                return
            }
            waiting[uid] = mutableListOf(then)
        }
        worker.execute {
            val result = runCatching { fromDisk(env, uid) ?: fetch(uid, handle).also { keep(env, uid, it) } }
                .getOrElse { Result.Failed(it.toString()) }
            if (result is Result.Failed) Diary.w(TAG, "$uid: ${result.reason}")
            val callbacks = synchronized(waiting) { waiting.remove(uid) }.orEmpty()
            main.post { callbacks.forEach { runCatching { it(result) } } }
        }
    }

    private fun folder(env: Env) = File(env.app.cacheDir, "riba-tiktokweb")

    private fun fromDisk(env: Env, uid: String): Result? {
        val file = File(folder(env), "$uid.json")
        if (!file.isFile) return null
        val json = runCatching { JSONObject(file.readText()) }.getOrNull() ?: return null
        val result = if (json.optBoolean("missing")) Result.Missing else Result.Found(Account.of(json.optJSONObject("account") ?: return null))
        val kept = Kept(result, json.optLong("at"))
        return fresh(kept)?.also { memory[uid] = kept }
    }

    private fun keep(env: Env, uid: String, result: Result) {
        val at = System.currentTimeMillis()
        if (result is Result.Failed) return
        memory[uid] = Kept(result, at)
        val json = JSONObject().put("at", at)
        when (result) {
            is Result.Found -> json.put("account", result.account.toJson())
            else -> json.put("missing", true)
        }
        runCatching {
            val dir = folder(env).apply { mkdirs() }
            File(dir, "$uid.json").writeText(json.toString())
        }.onFailure { Diary.w(TAG, "could not keep $uid", it) }
    }

    /**
     * From the Riba server first (it keeps what it read for a day, and TikTok turns
     * phones away from its web pages with a WAF check); straight from tiktok.com
     * only when the server cannot answer.
     */
    private fun fetch(uid: String, handle: String?): Result {
        val server = runCatching { fromServer(uid) }.getOrElse { Result.Failed(it.toString()) }
        if (server !is Result.Failed) return server
        Diary.w(TAG, "$uid: the server did not answer (${server.reason}), asking tiktok.com")
        return fromPage(uid, handle)
    }

    /** GET /v1/users/<uid>/tiktok, in the shape of the page's own JSON, so the sheet reads both alike. */
    private fun fromServer(uid: String): Result {
        val token = app.riba.feature.server.RibaAccount.token() ?: return Result.Failed("not signed in to Riba")
        val reply = app.riba.core.RibaApi.get("/v1/users/$uid/tiktok", token)
        val json = reply.json
        if (!reply.ok || json == null) return Result.Failed("server ${reply.status} ${reply.errorCode}")
        if (json.optString("status") == "missing") return Result.Missing
        fun seconds(key: String) = json.optString(key).takeIf { it.isNotEmpty() && it != "null" }
            ?.let { runCatching { java.time.Instant.parse(it).epochSecond }.getOrNull() }
        val user = JSONObject().put("id", uid)
        for (key in listOf("uniqueId", "nickname", "region", "language")) json.optString(key).takeIf { !json.isNull(key) && it.isNotEmpty() }?.let { user.put(key, it) }
        for (key in listOf("verified", "privateAccount")) if (json.has(key) && !json.isNull(key)) user.put(key, json.getBoolean(key))
        seconds("accountCreatedAt")?.let { user.put("createTime", it) }
        seconds("uniqueIdModifiedAt")?.let { user.put("uniqueIdModifyTime", it) }
        seconds("nicknameModifiedAt")?.let { user.put("nickNameModifyTime", it) }
        val exact = JSONObject()
        for ((from, to) in listOf("followers" to "followerCount", "following" to "followingCount", "likes" to "heartCount",
            "videos" to "videoCount", "liked" to "diggCount", "friends" to "friendCount")) {
            if (json.has(from) && !json.isNull(from)) exact.put(to, json.getLong(from).toString())
        }
        return Result.Found(Account(user, JSONObject(), exact))
    }

    /** By the @username first (one request); by the uid when that page is about someone else or gone (the name changed). */
    private fun fromPage(uid: String, handle: String?): Result {
        if (handle != null) {
            val byName = page("https://www.tiktok.com/@" + URLEncoder.encode(handle, "UTF-8"), uid)
            if (byName is Result.Found) return byName
        }
        return page("https://www.tiktok.com/share/user/$uid", uid)
    }

    private fun page(address: String, uid: String): Result {
        val conn = URL(address).openConnection() as HttpURLConnection
        try {
            conn.instanceFollowRedirects = true
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("User-Agent", USER_AGENT)
            conn.setRequestProperty("Accept-Language", "en-US,en;q=0.9")
            conn.setRequestProperty("Accept", "text/html")
            val code = conn.responseCode
            val url = conn.url
            if (url.host != "www.tiktok.com") return Result.Failed("redirected to ${url.host}")
            if (url.path.startsWith("/404")) return Result.Missing
            if (code != 200) return Result.Failed("HTTP $code")
            val html = conn.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    if (out.size() > MAX_BYTES) return Result.Failed("page too large")
                }
                out.toString("UTF-8")
            }
            return parse(html, uid)
        } finally {
            conn.disconnect()
        }
    }

    /** The account out of a tiktok.com/@name page; [uid] must be the one the page is about. */
    fun parse(html: String, uid: String): Result {
        val script = HYDRATION.find(html) ?: run {
            if (BuildConfig.DEV) Diary.i(TAG, "page of ${html.length} chars, title ${Regex("<title>([^<]*)").find(html)?.groupValues?.get(1)}, scripts " +
                Regex("""<script\b[^>]*\bid="([^"]+)"""").findAll(html).map { it.groupValues[1] }.joinToString() + ", start " + html.take(300).replace("\n", " "))
            return Result.Failed("no hydration data (captcha or a changed page)")
        }
        val data = runCatching { JSONObject(script.groupValues[1]) }.getOrNull() ?: return Result.Failed("hydration data is not JSON")
        val detail = data.optJSONObject("__DEFAULT_SCOPE__")?.optJSONObject("webapp.user-detail") ?: return Result.Failed("no user-detail scope")
        val info = detail.optJSONObject("userInfo")
        val user = info?.optJSONObject("user")
        if (detail.optInt("statusCode", -1) != 0 || user == null) return Result.Missing
        if (user.optString("id") != uid) return Result.Failed("the page is about another account")
        val account = Account(user, info.optJSONObject("stats") ?: JSONObject(), info.optJSONObject("statsV2") ?: JSONObject())
        // Dev builds: which fields the page has, and the times among them, to see what more there is.
        if (BuildConfig.DEV) {
            val keys = user.keys().asSequence().sorted().joinToString(",")
            val times = user.keys().asSequence().filter { it.endsWith("Time", ignoreCase = true) }.map { "$it=${user.opt(it)}" }.joinToString(", ")
            Diary.i(TAG, "$uid: fields $keys; $times")
        }
        return Result.Found(account)
    }
}
