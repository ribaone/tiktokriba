package app.riba.feature.lang

import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import app.riba.Riba
import app.riba.core.Diary
import app.riba.core.RibaApi
import app.riba.feature.server.RibaAccount
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.lang.ref.WeakReference
import java.net.URLEncoder
import java.util.UUID

/**
 * The drafts on this phone (files/riba/lang/drafts, a file each, saved at every
 * change) and the catalog on the Riba server (/v1/languages). Everything here
 * runs on one background thread and answers on the main one.
 */
object Langs {
    /** A language in the catalog. [strings] only when it was opened. */
    class Remote(json: JSONObject) {
        val id: String = json.getString("id")
        val name: String = json.getString("name")
        val description: String = json.optString("description")
        val base: String = json.getString("base")
        val tiktokVersion: String = json.optString("tiktokVersion")
        val stringCount = json.optInt("stringCount")
        val version = json.optInt("version")
        var likes = json.optInt("likes")
        var comments = json.optInt("comments")
        var downloads = json.optInt("downloads")
        var liked = json.optBoolean("liked")
        val mine = json.optBoolean("mine")
        val author = Author(json.getJSONObject("author"))
        val hiddenReason: String? = if (json.isNull("hiddenReason")) null else json.optString("hiddenReason")
        val strings: Map<String, Change>? = json.optJSONObject("strings")?.let(Lang::strings)
        val cover = json.optInt("cover")
        /** The changes on the cover, the main one first. */
        val samples: List<Change> = json.optJSONArray("samples")?.let { list ->
            (0 until list.length()).map { list.getJSONObject(it) }.map { Change(it.optString("from"), it.optString("to")) }
        }.orEmpty()
        var commentsOff = json.optBoolean("commentsOff")
        /** Only in one's own language, opened. */
        var commentWords: List<String> = json.optJSONArray("commentWords")?.let { list -> (0 until list.length()).map(list::getString) }.orEmpty()
    }

    class Author(json: JSONObject) {
        val uid: String = json.getString("uid")
        /** @username, else the name, else the uid. */
        val label: String = json.text("uniqueId")?.let { "@$it" } ?: json.text("nickname") ?: uid
        /** The name, as TikTok shows people in comments; else as [label]. */
        val name: String = json.text("nickname") ?: label
        /** TikTok's address, which may be dead by now. */
        val avatar: String? = json.text("avatarUrl")
    }

    class Comment(json: JSONObject) {
        val id: String = json.getString("id")
        val text: String = json.getString("text")
        val author = Author(json.getJSONObject("author"))
        val canDelete = json.optBoolean("canDelete")
        /** The comment whose thread this reply is in, and whom in it it answers. */
        val parent: String? = json.text("parentId")
        val replyTo: Author? = json.optJSONObject("replyTo")?.let(::Author)
        var likes = json.optInt("likes")
        var replies = json.optInt("replies")
        var liked = json.optBoolean("liked")
        var likedByAuthor = json.optBoolean("likedByAuthor")
        val createdAt: String = json.optString("createdAt")
    }

    /** A version of a language; [added], [changed] and [removed] count its texts against the one before. */
    class Version(json: JSONObject) {
        val version = json.getInt("version")
        val note: String = json.optString("note")
        val restoredFrom: Int? = if (json.isNull("restoredFrom")) null else json.optInt("restoredFrom")
        val added = json.optInt("added")
        val changed = json.optInt("changed")
        val removed = json.optInt("removed")
        val createdAt: String = json.optString("createdAt")
        // Only when it was opened.
        val name: String = json.optString("name")
        val base: String = json.optString("base")
        val cover = json.optInt("cover")
        val strings: Map<String, Change> = Lang.strings(json.optJSONObject("strings"))
    }

    /** TikTok's [text] and what two versions make of it; null where one leaves it alone. */
    data class Difference(val text: String, val before: String?, val after: String?)

    /** What the server allows now, and what this account is banned from. */
    class Rules(val publish: Boolean = true, val comments: Boolean = true, val commentWords: Boolean = true, val bans: List<Ban> = emptyList()) {
        class Ban(val kind: String, val reason: String, val until: String?)

