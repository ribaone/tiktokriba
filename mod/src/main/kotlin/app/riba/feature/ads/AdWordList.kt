package app.riba.feature.ads

import android.os.Handler
import android.os.Looper
import app.riba.BuildConfig
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Prefs
import app.riba.core.RibaApi
import app.riba.feature.Feature
import app.riba.feature.server.RibaAccount
import org.json.JSONObject

/**
 * The sponsor block's words from the server (GET /v1/ad-words): taken at the
 * first start and after each update of the mod, and when the person asks for
 * them in the settings. The person's own edits stay on top (Prefs.adWords).
 * Without an answer the list stays as it was and the next start asks again.
 */
object AdWordList : Feature {
    override val id = "ad-words"

    private const val FIRST_MS = 8_000L
    private const val MAX_WORDS = 2000
    private const val MAX_LENGTH = 80

    override fun wants(env: Env) = env.isMainProcess

    override fun install(env: Env): Boolean {
        if (Prefs.adWordsBuild != BuildConfig.RIBA_VERSION_CODE) {
            RibaAccount.handler.postDelayed({
                val result = runCatching { fetch() }.onFailure { Diary.e(id, "could not take the list", it) }.getOrDefault(Result.Failed)
                Diary.i(id, "after start: $result")
            }, FIRST_MS)
        }
        return true
    }

    sealed class Result {
        /** The server did not answer, or not with a list. */
        object Failed : Result()
        /** The list is the one the mod already had. */
        object Same : Result()
        class Updated(val added: Int, val removed: Int) : Result()

        override fun toString() = when (this) {
            Failed -> "failed"
            Same -> "same"
            is Updated -> "+$added -$removed"
        }
    }

    private val main by lazy { Handler(Looper.getMainLooper()) }

    /** Asks now, off the main thread; [then] gets the result on the main thread. */
    fun refresh(then: (Result) -> Unit) {
        RibaAccount.handler.post {
            val result = runCatching { fetch() }.onFailure { Diary.e(id, "could not take the list", it) }.getOrDefault(Result.Failed)
            main.post { then(result) }
        }
    }

    private fun fetch(): Result {
        val reply = RibaApi.get("/v1/ad-words")
        val words = reply.json?.takeIf { reply.ok }?.let(::parse) ?: return Result.Failed
        val json = reply.json!!
        val before = Prefs.adWordsBase
        Prefs.adWordsBase = words
        Prefs.adWordsVersion = json.optString("updatedAt").takeIf { !json.isNull("updatedAt") && it.isNotEmpty() }
        Prefs.adWordsBuild = BuildConfig.RIBA_VERSION_CODE
        val had = before.mapTo(HashSet()) { it.lowercase() }
        val has = words.mapTo(HashSet()) { it.lowercase() }
        val added = has.count { it !in had }
        val removed = had.count { it !in has }
        return if (added == 0 && removed == 0) Result.Same else Result.Updated(added, removed)
    }

    /** What the person's list is: [base] without what they took out, then what they added (case aside). */
    internal fun shown(base: List<String>, added: List<String>, removed: List<String>): List<String> {
        val out = removed.mapTo(HashSet()) { it.lowercase() }
        val known = base.mapTo(HashSet()) { it.lowercase() }
        return base.filter { it.lowercase() !in out } + added.filter { it.lowercase() !in known }.distinctBy { it.lowercase() }
    }

    /** The edits that turn [base] into [wanted]: words added, words taken out. */
    internal fun edits(base: List<String>, wanted: List<String>): Pair<List<String>, List<String>> {
        val want = wanted.mapTo(HashSet()) { it.lowercase() }
        val known = base.mapTo(HashSet()) { it.lowercase() }
        return wanted.filter { it.lowercase() !in known }.distinctBy { it.lowercase() } to base.filter { it.lowercase() !in want }
    }

    /** The words of a reply, each once; null when it is no list. */
    internal fun parse(json: JSONObject): List<String>? {
        val array = json.optJSONArray("words") ?: return null
        return (0 until minOf(array.length(), MAX_WORDS))
            .mapNotNull { i -> array.optString(i).replace(Regex("\\s+"), " ").trim().takeIf { it.isNotEmpty() && it.length <= MAX_LENGTH } }
            .distinctBy { it.lowercase() }
    }
}
