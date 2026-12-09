package app.riba.feature.server

import android.os.Handler
import android.os.Looper
import app.riba.core.Diary
import app.riba.core.RibaApi
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * What the Riba server says about TikTok users (PublicProfile: badge, avatar
 * frame, the name's style, SCAM), by
 * uid. Kept for 10 minutes; uids asked for close together go out as one batch
 * (POST /v1/users/batch, up to 100). Whoever asks gets an answer on the main
 * thread when it arrives.
 */
object Profiles {
    /**
     * An item: a badge after the name ([kind] "badge"), a frame around the
     * avatar ("frame"), or an effect ("effect": the right to the name's
     * animation [effect]). [hint]: how to get it, for items in the catalog.
     */
    class Badge(
        val id: String, val name: String, val description: String, val iconUrl: String, val color: String?,
        val kind: String = "badge", val effect: String? = null, val hint: String? = null,
    ) {
        val isFrame get() = kind == "frame"
        val isEffect get() = kind == "effect"
    }
    class Scam(val reason: String, val markedAt: String)
    /**
     * How the name is drawn: [colors] (one, or a gradient from the first to the
     * last), a [glow] in them, and an [animation]: "none", "flow" (the gradient
     * runs along the name), "shimmer" (a light passes over it), "pulse" (the
     * glow breathes), "rainbow" (the colours go round the colour wheel).
     */
    data class NameStyle(val colors: List<Int>, val glow: Boolean, val animation: String) {
        fun toJson(): JSONObject = JSONObject()
            .put("colors", JSONArray(colors.map { String.format("#%06x", it and 0xFFFFFF) }))
            .put("glow", glow).put("animation", animation)

        companion object {
            val ANIMATIONS = listOf("none", "flow", "shimmer", "pulse", "rainbow")

            fun parse(json: JSONObject): NameStyle? {
                val list = json.optJSONArray("colors") ?: return null
                val colors = (0 until list.length()).mapNotNull { i ->
                    list.optString(i).takeIf { Regex("#[0-9a-fA-F]{6}").matches(it) }?.let { 0xFF000000.toInt() or it.substring(1).toInt(16) }
                }.take(4)
                if (colors.isEmpty()) return null
                val animation = json.optString("animation").takeIf { it in ANIMATIONS } ?: "none"
                return NameStyle(colors, json.optBoolean("glow"), animation)
            }
        }
    }
    class Profile(val uid: String, val badge: Badge?, val scam: Scam?, val frame: Badge? = null, val nameStyle: NameStyle? = null) {
        /** Something of it is drawn next to, on or around the name. */
        val marksName get() = badge != null || scam != null || nameStyle != null
    }

    private class Entry(val profile: Profile, val at: Long)

    // Dev builds ask again soon, so that a badge given in the admin panel shows at once.
    private val TTL_MS = if (app.riba.BuildConfig.DEV) 15_000L else 10 * 60_000L
    private const val GATHER_MS = 150L

    private val cache = ConcurrentHashMap<String, Entry>()
    private val waiting = mutableMapOf<String, MutableList<(Profile) -> Unit>>()
    private val main by lazy { Handler(Looper.getMainLooper()) }
    @Volatile private var scheduled = false

    /** The cached profile of [uid] if still fresh. */
    fun cached(uid: String): Profile? = cache[uid]?.takeIf { System.currentTimeMillis() - it.at < TTL_MS }?.profile

    /** [then] gets [uid]'s profile: at once if cached, else after the next batch. */
    fun get(uid: String, then: (Profile) -> Unit) {
        cached(uid)?.let { return then(it) }
        synchronized(waiting) { waiting.getOrPut(uid) { mutableListOf() } += then }
        if (!scheduled) {
            scheduled = true
            RibaAccount.handler.postDelayed(::flush, GATHER_MS)
        }
    }

    /** Keeps [profile] as the server just gave it (e.g. in its answer to a change), as if it had been asked for now. */
    fun put(profile: Profile) {
        cache[profile.uid] = Entry(profile, System.currentTimeMillis())
    }

    /** Forgets [uid] (after an admin changed it), so the next get asks the server. */
    fun forget(uid: String) {
        cache.remove(uid)
    }

    private fun flush() {
        scheduled = false
        val asked = synchronized(waiting) { waiting.keys.take(100) }
        if (asked.isEmpty()) return
        val reply = RibaApi.post("/v1/users/batch", JSONObject().put("uids", JSONArray(asked)), RibaAccount.token())
        val users = reply.json?.optJSONArray("users")
        if (!reply.ok || users == null) {
            Diary.w("profiles", "batch failed: ${reply.status}")
            synchronized(waiting) { asked.forEach(waiting::remove) }
            return
        }
        val now = System.currentTimeMillis()
        for (i in 0 until users.length()) {
            val p = parse(users.getJSONObject(i))
            cache[p.uid] = Entry(p, now)
            val callbacks = synchronized(waiting) { waiting.remove(p.uid) }.orEmpty()
            main.post { callbacks.forEach { runCatching { it(p) } } }
        }
        if (synchronized(waiting) { waiting.isNotEmpty() }) RibaAccount.handler.post(::flush)
    }

    fun parseBadge(it: JSONObject) =
        Badge(it.getString("id"), it.getString("name"), it.optString("description"), it.getString("iconUrl"),
            it.optString("color").takeIf { c -> c.startsWith("#") }, it.optString("kind").ifEmpty { "badge" },
            it.optString("effect").takeIf { e -> e in NameStyle.ANIMATIONS && e != "none" },
            it.optString("hint").takeIf { h -> h.isNotBlank() && h != "null" })

    fun parse(json: JSONObject): Profile = Profile(
        uid = json.getString("uid"),
        badge = json.optJSONObject("badge")?.let(::parseBadge),
        scam = json.optJSONObject("scam")?.let { Scam(it.getString("reason"), it.getString("markedAt")) },
        frame = json.optJSONObject("frame")?.let(::parseBadge)?.takeIf { it.isFrame },
        nameStyle = json.optJSONObject("nameStyle")?.let(NameStyle::parse),
    )
}
