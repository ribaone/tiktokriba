package app.riba.feature.links

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Prefs
import app.riba.feature.Feature
import app.riba.hook.Hooks
import java.net.HttpURLConnection
import java.net.URL

/**
 * Share links without tracking.
 *
 * TikTok's links carry who shared them and from where (u_code, _t, _r,
 * share_app_id, utm_*, …) in the query. The link is cleaned on the way out:
 *  - ShareInfo.getShareUrl(), the post's link before anything is built from it;
 *  - the clipboard ("Copy link") and the text handed to other apps;
 *  - a short vm./vt.tiktok.com link copied to the clipboard is opened in the
 *    background, and replaced by the clean full link it leads to.
 * A tiktok.com link keeps its path (…/@user/video/id) and loses its query.
 */
object CleanLinks : Feature {
    override val id = "links"

    private const val SHARE_INFO = "com.ss.android.ugc.aweme.base.share.ShareInfo"
    private val URL_IN_TEXT = Regex("""https?://[^\s"'<>]+""")
    private val SHORT_HOSTS = setOf("vm.tiktok.com", "vt.tiktok.com")

    override fun wants(env: Env) = env.isMainProcess

    override fun install(env: Env): Boolean {
        var hooks = 0
        env.findClass(SHARE_INFO)?.runCatching { getDeclaredMethod("getShareUrl") }?.getOrNull()?.let { m ->
            if (Hooks.after(m) { call -> if (Prefs.cleanLinks) (call.result as? String)?.let { call.result = clean(it) } } != null) hooks++
        }

        val setClip = ClipboardManager::class.java.getMethod("setPrimaryClip", ClipData::class.java)
        if (Hooks.before(setClip) { call ->
                if (!Prefs.cleanLinks) return@before
                val clip = call.args[0] as? ClipData ?: return@before
                if (clip.itemCount != 1) return@before
                val text = clip.getItemAt(0).text?.toString() ?: return@before
                if (ownWrite) return@before // our own write, below
                val cleaned = clean(text)
                val short = shortLink(cleaned)
                if (short != null) {
                    // One write, not two: TikTok's copy waits until the short link is opened.
                    call.result = null
                    expandLater(call.thisObject as ClipboardManager, clip.description.label, cleaned, short)
                } else if (cleaned != text) {
                    call.args[0] = ClipData.newPlainText(clip.description.label, cleaned)
                }
            } != null
        ) hooks++

        val extra = object : app.riba.hook.MethodHook() {
            override fun before(call: app.riba.hook.HookCall) {
                if (Prefs.cleanLinks && call.args[0] == Intent.EXTRA_TEXT) {
                    (call.args[1] as? CharSequence)?.toString()?.let { call.args[1] = clean(it) }
                }
            }
        }
        for (type in listOf(String::class.java, CharSequence::class.java)) {
            if (Hooks.hook(Intent::class.java.getMethod("putExtra", String::class.java, type), extra) != null) hooks++
        }
        Diary.i(id, "$hooks hooks")
        return hooks > 0
    }

    /** Every tiktok.com link in [text] without its query and fragment. */
    fun clean(text: String): String = URL_IN_TEXT.replace(text) { m ->
        val url = m.value
        val host = runCatching { URL(url).host.lowercase() }.getOrNull() ?: return@replace url
        if ((host == "tiktok.com" || host.endsWith(".tiktok.com")) && host !in SHORT_HOSTS) {
            url.substringBefore('?').substringBefore('#')
        } else {
            url
        }
    }

    private fun shortLink(text: String): String? =
        URL_IN_TEXT.findAll(text).map { it.value }.firstOrNull { link ->
            runCatching { URL(link).host.lowercase() in SHORT_HOSTS }.getOrDefault(false)
        }

    /** True while this feature writes the clipboard itself (main thread), so its hook lets it through. */
    private var ownWrite = false

    /**
     * Follows [short] to where it leads and copies the clean link instead; if it
     * cannot be followed, copies what TikTok wanted to copy. Either way, one write.
     */
    private fun expandLater(clipboard: ClipboardManager, label: CharSequence?, text: String, short: String) {
        Thread({
            val target = runCatching { follow(short) }.onFailure { Diary.w(id, "could not open $short", it) }.getOrNull()
            val result = if (target != null) text.replace(short, clean(target)) else text
            Handler(Looper.getMainLooper()).post {
                ownWrite = true
                runCatching { clipboard.setPrimaryClip(ClipData.newPlainText(label, result)) }
                    .onFailure { Diary.w(id, "could not copy", it) }
                ownWrite = false
                if (target != null) Diary.i(id, "short link copied as its clean target")
            }
        }, "riba-links").start()
    }

    private fun follow(start: String): String? {
        var url = start
        repeat(4) {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 8_000
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Mobile Safari/537.36")
            }
            try {
                val next = conn.getHeaderField("Location") ?: return url.takeIf { it != start }
                url = URL(URL(url), next).toString()
                val host = URL(url).host.lowercase()
                if (host !in SHORT_HOSTS && url.contains("/video/")) return url
            } finally {
                conn.disconnect()
            }
        }
        return url.takeIf { it != start }
    }
}
