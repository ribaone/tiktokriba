package app.riba.feature.server

import android.os.Build
import android.os.Handler
import android.os.Looper
import app.riba.core.Diary
import app.riba.core.RibaApi
import org.json.JSONObject

/**
 * "Send feedback": a bug, an idea or anything else, to the Riba server
 * (POST /v1/feedback), where admins read it. It goes as the signed-in Riba
 * account, never without one; the diary goes only when the sender chooses.
 * The server limits how often one account may write.
 */
object Feedback {
    enum class Kind(val wire: String) { BUG("bug"), IDEA("idea"), OTHER("other") }

    sealed class Sent {
        object Done : Sent()
        /** Too many from this sender lately. */
        object TooOften : Sent()
        object Offline : Sent()
        /** Not signed in to Riba, or the server no longer takes the token. */
        object SignedOut : Sent()
        class Refused(val code: String?) : Sent()
    }

    /** The most of the diary sent: its end, where the latest start is. */
    private const val DIARY_MAX = 150_000

    private val main = Handler(Looper.getMainLooper())

    val device: String get() = "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}"

    /** [extra] goes before the diary (a crash report), so it is read first. */
    fun send(kind: Kind, text: String, contact: String?, withDiary: Boolean, extra: String? = null, then: (Sent) -> Unit) {
        RibaAccount.handler.post {
            val token = RibaAccount.token() ?: run {
                main.post { then(Sent.SignedOut) }
                return@post
            }
            val body = JSONObject()
                .put("kind", kind.wire)
                .put("text", text.trim())
                .put("device", device)
            contact?.trim()?.takeIf { it.isNotEmpty() }?.let { body.put("contact", it.take(200)) }
            if (withDiary) {
                val diary = listOfNotNull(extra?.take(40_000), Diary.read().takeLast(DIARY_MAX)).filter { it.isNotEmpty() }
                body.put("diary", diary.joinToString("\n\n----- diary -----\n").ifEmpty { null } ?: JSONObject.NULL)
            }
            val reply = runCatching { RibaApi.post("/v1/feedback", body, token, readTimeoutMs = 30_000) }.getOrNull()
            val sent = when {
                reply == null || reply.status == -1 -> Sent.Offline
                reply.ok -> Sent.Done
                reply.status == 429 -> Sent.TooOften
                reply.status == 401 -> Sent.SignedOut
                else -> Sent.Refused(reply.errorCode)
            }
            Diary.i("feedback", "${kind.wire}: ${sent.javaClass.simpleName}${if (reply?.ok == false) " ${reply.status} ${reply.errorCode}" else ""}")
            main.post { then(sent) }
        }
    }
}
