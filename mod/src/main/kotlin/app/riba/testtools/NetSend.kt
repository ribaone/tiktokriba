package app.riba.testtools

import android.net.Uri
import android.os.Handler
import android.os.Looper
import app.riba.Riba
import app.riba.core.Diary
import java.lang.reflect.Method
import java.lang.reflect.ParameterizedType
import java.util.concurrent.Executors

/** A request to send: what the builder edits. */
class Draft(
    var method: String = "GET",
    var url: String = "",
    val headers: MutableList<Pair<String, String>> = mutableListOf(),
    var body: String = "",
    var mime: String = Bodies.FORM,
    /** A body that is not text (protobuf...), sent as it was while [body] is left empty. */
    var bytes: ByteArray? = null,
    /** Let TikTok's interceptors add its common parameters (device, app, ts...). GET only: TTNet's POST always adds them. */
    var commonParams: Boolean = true,
) {
    fun bodyBytes(): ByteArray? = when {
        method == "GET" -> null
        body.isNotEmpty() -> body.toByteArray()
        else -> bytes
    }

    companion object {
        /** A captured request again, as TikTok's code made it: the interceptors and the signing then run afresh. */
        fun of(entry: NetEntry): Draft {
            val http = entry.app ?: entry.wire ?: return Draft()
            val text = http.body?.let { Bodies.textOrNull(it) }
            return Draft(
                method = if (http.method == "GET") "GET" else "POST",
                url = http.url,
                headers = http.headers.filterNot { NetSend.isSignature(it.first) }.toMutableList(),
                body = text.orEmpty(),
                mime = http.mime?.substringBefore(';')?.trim() ?: Bodies.FORM,
                bytes = if (text == null) http.body else null,
                commonParams = entry.app !== entry.wire || entry.wire?.url?.contains("device_id=") != true,
            )
        }
    }
}

/**
 * Sends requests through TikTok's own network stack, so they get everything
 * TikTok's do: common parameters, cookies, tokens and, in Cronet, the security
 * SDK's signature (X-Argus, X-Gorgon, X-Khronos, X-Ladon...). A signature is
 * made for one address and body at one moment, so a captured one is never
 * reused: replays drop it and are signed again.
 *
 * The way in is TTNet's generic API, com.bytedance.ttnet.INetworkApi (real
 * names; its doGet and postBody), made by TikTok's IRetrofitFactory for the
 * address's host. The result is read from the monitor's own record of the call.
 */
object NetSend {
    private const val TAG = "testtools"
    private const val REGISTRY = "com.ss.android.ugc.aweme.framework.services.PluggableExtentionKt"
    private const val SERVICE_MANAGER = "com.ss.android.ugc.aweme.framework.services.ServiceManager"
    private const val RETROFIT_FACTORY = "com.bytedance.ies.ugc.aweme.network.IRetrofitFactory"
    private const val NETWORK_API = "com.bytedance.ttnet.INetworkApi"

    /** Headers the stack adds and signs itself: never sent from a draft. */
    val SIGNATURE = setOf(
        "x-argus", "x-gorgon", "x-khronos", "x-ladon", "x-helios", "x-medusa", "x-bogus", "x-ss-stub", "x-ss-req-ticket",
    )

    fun isSignature(name: String) = name.lowercase() in SIGNATURE

    /** What the security SDK answers with. */
    private val SDK_OUTPUT = setOf("x-argus", "x-gorgon", "x-khronos", "x-ladon", "x-helios", "x-medusa", "x-bogus")

    /** Headers of TikTok's request protection worth pointing out: the signature and TTNet's / the passport's own. */
    private val SECURITY_PREFIXES = listOf("tt-ticket-guard", "tt-device-guard", "passport-sdk-sign", "x-tt-token", "x-bd-client-key", "x-bd-kmsv", "x-ss-dp", "x-tt-passport-csrf-token")

    fun isSecurity(name: String) = isSignature(name) || SECURITY_PREFIXES.any { name.lowercase().startsWith(it) }

