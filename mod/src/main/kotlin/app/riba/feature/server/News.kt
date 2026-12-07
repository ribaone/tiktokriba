package app.riba.feature.server

import app.riba.Riba
import app.riba.core.Account
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Prefs
import app.riba.feature.Feature
import app.riba.feature.lang.LangEngine
import app.riba.feature.lang.Langs
import app.riba.ui.Banner
import app.riba.ui.RibaScreen
import app.riba.ui.Strings
import app.riba.ui.page.LanguagePage
import app.riba.ui.page.NotificationsPage
import org.json.JSONObject

/**
 * What the Riba account should hear about (GET /v1/notifications): answers,
 * comments and likes under its languages, moderators' decisions. There is no
 * push: the mod asks every two minutes while TikTok is on screen and shows
 * what is new in a banner over it. A newer version of the installed language
 * is looked for here too, once an hour.
 */
object News : Feature {
    override val id = "news"

    private const val FIRST_MS = 25_000L
    private const val EVERY_MS = 2 * 60_000L
    private const val LANGUAGE_MS = 60 * 60_000L

    class Item(json: JSONObject) {
        val kind: String = json.getString("kind")
        val actor: Langs.Author? = json.optJSONObject("actor")?.let(Langs::Author)
        val language: String? = json.optJSONObject("language")?.optString("name")
        val languageId: String? = json.optJSONObject("language")?.optString("id")
        val count = json.optInt("count")
        val text: String? = if (json.isNull("text")) null else json.optString("text")
        val read = json.optBoolean("read")
        val createdAt: String = json.getString("createdAt")
    }

    class Listed(val items: List<Item>, val next: String?)

    /** How many nobody has looked at yet, as of the last answer. */
    @Volatile var unread = 0
        private set(value) {
            if (field == value) return
            field = value
            main.post { watchers.toList().forEach { it() } }
        }

    /** Called on the main thread when [unread] changes; touched only there. */
    val watchers = mutableSetOf<() -> Unit>()

    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    private var languageAt = 0L

    override fun wants(env: Env) = env.isMainProcess

    override fun install(env: Env): Boolean {
        Langs.every(FIRST_MS, EVERY_MS) {
            if (env.currentActivity == null) return@every
            look(env)
            val now = android.os.SystemClock.elapsedRealtime()
            if (languageAt == 0L || now - languageAt >= LANGUAGE_MS) {
                languageAt = now
                language(env)
            }
        }
        return true
    }

    fun load(cursor: String?, fresh: Boolean = false, then: (Langs.Answer<Listed>) -> Unit) =
        Langs.ask("GET", "/v1/notifications?limit=30" + (if (fresh) "&unread=true" else "") + (cursor?.let { "&cursor=$it" } ?: ""), null, true, then) { json ->
            unread = json.optInt("unread")
            val items = json.getJSONArray("items")
            Listed((0 until items.length()).map { Item(items.getJSONObject(it)) }, if (json.isNull("nextCursor")) null else json.optString("nextCursor"))
        }

    /** Everything up to [until] was on screen. */
    fun seen(until: String) = Langs.ask("POST", "/v1/notifications/read", JSONObject().put("until", until), true, { if (it.failure == null) unread = 0 }) { }

    private fun look(env: Env) {
        val me = Account.uid(env) ?: return
        if (RibaAccount.token() == null) return
        load(null, fresh = true) { answer ->
            val shown = Prefs.newsShown(me)
            // The server's times are all written alike, so they compare as text.
            val fresh = answer.value?.items.orEmpty().filter { it.createdAt > shown }
            val first = fresh.firstOrNull() ?: return@load
            val activity = env.currentActivity ?: return@load
            Prefs.setNewsShown(me, first.createdAt)
            if (!Prefs.newsBanner) return@load
            val s = Strings.of(activity.resources)
            val text = if (fresh.size > 1) s.newsMore(fresh.size - 1) else first.text
            Banner.show(activity, s.news(first), text, first.actor?.name ?: first.language ?: "R", listOfNotNull(first.actor?.avatar)) {
                RibaScreen.open(activity, NotificationsPage())
            }
        }
    }

    /** Offers the installed language's newer version once, or installs it when the user chose that. */
    private fun language(env: Env) {
        // One made on this phone is what its draft says, not what the catalog does.
        val active = LangEngine.active?.takeIf { it.draft == null } ?: return
        val remote = active.remote ?: return
        Langs.versions(remote) { answer ->
            val latest = answer.value?.firstOrNull() ?: return@versions
            Langs.newest = remote to latest
            if (latest.version <= maxOf(active.version, Prefs.langOffered(remote))) return@versions
            val activity = env.currentActivity ?: return@versions
            val s = Strings.of(activity.resources)
            fun offer(title: String) {
                Prefs.setLangOffered(remote, latest.version)
                Banner.show(activity, title, latest.note.ifEmpty { null }, active.name, emptyList()) {
                    Langs.open(remote) { opened -> opened.value?.let { RibaScreen.open(activity, LanguagePage(it)) } }
                }
            }
            if (!Prefs.langAutoUpdate) return@versions offer(s.langUpdateOut(active.name, latest.version))
            Langs.open(remote) { opened ->
                val now = opened.value ?: return@open
                Langs.background({ LangEngine.apply(Riba.env, now.name, now.base, now.strings.orEmpty(), now.id, now.version, null, now.cover) }) { n ->
                    Diary.i(id, "updated \"${now.name}\" to ${now.version}: $n texts")
                    if (n != null && n > 0) offer(s.langUpdated(now.name, now.version))
                }
            }
        }
    }
}
