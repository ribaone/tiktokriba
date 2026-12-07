package app.riba.feature.ghost

import android.net.Uri
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Prefs
import app.riba.core.Reflect
import app.riba.feature.Feature
import app.riba.hook.Hooks
import java.io.IOException

/**
 * Ghost mode: TikTok does not tell anyone what you are doing. Each part has its
 * own switch under one master switch; nothing changes in what you see.
 *
 * Over HTTP, TikTok reports a few things with requests of their own; with the
 * part on, the request ends with a network error before it leaves (in
 * SsHttpCall.getResponseWithInterceptorChain, its retrofit's single exit; the
 * request is its field originalRequest):
 *  - online status: /tiktok/v1/activity_status/report;
 *  - profile views: /tiktok/user/profile/view_record/add/v1 (the profile itself
 *    loads with another request);
 *  - story views: /tiktok/story/view/report/v1;
 *  - LIVE views: /webcast/room/enter/ and /webcast/room/leave/.
 *
 * In messages, the IM SDK sends every request through its handler base
 * classes (anchor "im.handler") as a RequestBody (real proto): a body carrying "typing"
 * (send_input_status_body) or "read" (mark_conversation_read_body,
 * batch_mark_read_body) is not sent.
 */
object Ghost : Feature {
    override val id = "ghost"

    private const val HTTP_CALL = "com.bytedance.retrofit2.SsHttpCall"
    private const val REQUEST_BODY = "com.bytedance.im.core.proto.RequestBody"

    private enum class Part(val paths: List<String>, val on: () -> Boolean) {
        ONLINE(listOf("/tiktok/v1/activity_status/report"), { Prefs.ghostOnline }),
        PROFILE(listOf("/tiktok/user/profile/view_record/add/v1"), { Prefs.ghostProfile }),
        STORY(listOf("/tiktok/story/view/report/v1"), { Prefs.ghostStory }),
        LIVE(listOf("/webcast/room/enter/", "/webcast/room/leave/"), { Prefs.ghostLive }),
    }

    override fun wants(env: Env) = env.isMainProcess

    override fun install(env: Env): Boolean {
        val http = installHttp(env)
        val im = installIm(env)
        Diary.i(id, "http: $http, messages: $im")
        return http || im
    }

    private fun installHttp(env: Env): Boolean {
        val call = env.findClass(HTTP_CALL) ?: return false
        val chain = runCatching { call.getDeclaredMethod("getResponseWithInterceptorChain") }.getOrNull() ?: return false
        val original = runCatching { call.getDeclaredField("originalRequest").apply { isAccessible = true } }.getOrNull() ?: return false
        return Hooks.before(chain) { c ->
            if (!Prefs.ghost) return@before
            val request = original.get(c.thisObject) ?: return@before
            val url = Reflect.call(request, "getUrl") as? String ?: return@before
            val path = Uri.parse(url).path ?: return@before
            val part = Part.entries.firstOrNull { p -> p.on() && p.paths.any { path.startsWith(it) } } ?: return@before
            c.throwable = IOException("TikTok Riba ghost mode: ${part.name.lowercase()} not reported")
            Diary.i(id, "kept quiet: $path")
        } != null
    }

    private fun installIm(env: Env): Boolean {
        val handlers = env.target.anchor("im.handler")?.split(',')?.mapNotNull(env::findClass).orEmpty()
        if (handlers.isEmpty()) return false
        val body = env.findClass(REQUEST_BODY) ?: return false
        val typing = body.getField("send_input_status_body")
        val read = listOf(body.getField("mark_conversation_read_body"), body.getField("batch_mark_read_body"))
        val sends = handlers.flatMap { it.declaredMethods.toList() }.filter { it.parameterTypes.size >= 2 && it.parameterTypes[0] == Integer.TYPE && it.parameterTypes[1] == body }
        return sends.count { m ->
            Hooks.before(m) { c ->
                val b = c.args[1] ?: return@before
                if (!Prefs.ghost) return@before
                val what = when {
                    Prefs.ghostTyping && typing.get(b) != null -> "typing"
                    Prefs.ghostRead && read.any { it.get(b) != null } -> "read"
                    else -> return@before
                }
                c.result = if (m.returnType == java.lang.Long.TYPE) -1L else null
                Diary.i(id, "kept quiet: $what")
            } != null
        } > 0
    }
}
