package app.riba.feature.server

import android.os.Handler
import android.os.Looper
import app.riba.core.Diary
import app.riba.core.Prefs
import app.riba.core.RibaApi
import org.json.JSONObject

/**
 * Fish (рибки): the Riba account's currency. The server gives them for a day
 * in the mod (asked once a day, POST /v1/fish/daily), likes your languages
 * get and languages you make; they buy items in the market. An admin can
 * freeze the balance with a reason: nothing is earned or bought then.
 */
object RibaFish {
    private const val TAG = "fish"

    class Entry(val amount: Int, val reason: String, val note: String?, val at: String)
    class Rules(val daily: Int, val like: Int, val language: Int, val languageMinStrings: Int, val perDay: Int, val likerAgeDays: Int)
    class Frozen(val reason: String, val at: String)
    class State(val balance: Int, val frozen: Frozen?, val earnedToday: Int, val rules: Rules?, val history: List<Entry>)
    class Offer(val item: Profiles.Badge, val price: Int, val owned: Boolean)
    class Market(val balance: Int, val frozen: Frozen?, val items: List<Offer>)

    sealed class Buy {
        class Done(val balance: Int) : Buy()
        class Frozen(val reason: String) : Buy()
        object Poor : Buy()
        object Owned : Buy()
        object Offline : Buy()
    }

    /** The last balance the server gave, shown at once while it is asked again. */
    @Volatile var last: State? = null
        private set

    private val main = Handler(Looper.getMainLooper())

    /** Another account signed in: the last balance was someone else's. */
    fun forget() {
        last = null
    }

    private fun frozen(json: JSONObject) = json.optJSONObject("frozen")?.let { Frozen(it.optString("reason"), it.optString("at")) }

    /** GET /v1/fish now, on the calling (account) thread; keeps it in [last]. */
    fun fetch(): State? {
        val token = RibaAccount.token() ?: return null
        val json = runCatching { RibaApi.get("/v1/fish", token) }.getOrNull()?.takeIf { it.ok }?.json ?: return null
        val rules = json.optJSONObject("rules")?.let {
            Rules(it.optInt("daily"), it.optInt("like"), it.optInt("language"), it.optInt("languageMinStrings"), it.optInt("perDay"), it.optInt("likerAgeDays"))
        }
        val list = json.optJSONArray("history")
        val history = (0 until (list?.length() ?: 0)).map { i ->
            val e = list!!.getJSONObject(i)
            Entry(e.optInt("amount"), e.optString("reason"), e.optString("note").takeIf { !e.isNull("note") && it.isNotBlank() }, e.optString("createdAt"))
        }
        return State(json.optInt("balance"), frozen(json), json.optInt("earnedToday"), rules, history).also { last = it }
    }

    /** GET /v1/fish; [then] on the main thread with it, or null offline / signed out. */
    fun load(then: (State?) -> Unit) = RibaAccount.handler.post {
        val state = fetch()
        if (state == null) Diary.w(TAG, "no answer")
        main.post { then(state) }
    }

    /** GET /v1/market. */
    fun market(then: (Market?) -> Unit) = RibaAccount.handler.post {
        val token = RibaAccount.token()
        val json = token?.let { runCatching { RibaApi.get("/v1/market", it) }.getOrNull() }?.takeIf { it.ok }?.json
        val market = json?.let { j ->
            val list = j.optJSONArray("items")
            val items = (0 until (list?.length() ?: 0)).mapNotNull { i ->
                val o = list!!.getJSONObject(i)
                runCatching { Offer(Profiles.parseBadge(o.getJSONObject("item")), o.optInt("price"), o.optBoolean("owned")) }.getOrNull()
            }
            Market(j.optInt("balance"), frozen(j), items)
        }
        main.post { then(market) }
    }

    /** POST /v1/market/:id/buy; the account is asked again after a purchase so the item shows up at once. */
    fun buy(id: String, then: (Buy) -> Unit) = RibaAccount.handler.post {
        val token = RibaAccount.token()
        val reply = token?.let { runCatching { RibaApi.post("/v1/market/$id/buy", JSONObject(), it) }.getOrNull() }
        val result = when {
            reply == null -> Buy.Offline
            reply.ok -> Buy.Done(reply.json?.optInt("balance") ?: 0)
            reply.errorCode == "fish_frozen" -> Buy.Frozen(reply.json?.optJSONObject("error")?.optString("message").orEmpty())
            reply.errorCode == "not_enough_fish" -> Buy.Poor
            reply.errorCode == "badge_owned" -> Buy.Owned
            else -> Buy.Offline.also { Diary.w(TAG, "buy: ${reply.status} ${reply.errorCode}") }
        }
        Diary.i(TAG, "buy $id: ${result.javaClass.simpleName}")
        if (result is Buy.Done) {
            RibaAccount.refreshNow()
            RibaAccount.handler.post { fetch() }
        }
        main.post { then(result) }
    }

    /**
     * The day's reward for using the mod: asked once a day per account (the
     * server gives it once a day anyway). Runs on the account thread.
     */
    fun daily(uid: String, token: String) {
        val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
            .format(java.util.Date())
        if (Prefs.fishDaily(uid) == today) {
            if (last == null) fetch()
            return
        }
        val reply = runCatching { RibaApi.post("/v1/fish/daily", JSONObject(), token) }.getOrNull() ?: return
        if (!reply.ok) return
        Prefs.setFishDaily(uid, today)
        val granted = reply.json?.optInt("granted") ?: 0
        if (granted > 0) Diary.i(TAG, "+$granted for today")
        fetch()
    }
}