    private val worker = Executors.newSingleThreadExecutor { Thread(it, "riba-testtools-send").apply { isDaemon = true } }
    private val main = Handler(Looper.getMainLooper())

    class Result(val entry: NetEntry?, val error: String?)

    fun send(draft: Draft, done: (Result) -> Unit) {
        val copy = Draft(draft.method, draft.url.trim(), draft.headers.toMutableList(), draft.body, draft.mime, draft.bytes, draft.commonParams)
        worker.execute {
            val result = runCatching { sendNow(copy) }.getOrElse {
                Diary.e(TAG, "send failed", it)
                Result(null, (it.cause ?: it).toString())
            }
            main.post { done(result) }
        }
    }

    private fun sendNow(draft: Draft): Result {
        val loader = Riba.env.classLoader
        val u = Uri.parse(draft.url)
        if (u.scheme.isNullOrEmpty() || u.host.isNullOrEmpty()) return Result(null, "Нужен полный адрес: https://хост/путь")
        val base = "${u.scheme}://${u.encodedAuthority}"
        val relative = draft.url.substring(base.length).ifEmpty { "/" }

        val api = networkApi(base) ?: return Result(null, "Нет IRetrofitFactory / INetworkApi в этой версии TikTok")
        val apiClass = Class.forName(NETWORK_API, false, loader)
        val doGet = apiClass.methods.first { it.name == "doGet" }
        val header = headerClass(doGet) ?: return Result(null, "Не найден класс заголовка TTNet")
        val make = header.getConstructor(String::class.java, String::class.java)
        val headers = ArrayList<Any>(draft.headers.filter { it.first.isNotBlank() && !isSignature(it.first) }.map { make.newInstance(it.first.trim(), it.second) })

        val call: Any = (if (draft.method == "GET") {
            doGet.invoke(api, draft.commonParams, -1, relative, LinkedHashMap<String, String>(), headers, null)
        } else {
            val bytes = draft.bodyBytes() ?: ByteArray(0)
            val typed = NetLog.typedByteArray!!.getConstructor(String::class.java, ByteArray::class.java, Array<String>::class.java)
                .newInstance(draft.mime, bytes, emptyArray<String>())
            apiClass.methods.first { it.name == "postBody" }
                .invoke(api, -1, relative, LinkedHashMap<String, String>(), typed, headers)
        }) ?: return Result(null, "INetworkApi не дал вызова")
        var entry: NetEntry? = null
        NetLog.sending.set { entry = it }
        val error = try {
            doGet.returnType.getMethod("execute").invoke(call)
            null
        } catch (t: Throwable) {
            val cause = (t as? java.lang.reflect.InvocationTargetException)?.targetException ?: t
            // An HTTP error answer is an exception too; the record has its status and body.
            if ((entry?.status ?: 0) > 0) null else cause.toString()
        } finally {
            NetLog.sending.remove()
        }
        return Result(entry, error)
    }

    /** IRetrofitFactory's (String) -> builder whose create(Class) makes the service, for [base]. */
    private fun networkApi(base: String): Any? {
        val loader = Riba.env.classLoader
        val factoryType = runCatching { Class.forName(RETROFIT_FACTORY, false, loader) }.getOrNull() ?: return null
        val factory = service(factoryType) ?: return null
        val make = factoryType.methods.firstOrNull { m ->
            m.parameterTypes.contentEquals(arrayOf(String::class.java)) &&
                runCatching { m.returnType.getMethod("create", Class::class.java) }.isSuccess
        } ?: return null
        val retrofit = make.invoke(factory, base) ?: return null
        val api = Class.forName(NETWORK_API, false, loader)
        return make.returnType.getMethod("create", Class::class.java).invoke(retrofit, api)
    }