        val publishBan get() = bans.firstOrNull { it.kind == "publish" }
        val commentsBan get() = bans.firstOrNull { it.kind == "comments" }
        val canPublish get() = publish && publishBan == null
    }

    /** As of the last answer. Until one comes everything is shown: the server has the last word anyway. */
    @Volatile var rules = Rules()
        private set

    /** The installed language's newest version in the catalog, by its id, once it was asked for. */
    @Volatile var newest: Pair<String, Version>? = null

    class Listed<T>(val items: List<T>, val next: String?)

    /** The server's answer read into [value], or why there is none. */
    class Answer<out T>(val value: T?, val failure: Failure?, val code: String? = null)

    enum class Failure { OFFLINE, SIGNED_OUT, GONE, TOO_OFTEN, REFUSED }

    private val thread by lazy { HandlerThread("riba-lang").apply { start() } }
    private val handler by lazy { Handler(thread.looper) }
    private val main = Handler(Looper.getMainLooper())

    /** Runs [work] off the main thread and hands its result to [then] on it. */
    fun <T> background(work: () -> T, then: (T?) -> Unit = {}) {
        handler.post {
            val result = runCatching(work).onFailure { Diary.e("lang", "background work failed", it) }.getOrNull()
            main.post { runCatching { then(result) }.onFailure { Diary.e("lang", "answer failed", it) } }
        }
    }

    /** Runs [work] on the background thread after [first] ms and then every [each]. */
    fun every(first: Long, each: Long, work: () -> Unit) {
        handler.postDelayed(object : Runnable {
            override fun run() {
                runCatching(work).onFailure { Diary.e("lang", "repeated work failed", it) }
                handler.postDelayed(this, each)
            }
        }, first)
    }

    // Drafts.

    private val folder get() = File(Riba.env.base.filesDir, "riba/lang/drafts")

    /** Writes next to the file and renames, so a kill half way leaves the old one. */
    fun save(file: File, json: JSONObject) {
        file.parentFile?.mkdirs()
        val next = File(file.path + ".new")
        next.writeText(json.toString())
        check(next.renameTo(file)) { "could not write ${file.name}" }
    }

    /** Drafts in use, by id: every page works on the same object, so none writes over another's changes. Main thread only. */
    private val live = HashMap<String, WeakReference<Lang>>()
    private val deleted = HashSet<String>()

    private fun shared(draft: Lang) = live[draft.id]?.get() ?: draft.also { live[it.id] = WeakReference(it) }

    /** Newest changed first. */
    fun drafts(then: (List<Lang>) -> Unit) = background({
        folder.listFiles { f -> f.name.endsWith(".json") }.orEmpty().sortedByDescending { it.lastModified() }.mapNotNull { file ->
            runCatching { Lang.parse(JSONObject(file.readText())) }.onFailure { Diary.w("lang", "draft ${file.name} does not read", it) }.getOrNull()
        }
    }) { read -> then(read.orEmpty().filter { it.id !in deleted }.map(::shared)) }

    fun create(name: String, cover: Int) =
        Lang(UUID.randomUUID().toString(), name, "", NxTexts.RUSSIAN, Riba.env.target.tiktokVersion, LinkedHashMap(), cover = cover)

    /** A draft of one's own language from the catalog, to go on with it on this phone. */
    fun draftOf(remote: Remote) = Lang(
        UUID.randomUUID().toString(), remote.name, remote.description, remote.base, remote.tiktokVersion,
        LinkedHashMap(remote.strings.orEmpty()), remote.id, remote.version, remote.cover,
    )

    fun save(draft: Lang) {
        if (draft.id in deleted) return
        shared(draft)
        // Read now, on the caller's thread: the draft may change before the file is written.
        val json = draft.json()
        background({ save(File(folder, "${draft.id}.json"), json) })
    }

    fun delete(draft: Lang) {
        deleted += draft.id
        background({ File(folder, "${draft.id}.json").delete() })
    }

    // The catalog.

    /** What the catalog shows: [sort] popular, likes or new; [base] one base language; [liked] only those this account likes. */
    data class Filter(val sort: String = "popular", val query: String = "", val base: String? = null, val liked: Boolean = false, val mine: Boolean = false)

