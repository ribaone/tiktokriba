package app.riba.feature.server

import android.app.Activity
import android.content.Intent
import android.net.Uri
import app.riba.BuildConfig
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Pgp
import app.riba.core.Prefs
import app.riba.core.ReleaseKeys
import app.riba.core.RibaApi
import app.riba.feature.Feature
import app.riba.ui.UpdateDialog
import org.json.JSONObject

/**
 * New versions of the mod: asked for at start and every 10 minutes
 * (GET /v1/updates). An update is believed only through its manifest: the
 * signature over the manifest's exact bytes must be by this build's release key
 * (ReleaseKeys, OpenPGP RSA), and only the manifest's own fields are used. The
 * APK must come from https://dl.riba.one/apks/tiktokriba-<version>.apk and the
 * post from https://t.me/tikriba/<n>; anything else is ignored and noted in
 * the diary. Each release is offered once per start, unless skipped; the server hears once
 * that it reached this phone (POST /v1/updates/received).
 */
object Updates : Feature {
    override val id = "updates"

    private const val EVERY_MS = 10 * 60_000L
    private const val FIRST_MS = 20_000L
    private val POST = Regex("""^https://t\.me/tikriba/[1-9]\d{0,9}$""")

    private val offered = mutableSetOf<String>()

    class Release(val id: String, val versionCode: Int, val versionName: String, val apkUrl: String, val postUrl: String, val changelog: String, val mandatory: Boolean)

    override fun wants(env: Env) = env.isMainProcess

    override fun install(env: Env): Boolean {
        val key = ReleaseKeys.current?.let { runCatching { Pgp.readPublicKey(it) }.onFailure { e -> Diary.e(id, "bad release key", e) }.getOrNull() }
        if (key == null) {
            Diary.w(id, "no release key in this build: updates are not checked")
            return false
        }
        this.env = env
        this.key = key
        RibaAccount.handler.postDelayed(object : Runnable {
            override fun run() {
                if (Prefs.autoUpdates) runCatching { check(env, key) }.onFailure { Diary.e(id, "check failed", it) }
                RibaAccount.handler.postDelayed(this, EVERY_MS)
            }
        }, FIRST_MS)
        return true
    }

    @Volatile private var env: Env? = null
    @Volatile private var key: Pgp.Key? = null

    /** Whether this build checks for updates at all (it has a release key). */
    val enabled: Boolean get() = key != null

    /** The channel this build follows: dev builds get dev releases. */
    val channel: String get() = if (BuildConfig.DEV) "dev" else "stable"

    /** What a check came to. */
    sealed class Result {
        /** This build has no release key: it never checks. */
        object Off : Result()
        /** The server did not answer. */
        object Failed : Result()
        object UpToDate : Result()
        class Available(val release: Release) : Result()
    }

    /** The last check's result this start, for the updates screen to open with. */
    @Volatile var last: Result? = null
        private set

    /** What the server says: a trusted newer release, none, or no answer (null). */
    private class Answer(val release: Release?)

    private fun ask(env: Env, key: Pgp.Key): Answer? {
        val reply = RibaApi.get(
            "/v1/updates?versionCode=${BuildConfig.RIBA_VERSION_CODE}&channel=$channel&tiktokVersion=${Uri.encode(env.target.tiktokVersion)}",
            RibaAccount.token(),
        )
        if (!reply.ok) return null
        Prefs.updatesCheckedAt = System.currentTimeMillis()
        val update = reply.json?.optJSONObject("update") ?: return Answer(null)
        return Answer(trusted(update, key, channel))
    }

    /** Asks now, off the main thread; [then] gets the result on the main thread. */
    fun checkNow(then: (Result) -> Unit) {
        val env = env
        val key = key
        if (env == null || key == null) {
            main.post { then(Result.Off) }
            return
        }
        RibaAccount.handler.post {
            val answer = runCatching { ask(env, key) }.onFailure { Diary.e(id, "check failed", it) }.getOrNull()
            val release = answer?.release
            val result = when {
                answer == null -> Result.Failed
                release == null -> Result.UpToDate
                else -> Result.Available(release).also {
                    offered += release.id
                    report(release)
                }
            }
            last = result
            main.post { then(result) }
        }
    }

