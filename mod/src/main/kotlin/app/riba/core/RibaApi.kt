package app.riba.core

import app.riba.BuildConfig
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * The Riba API (BuildConfig.RIBA_API, the main address and spare ones after
 * commas): JSON over HTTP, blocking, so callers run
 * it off the main thread. Every request says which mod and TikTok it comes from
 * (X-Riba-Client: versionCode/versionName/tiktokVersion).
 * An address that cannot be reached, or where something else answers (a domain
 * taken away shows a page, not JSON), gives way to the next one until TikTok
 * restarts.
 */
object RibaApi {
    /** HTTP status and JSON body; status -1 when the server could not be reached. */
    class Reply(val status: Int, val json: JSONObject?) {
        val ok get() = status in 200..299
        val errorCode: String? get() = json?.optJSONObject("error")?.optString("code")
    }

    @Volatile private var tiktokVersion = "?"

    private val hosts = BuildConfig.RIBA_API.split(',')
    @Volatile private var host = hosts[0]

    /** The address after [failed], unless another request has already moved on from it. */
    @Synchronized private fun leave(failed: String) {
        if (hosts.size > 1 && host == failed) {
            host = hosts[(hosts.indexOf(failed) + 1) % hosts.size]
            Diary.w("api", "$failed does not answer, trying $host")
        }
    }

    /** A link to the API (a badge's icon) at the address that answers now. */
    fun here(url: String): String = hosts.firstOrNull { url.startsWith("$it/") }?.let { host + url.removePrefix(it) } ?: url

    fun init(env: Env) {
        tiktokVersion = env.target.tiktokVersion
    }

    fun get(path: String, token: String? = null) = request("GET", path, null, token)

    fun post(path: String, body: JSONObject, token: String? = null, readTimeoutMs: Int = 15_000) = request("POST", path, body, token, readTimeoutMs)

    fun put(path: String, body: JSONObject, token: String? = null) = request("PUT", path, body, token)

    fun request(method: String, path: String, body: JSONObject?, token: String?, readTimeoutMs: Int = 15_000): Reply {
        repeat(hosts.size - 1) {
            val at = host
            send(at, method, path, body, token, readTimeoutMs)?.let { return it }
            leave(at)
        }
        val at = host
        return send(at, method, path, body, token, readTimeoutMs) ?: Reply(-1, null).also { leave(at) }
    }

    /** Null when the request can safely go to another address: it only reads, or never got to a server. */
    private fun send(at: String, method: String, path: String, body: JSONObject?, token: String?, readTimeoutMs: Int): Reply? {
        var connected = false
        val conn = runCatching { URL(at + path).openConnection() as HttpURLConnection }.getOrElse { return Reply(-1, null) }
        return try {
            conn.requestMethod = method
            conn.connectTimeout = 10_000
            conn.readTimeout = readTimeoutMs
            conn.setRequestProperty("accept", "application/json")
            conn.setRequestProperty("x-riba-client", "${BuildConfig.RIBA_VERSION_CODE}/${BuildConfig.RIBA_VERSION}/$tiktokVersion")
            if (token != null) conn.setRequestProperty("authorization", "Bearer $token")
            // Without a body Android sends anything but GET as an empty form, which the server refuses.
            val sent = body ?: if (method != "GET") JSONObject() else null
            if (sent != null) {
                conn.doOutput = true
                conn.setRequestProperty("content-type", "application/json")
            }
            conn.connect()
            connected = true
            if (sent != null) {
                conn.outputStream.use { it.write(sent.toString().toByteArray()) }
            }
            val status = conn.responseCode
            if (status != 204 && conn.contentType?.startsWith("application/json") != true) {
                Diary.w("api", "$method $path: $status, not from our server")
                // Our proxy without the API behind it looks the same, and may have passed a change on: only reads are repeated.
                if (method == "GET") return null
                leave(at)
                return Reply(-1, null)
            }
            val text = (if (status < 400) conn.inputStream else conn.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) }
            Reply(status, text?.takeIf { it.isNotBlank() }?.let { runCatching { JSONObject(it) }.getOrNull() })
        } catch (e: Exception) {
            Diary.w("api", "$method $path: ${e.javaClass.simpleName}")
            // Cut off after connecting: a change may have got through, so it is not sent twice.
            if (!connected || method == "GET") return null
            leave(at)
            Reply(-1, null)
        } finally {
            conn.disconnect()
        }
    }
}