    fun list(filter: Filter, cursor: String?, then: (Answer<Listed<Remote>>) -> Unit) {
        val path = "/v1/languages?limit=20&sort=${filter.sort}" + (if (filter.mine) "&mine=true" else "") + (if (filter.liked) "&liked=true" else "") +
            (filter.base?.let { "&base=${encode(it)}" } ?: "") +
            (if (filter.query.isBlank()) "" else "&query=${encode(filter.query.trim().take(64))}") + (cursor?.let { "&cursor=${encode(it)}" } ?: "")
        ask("GET", path, null, signedIn = filter.mine || filter.liked, then) { listed(it, ::Remote) }
    }

    /** The base languages the catalog has, the commonest first. */
    fun bases(then: (Answer<List<String>>) -> Unit) = ask("GET", "/v1/languages/bases", null, false, then) { json ->
        val items = json.getJSONArray("items")
        (0 until items.length()).map { items.getJSONObject(it).getString("base") }
    }

    fun open(id: String, then: (Answer<Remote>) -> Unit) = ask("GET", "/v1/languages/$id", null, false, then, ::Remote)

    fun loadRules(then: () -> Unit) = ask("GET", "/v1/languages/rules", null, false, { answer: Answer<Rules> ->
        answer.value?.let { rules = it }
        then()
    }) { json ->
        val bans = json.getJSONArray("bans")
        Rules(json.getBoolean("publish"), json.getBoolean("comments"), json.getBoolean("commentWords"), (0 until bans.length()).map(bans::getJSONObject).map {
            Rules.Ban(it.getString("kind"), it.getString("reason"), it.text("until"))
        })
    }

    /** Newest first: the first is the current one. */
    fun versions(id: String, then: (Answer<List<Version>>) -> Unit) = ask("GET", "/v1/languages/$id/versions", null, false, then) { listed(it, ::Version).items }

    fun version(id: String, version: Int, then: (Answer<Version>) -> Unit) = ask("GET", "/v1/languages/$id/versions/$version", null, false, then, ::Version)

    /** How [to] differs from [from], or from the version before it. A text changed alike in many places comes once. */
    fun diff(id: String, from: Int?, to: Int, then: (Answer<List<Difference>>) -> Unit) =
        ask("GET", "/v1/languages/$id/diff?to=$to" + (from?.let { "&from=$it" } ?: ""), null, false, then) { json ->
            val items = json.getJSONArray("items")
            (0 until items.length()).map(items::getJSONObject).map { d ->
                // An empty text is a text too: it hides something.
                Difference(d.getString("text"), if (d.isNull("before")) null else d.getString("before"), if (d.isNull("after")) null else d.getString("after"))
            }.distinct()
        }

    /** Goes back to [version] of one's own language with a new version; its draft on this phone follows. */
    fun restore(id: String, version: Int, then: (Answer<Remote>) -> Unit) =
        ask("POST", "/v1/languages/$id/versions/$version/restore", null, true, { answer: Answer<Remote> ->
            if (answer.value == null) then(answer)
            else open(id) { opened ->
                val now = opened.value ?: return@open then(opened)
                drafts { all ->
                    all.filter { it.remote == id }.forEach { draft ->
                        draft.name = now.name
                        draft.description = now.description
                        draft.base = now.base
                        draft.tiktokVersion = now.tiktokVersion
                        draft.cover = now.cover
                        draft.version = now.version
                        draft.strings.clear()
                        draft.strings.putAll(now.strings.orEmpty())
                        save(draft)
                    }
                    then(opened)
                }
            }
        }, ::Remote)

    /** [note]: what changed, for those who have the language. */
    fun upload(draft: Lang, note: String, then: (Answer<Remote>) -> Unit) {
        val remote = draft.remote
        ask(if (remote == null) "POST" else "PUT", "/v1/languages" + (remote?.let { "/$it" } ?: ""), draft.upload().put("note", note), true, then, ::Remote)
    }