    /** A published release and when it came out (the server's word: shown, not trusted). */
    class Entry(val release: Release, val publishedAt: Long?)

    /**
     * The channel's releases, newest first, each one only if its manifest is
     * signed by the release key, like an update. [then] gets null when the
     * server did not answer, on the main thread.
     */
    fun history(then: (List<Entry>?) -> Unit) {
        val key = key ?: run {
            main.post { then(emptyList()) }
            return
        }
        RibaAccount.handler.post {
            val reply = runCatching { RibaApi.get("/v1/releases?channel=$channel&limit=10", RibaAccount.token()) }.getOrNull()
            val items = reply?.takeIf { it.ok }?.json?.optJSONArray("items")
            val list = items?.let { array ->
                (0 until array.length()).mapNotNull { i ->
                    val item = array.optJSONObject(i) ?: return@mapNotNull null
                    val release = trusted(item, key, channel, newerOnly = false) ?: return@mapNotNull null
                    val at = item.optString("publishedAt").takeIf { it.isNotEmpty() && !item.isNull("publishedAt") }
                        ?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() }
                    Entry(release, at)
                }
            }
            main.post { then(list) }
        }
    }

    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    private fun check(env: Env, key: Pgp.Key) {
        val release = ask(env, key)?.release
        last = release?.let { Result.Available(it) } ?: Result.UpToDate
        if (release == null || (release.id == Prefs.skippedRelease && !release.mandatory) || !offered.add(release.id)) return
        val activity = env.currentActivity ?: run {
            offered.remove(release.id)
            return
        }
        Diary.i(id, "offering ${release.versionName}")
        UpdateDialog.show(activity, release)
        report(release)
    }

    /** The release if its manifest is signed by [key] and says what a release here must; null otherwise. */
    fun trusted(update: JSONObject, key: Pgp.Key, channel: String, newerOnly: Boolean = true): Release? {
        val manifest = update.optString("manifest")
        val signature = update.optString("signature")
        if (manifest.isEmpty() || signature.isEmpty() || !Pgp.verify(manifest.toByteArray(Charsets.UTF_8), signature, key)) {
            Diary.w(id, "an update whose signature does not check out: ignored")
            return null
        }
        val m = runCatching { JSONObject(manifest) }.getOrNull() ?: return null
        val release = runCatching {
            Release(
                id = m.getString("id"), versionCode = m.getInt("versionCode"), versionName = m.getString("versionName"),
                apkUrl = m.getString("apkUrl"), postUrl = m.getString("postUrl"),
                changelog = m.getString("changelog"), mandatory = m.getBoolean("mandatory"),
            )
        }.getOrNull() ?: return null
        val problem = when {
            m.optString("format") != "riba-release-1" -> "unknown manifest format"
            m.optString("channel") != channel -> "another channel"
            newerOnly && release.versionCode <= BuildConfig.RIBA_VERSION_CODE -> "not newer"
            release.apkUrl != "https://dl.riba.one/apks/tiktokriba-${release.versionName}.apk" -> "APK not from dl.riba.one"
            !POST.matches(release.postUrl) -> "post not in t.me/tikriba"
            else -> null
        }
        if (problem != null) {
            Diary.w(id, "update ${release.versionName} ignored: $problem")
            return null
        }
        return release
    }

    /** Opens [url] (a release's post, checked, or the channel) in Telegram or the browser. */
    fun open(activity: Activity, url: String) {
        runCatching {
            activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { Diary.w(id, "could not open $url", it) }
    }

    /** Tells the server once that [release] reached this phone (signed-in accounts only). */
    private fun report(release: Release) {
        val token = RibaAccount.token() ?: return
        if (release.id in Prefs.updatesReported) return
        val reply = RibaApi.post("/v1/updates/received", JSONObject().put("releaseId", release.id), token)
        if (reply.ok) Prefs.updatesReported = Prefs.updatesReported + release.id
    }
}
