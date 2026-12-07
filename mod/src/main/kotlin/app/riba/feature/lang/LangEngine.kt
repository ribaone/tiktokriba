package app.riba.feature.lang

import android.text.Html
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.feature.Feature
import app.riba.hook.Hooks
import org.json.JSONObject
import java.io.File

/**
 * Shows TikTok in the installed language. TikTok's Resources ask two native
 * methods for every text by id and keep the answers, so that is where texts
 * are replaced: TikTok then formats and styles the new text as its own. The
 * language is read at start; installing or removing one takes a restart.
 */
object LangEngine : Feature {
    override val id = "lang"

    private const val UTILS = "com.ss.android.ugc.aweme.nxreword.utils.NxResourceUtils"

    /** A label of the profile's header ("Following", "Likes") as TikTok's server sends it. */
    private const val LABEL = "com.ss.android.ugc.profile.platform.base.data.Describe"

    /** The installed language: what it is, and its texts under this TikTok's keys. */
    class Active(
        val name: String,
        /** In the catalog, and which version of it; null for one of this phone's drafts. */
        val remote: String?,
        val version: Int,
        /** The draft it was made from, if it was. */
        val draft: String?,
        val base: String,
        val tiktokVersion: String,
        val strings: Map<String, Change>,
        val cover: Int,
    )

    @Volatile var active: Active? = null
        private set

    /** The language changed since TikTok started: a restart shows it. */
    @Volatile var restartNeeded = false
        private set

    private fun file(env: Env) = File(env.base.filesDir, "riba/lang/active.json")

    override fun wants(env: Env) = env.isMainProcess

    override fun install(env: Env): Boolean {
        val file = file(env)
        if (!file.exists()) return true
        var lang = runCatching { read(JSONObject(file.readText())) }
            .onFailure { Diary.e(id, "the installed language does not read", it) }.getOrNull() ?: return false
        if (lang.tiktokVersion != env.target.tiktokVersion) {
            // Once after a TikTok update: its texts may have new numbers.
            val texts = NxTexts.load(env.base.assets, lang.base)
            val now = texts?.let { Lang.resolve(lang.strings, it) }.orEmpty()
            Diary.i(id, "TikTok ${lang.tiktokVersion} -> ${env.target.tiktokVersion}: ${now.size} of ${lang.strings.size} texts found")
            if (texts == null) return false
            lang = Active(lang.name, lang.remote, lang.version, lang.draft, lang.base, env.target.tiktokVersion, now, lang.cover)
            write(env, lang)
        }
        active = lang
        val utils = env.findClass(UTILS) ?: return false.also { Diary.w(id, "no $UTILS") }

        val strings = HashMap<Int, String>()
        val plurals = HashMap<Long, String>()
        for ((key, change) in lang.strings) {
            val parts = key.split(':')
            val res = parts.getOrNull(1)?.toLongOrNull(16)?.toInt() ?: continue
            if (parts.size == 2) strings[res] = change.to
            else NxTexts.QUANTITIES[parts[2]]?.let { plurals[form(res, it)] = change.to }
        }
        val long = Long::class.javaPrimitiveType
        val int = Int::class.javaPrimitiveType
        val text = runCatching { utils.getDeclaredMethod("nativeGetText", long, int) }.getOrNull()
        val quantity = runCatching { utils.getDeclaredMethod("nativeGetQuantityString", long, int, int) }.getOrNull()
        val hooked = text != null && Hooks.after(text) { call ->
            strings[call.arg<Int>(1)]?.let { call.result = like(call.result, it) }
        } != null && quantity != null && Hooks.after(quantity) { call ->
            plurals[form(call.arg(1), call.arg(2))]?.let { call.result = like(call.result, it) }
        } != null
        // The header's labels come from the server, so there is no id: they are told by their text.
        // Only getSubText: getText also carries nicknames and bios.
        val byText = lang.strings.filterKeys { it.startsWith("s:") }.values.associate { it.from to it.to }
        val label = env.findClass(LABEL)?.let { runCatching { it.getDeclaredMethod("getSubText") }.getOrNull() }
        if (label == null) Diary.w(id, "no $LABEL.getSubText") else Hooks.after(label) { call -> byText[call.result]?.let { call.result = it } }
        Diary.i(id, "\"${lang.name}\": ${strings.size} strings, ${plurals.size} plural forms, hooked $hooked")
        return hooked
    }

    private fun form(id: Int, quantity: Int) = id.toLong() shl 8 or quantity.toLong()

    /** The new text as TikTok gives the old one: styled texts (<b> and so on) go through Html. */
    private fun like(original: Any?, text: String): CharSequence = when {
        original == null || original is String -> text
        android.os.Build.VERSION.SDK_INT >= 24 -> Html.fromHtml(text, 0)
        else -> @Suppress("DEPRECATION") Html.fromHtml(text)
    }

    /** Installs [strings]; how many of them this TikTok has, or null when it lacks the base language. Not on the main thread. */
    fun apply(env: Env, name: String, base: String, strings: Map<String, Change>, remote: String?, version: Int, draft: String?, cover: Int): Int? {
        val texts = NxTexts.load(env.base.assets, base) ?: return null
        val now = Lang.resolve(strings, texts)
        if (now.isEmpty()) return 0
        val lang = Active(name, remote, version, draft, base, env.target.tiktokVersion, now, cover)
        write(env, lang)
        active = lang
        restartNeeded = true
        Diary.i(id, "installed \"$name\": ${now.size} of ${strings.size} texts")
        return now.size
    }

    fun remove(env: Env) {
        file(env).delete()
        active = null
        restartNeeded = true
        Diary.i(id, "removed")
    }

    private fun write(env: Env, lang: Active) {
        val json = JSONObject().put("name", lang.name).putOpt("remote", lang.remote).put("version", lang.version).putOpt("draft", lang.draft)
            .put("base", lang.base).put("tiktokVersion", lang.tiktokVersion).put("strings", Lang.stringsJson(lang.strings)).put("cover", lang.cover)
        Langs.save(file(env), json)
    }

    private fun read(json: JSONObject) = Active(
        json.optString("name"), json.optString("remote").takeIf { it.isNotEmpty() }, json.optInt("version"),
        json.optString("draft").takeIf { it.isNotEmpty() }, json.getString("base"), json.optString("tiktokVersion"),
        Lang.strings(json.optJSONObject("strings")), json.optInt("cover"),
    )
}