    private fun service(type: Class<*>): Any? {
        val loader = Riba.env.classLoader
        runCatching {
            Class.forName(REGISTRY, false, loader).getMethod("pluggableSpi", Class::class.java).invoke(null, type)
        }.getOrNull()?.let { return it }
        return runCatching {
            val manager = Class.forName(SERVICE_MANAGER, false, loader)
            val instance = manager.getMethod("get").invoke(null)
            manager.getMethod("getService", Class::class.java).invoke(instance, type)
        }.getOrNull()
    }

    /** TTNet's Header (obfuscated): the element type of doGet's List<Header> parameter. */
    private fun headerClass(doGet: Method): Class<*>? =
        doGet.genericParameterTypes.firstNotNullOfOrNull { t ->
            ((t as? ParameterizedType)?.takeIf { it.rawType == List::class.java }?.actualTypeArguments?.firstOrNull() as? Class<*>)
        }

    /**
     * The security SDK's own Java signer (MetaSec's, ms.bd.o): the object in the
     * static field AbsCronetDependAdapter.onCallToAddSecurityFactor reads, an
     * obfuscated name the patcher finds. It takes the headers as Map<String,
     * List<String>>, the way the adapter hands them over, and answers the
     * signature headers.
     */
    private fun sdkSigner(): ((String, List<Pair<String, String>>) -> List<Pair<String, String>>?)? {
        Apis.all()
        val ref = Apis.signer ?: return null
        val holder = runCatching {
            Class.forName(ref.substringBefore('#'), false, Riba.env.classLoader).getDeclaredField(ref.substringAfter('#'))
                .apply { isAccessible = true }.get(null)
        }.getOrNull() ?: return null
        val method = holder.javaClass.methods.firstOrNull {
            it.name == "onCallToAddSecurityFactor" && it.parameterTypes.contentEquals(arrayOf(String::class.java, Map::class.java))
        } ?: return null
        return { url, headers ->
            val map = HashMap<String, List<String>>()
            for ((k, v) in headers) map[k] = (map[k].orEmpty() + v)
            (method.invoke(holder, url, map) as? Map<*, *>)?.entries?.map { (k, v) -> k.toString() to ((v as? List<*>)?.joinToString(",") ?: v.toString()) }
        }
    }

    /**
     * The signature the security SDK would give this request now, without
     * sending it: the same provider call Cronet makes (see [NetLog.signer]),
     * with the draft's headers and the body's X-SS-STUB (TTNet's MD5 of the
     * body), which the signature covers.
     */
    fun sign(draft: Draft, done: (List<Pair<String, String>>?, String?) -> Unit) {
        worker.execute {
            val result = runCatching {
                val signer = NetLog.signer ?: sdkSigner()
                    ?: return@runCatching null to "Подписывать нечем: нет ни вызова из Cronet, ни Java-подписанта SDK (${Apis.signer ?: "якорь не найден"})"
                // Everything that goes out is signed over, X-SS-REQ-TICKET too; only the SDK's own answers are left out.
                val headers = draft.headers.filter { it.first.isNotBlank() && it.first.lowercase() !in SDK_OUTPUT && !it.first.equals("x-ss-stub", true) }
                    .map { it.first.lowercase() to it.second }.toMutableList()
                draft.bodyBytes()?.let { bytes ->
                    val typed = NetLog.typedByteArray!!.getConstructor(String::class.java, ByteArray::class.java, Array<String>::class.java)
                        .newInstance(draft.mime, bytes, emptyArray<String>())
                    (typed.javaClass.getMethod("md5Stub").invoke(typed) as? String)?.let { headers += "x-ss-stub" to it }
                }
                NetLog.signingOnly.set(true)
                val pairs = try {
                    signer(draft.url.trim(), headers)
                } finally {
                    NetLog.signingOnly.remove()
                }
                if (pairs.isNullOrEmpty()) null to "SDK ничего не вернул (адрес не из тех, что он подписывает?)" else pairs to null
            }.getOrElse { null to ((it.cause ?: it).toString()) }
            main.post { done(result.first, result.second) }
        }
    }
}