    fun withdraw(id: String, then: (Answer<Unit>) -> Unit) = ask("DELETE", "/v1/languages/$id", null, true, then) { }

    fun like(id: String, liked: Boolean, then: (Answer<Int>) -> Unit) =
        ask(if (liked) "PUT" else "DELETE", "/v1/languages/$id/like", null, true, then) { it.getInt("likes") }

    /** Counts a download; only signed-in accounts count. */
    fun installed(id: String, then: (Answer<Int>) -> Unit) =
        ask("POST", "/v1/languages/$id/install", null, true, then) { it.getInt("downloads") }

    /** [sort] popular or new; [by] all, author or me: whose threads. */
    fun comments(id: String, sort: String, by: String, cursor: String?, then: (Answer<Listed<Comment>>) -> Unit) =
        ask("GET", "/v1/languages/$id/comments?limit=20&sort=$sort&by=$by" + (cursor?.let { "&cursor=${encode(it)}" } ?: ""), null, by == "me", then) {
            listed(it, ::Comment)
        }

    /** The replies to [comment], oldest first. */
    fun replies(id: String, comment: String, cursor: String?, then: (Answer<Listed<Comment>>) -> Unit) =
        ask("GET", "/v1/languages/$id/comments?limit=10&parent=$comment" + (cursor?.let { "&cursor=${encode(it)}" } ?: ""), null, false, then) {
            listed(it, ::Comment)
        }

    /** [replyTo]: the comment or the reply this answers. */
    fun comment(id: String, text: String, replyTo: String?, then: (Answer<Comment>) -> Unit) =
        ask("POST", "/v1/languages/$id/comments", JSONObject().put("text", text).putOpt("replyTo", replyTo), true, then, ::Comment)

    fun likeComment(id: String, comment: String, liked: Boolean, then: (Answer<Int>) -> Unit) =
        ask(if (liked) "PUT" else "DELETE", "/v1/languages/$id/comments/$comment/like", null, true, then) { it.getInt("likes") }

    fun commentSettings(id: String, off: Boolean, words: List<String>, then: (Answer<Unit>) -> Unit) =
        ask("PUT", "/v1/languages/$id/comment-settings", JSONObject().put("commentsOff", off).put("commentWords", JSONArray(words)), true, then) { }

    fun deleteComment(id: String, comment: String, then: (Answer<Unit>) -> Unit) =
        ask("DELETE", "/v1/languages/$id/comments/$comment", null, true, then) { }

    private fun <T> listed(json: JSONObject, read: (JSONObject) -> T): Listed<T> {
        val items = json.getJSONArray("items")
        return Listed((0 until items.length()).map { read(items.getJSONObject(it)) }, json.text("nextCursor"))
    }

    /** [signedIn]: needs the Riba account. The rest also works without one, or when the server no longer takes its token. */
    fun <T> ask(method: String, path: String, body: JSONObject?, signedIn: Boolean, then: (Answer<T>) -> Unit, read: (JSONObject) -> T) {
        background({
            val token = RibaAccount.token()
            if (token == null && signedIn) return@background Answer<T>(null, Failure.SIGNED_OUT)
            var reply = RibaApi.request(method, path, body, token, readTimeoutMs = 30_000)
            if (reply.status == 401 && !signedIn) reply = RibaApi.request(method, path, body, null, readTimeoutMs = 30_000)
            if (reply.ok) Answer(read(reply.json ?: JSONObject()), null)
            else Answer(null, when (reply.status) {
                -1 -> Failure.OFFLINE
                401 -> Failure.SIGNED_OUT
                404 -> Failure.GONE
                429 -> Failure.TOO_OFTEN
                else -> Failure.REFUSED
            }, reply.errorCode).also { Diary.w("lang", "$method ${path.substringBefore('?')}: ${reply.status} ${reply.errorCode}") }
        }) { then(it ?: Answer(null, Failure.REFUSED)) }
    }

    private fun encode(text: String) = URLEncoder.encode(text, "UTF-8")
}

/** A string field, or null when it is missing, null or empty. */
private fun JSONObject.text(name: String): String? = if (isNull(name)) null else optString(name).takeIf { it.isNotEmpty() }
