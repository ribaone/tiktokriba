package app.riba.testtools

import android.net.Uri
import android.os.Handler
import android.os.Looper
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Reflect
import app.riba.hook.Hooks
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.lang.reflect.Field
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.IdentityHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/** One HTTP message as it was at one stage: method, address, headers, body. */
class Http(
    val method: String,
    val url: String,
    val headers: List<Pair<String, String>>,
    val body: ByteArray?,
    val mime: String?,
    /** Why there is no body although there was one (too big, a stream, a file). */
    val bodyNote: String?,
) {
    fun header(name: String) = headers.firstOrNull { it.first.equals(name, ignoreCase = true) }?.second
}

/**
 * One request TikTok made, at its stages:
 *  - [app]: as TikTok's code built it (SsHttpCall.originalRequest);
 *  - [wire]: after TikTok's interceptors (common parameters), what
 *    CallServerInterceptor hands to TTNet's client;
 *  - [sent]: the headers TTNet's client handed to Cronet (cookies, X-Tt-Token,
 *    X-SS-REQ-TICKET, ticket guard...), from TTNet's own record of the call;
 *  - [signed]/[signature]: when Cronet asks Java for the security SDK's
 *    headers (X-Argus, X-Gorgon, X-Khronos, X-Ladon...), what it asked with and
 *    what it got. TikTok 48 signs in native code (MetaSec) without asking
 *    Java: there these stay empty and the signature can only be made anew
 *    ([NetSend.sign]).
 */
class NetEntry(val id: Int, val at: Long) {
    @Volatile var app: Http? = null
    @Volatile var wire: Http? = null
    @Volatile var signed: List<Pair<String, String>>? = null
    @Volatile var signature: List<Pair<String, String>>? = null
    @Volatile var status = 0
    @Volatile var reason: String? = null
    @Volatile var response: Http? = null
    @Volatile var error: String? = null
    @Volatile var done = 0L
    /** Sent from the request builder. */
    @Volatile var ours = false
    /** A @Streaming call (a download): TikTok reads its body as it comes, it is left alone. */
    @Volatile var streaming = false
    /** TTNet's own record of the call (the raw response's extra info), until its texts are taken. */
    @Volatile internal var info: Any? = null
    /** The JSON texts of TTNet's record, read as JSON only when the entry is opened. */
    @Volatile internal var infoTexts: List<String>? = null
    private var infoRead = false
    private var sentRead: List<Pair<String, String>>? = null
    private var logRead: org.json.JSONObject? = null

    /** Headers TTNet handed to Cronet, from its record. */
    val sent: List<Pair<String, String>>? get() {
            readInfo()
            return sentRead
        }
    /** TTNet's request log: timings, DNS, redirects, the host it really went to. */
    val requestLog: org.json.JSONObject? get() {
            readInfo()
            return logRead
        }

    /**
     * Told apart by content, not by field names: the log has "base" and
     * "timing"; the headers have Cookie or TTNet's own X-SS-REQ-TICKET.
     */
    @Synchronized private fun readInfo() {
        if (infoRead) return
        val texts = infoTexts ?: return
        infoRead = true
        for (text in texts) {
            val json = runCatching { org.json.JSONObject(text) }.getOrNull() ?: continue
            val keys = json.keys().asSequence().toList()
            when {
                "base" in keys && "timing" in keys -> logRead = json
                keys.any { it.equals("cookie", true) || it.equals("x-ss-req-ticket", true) } ->
                    sentRead = keys.map { it to json.optString(it) }
            }
        }
    }
    /** Seen only by Cronet's signing (no retrofit call around it). */
    @Volatile var cronetOnly = false

    val method get() = wire?.method ?: app?.method ?: "?"
    val url get() = wire?.url ?: app?.url ?: ""
    val uri: Uri get() = Uri.parse(url)
    val path: String get() = uri.path.orEmpty()
    val host: String get() = uri.host.orEmpty()
    val finished get() = done != 0L
    val millis get() = if (done != 0L) done - at else -1L
    internal var bytes = 0L
}

/**
 * The request monitor's recorder. Hooks, all on real (unobfuscated) names:
 *  - SsHttpCall.getResponseWithInterceptorChain: the request as the app made it,
 *    kept for the thread while the interceptors run;
 *  - CallServerInterceptor.intercept: the last interceptor, the request as it
 *    goes out, then the outcome;
 *  - CallServerInterceptor.parseResponse: the raw response; its body is read
 *    once and put back as a TypedByteArray, so TikTok still reads all of it;
 *  - CronetUrlRequest(Context).addSecurityFactor: where native Cronet asks
 *    Java for the signature headers. TikTok 48 does not (MetaSec signs in
 *    native code), the hooks stay for builds that do.
 * TTNet's record of the call (the raw response's extra info) adds the headers
 * it handed to Cronet and its request log.
 */
object NetLog {
    private const val TAG = "testtools"
    private const val SS_HTTP_CALL = "com.bytedance.retrofit2.SsHttpCall"
    private const val CALL_SERVER = "com.bytedance.retrofit2.CallServerInterceptor"
    private const val CRONET_REQUEST = "com.ttnet.org.chromium.net.impl.CronetUrlRequest"
    private const val CRONET_CONTEXT = "com.ttnet.org.chromium.net.impl.CronetUrlRequestContext"
    private const val TYPED_OUTPUT = "com.bytedance.retrofit2.mime.TypedOutput"
    private const val TYPED_INPUT = "com.bytedance.retrofit2.mime.TypedInput"
    private const val TYPED_BYTE_ARRAY = "com.bytedance.retrofit2.mime.TypedByteArray"

    const val MAX_ENTRIES = 500
    const val REQUEST_CAP = 512 * 1024
    const val RESPONSE_CAP = 2 * 1024 * 1024
    private const val TOTAL_CAP = 24L * 1024 * 1024

    private val entries = ArrayDeque<NetEntry>()
    private var total = 0L
    private val ids = AtomicInteger()
    private val inFlight = Collections.synchronizedMap(IdentityHashMap<Any, NetEntry>())
    private val appRequest = ThreadLocal<Any?>()
    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    @Volatile private var notifyQueued = false

    /** Set by [NetSend] around its own calls: the entry they make is handed to it. */
    internal val sending = ThreadLocal<((NetEntry) -> Unit)?>()
    /** Set by [NetSend.sign]: Cronet's signing is asked directly, nothing is recorded. */
    internal val signingOnly = ThreadLocal<Boolean>()

    @Volatile var installed = false
        private set

    /** Asks the security SDK for a signature, through the provider (or Cronet object) last seen signing. */
    @Volatile internal var signer: ((String, List<Pair<String, String>>) -> List<Pair<String, String>>?)? = null
    internal var typedOutput: Class<*>? = null
    internal var typedByteArray: Class<*>? = null

    fun snapshot(): List<NetEntry> = synchronized(entries) { entries.toList() }.asReversed()

    fun byId(id: Int): NetEntry? = synchronized(entries) { entries.firstOrNull { it.id == id } }

    fun clear() {
        synchronized(entries) {
            entries.clear()
            total = 0
        }
        changed()
    }

    fun listen(block: () -> Unit): () -> Unit {
        listeners += block
        return { listeners -= block }
    }

    /** Listeners hear about changes at most every 300 ms, on the main thread. */
    private fun changed() {
        if (notifyQueued) return
        notifyQueued = true
        main.postDelayed({
            notifyQueued = false
            listeners.forEach { runCatching(it).onFailure { t -> Diary.e(TAG, "listener", t) } }
        }, 300)
    }

    fun install(env: Env): Boolean {
        typedOutput = env.findClass(TYPED_OUTPUT)
        typedByteArray = env.findClass(TYPED_BYTE_ARRAY)
        val app = installApp(env)
        val wire = installWire(env)
        val sign = installSign(env)
        Diary.i(TAG, "monitor: app $app, wire $wire, signature $sign")
        installed = wire
        return wire
    }

    private fun installApp(env: Env): Boolean {
        val call = env.findClass(SS_HTTP_CALL) ?: return false
        val chain = runCatching { call.getDeclaredMethod("getResponseWithInterceptorChain") }.getOrNull() ?: return false
        val original = runCatching { call.getDeclaredField("originalRequest").apply { isAccessible = true } }.getOrNull() ?: return false
        return Hooks.hook(chain, object : app.riba.hook.MethodHook() {
            override fun before(call: app.riba.hook.HookCall) {
                if (TestPrefs.capture || sending.get() != null) appRequest.set(original.get(call.thisObject))
            }

            override fun after(call: app.riba.hook.HookCall) = appRequest.remove()
        }) != null
    }

    private fun installWire(env: Env): Boolean {
        val server = env.findClass(CALL_SERVER) ?: return false
        val intercept = server.declaredMethods.firstOrNull { it.name == "intercept" && it.parameterTypes.size == 1 } ?: return false
        val parse = server.declaredMethods.firstOrNull { it.name == "parseResponse" && it.parameterTypes.size == 2 && !Modifier.isStatic(it.modifiers) }
        val hooked = Hooks.hook(intercept, object : app.riba.hook.MethodHook() {
            override fun before(call: app.riba.hook.HookCall) {
                val handOver = sending.get()
                if (!TestPrefs.capture && handOver == null) return
                val request = Reflect.call(call.args[0], "request") ?: return
                val entry = NetEntry(ids.incrementAndGet(), System.currentTimeMillis())
                entry.wire = http(request)
                entry.app = appRequest.get()?.takeIf { it !== request }?.let(::http) ?: entry.wire
                entry.ours = handOver != null
                entry.streaming = Reflect.call(request, "isResponseStreaming") == true
                inFlight[call.thisObject] = entry
                add(entry)
                handOver?.invoke(entry)
            }

            override fun after(call: app.riba.hook.HookCall) {
                val entry = inFlight.remove(call.thisObject) ?: return
                call.throwable?.let { entry.error = it.toString() }
                entry.info?.let { runCatching { entry.infoTexts = infoTexts(it) } }
                entry.info = null
                entry.done = System.currentTimeMillis()
                changed()
            }
        }) != null
        if (hooked && parse != null) Hooks.before(parse) { c ->
            val entry = inFlight[c.thisObject] ?: return@before
            val raw = c.args[0] ?: return@before
            runCatching { readResponse(entry, raw) }.onFailure {
                entry.error = it.toString()
                // The body stream was started: TikTok would have failed reading it too.
                if (it is java.io.IOException) c.throwable = it
            }
        }
        return hooked
    }

    /**
     * Where the signature comes from: native Cronet calls back into Java,
     * CronetUrlRequestContext.addSecurityFactor (newer TTNet) or
     * CronetUrlRequest.addSecurityFactor (older), with the address and the
     * headers it is about to send; the answer is the security SDK's headers.
     * Both go on through the app provider (AbsCronetDependAdapter's final
     * onCallToAddSecurityFactor), but that one is inlined in TikTok's compiled
     * code, so the JNI entry points are hooked: nothing can inline those.
     * Checked on TikTok 48.0.2: neither is called, MetaSec signs natively
     * (TTNet's log says "x-metasec-mssdk-used"); then [NetSend.sign] is the
     * way to see a signature.
     */
    private fun installSign(env: Env): Boolean {
        var any = false
        for (name in listOf(CRONET_CONTEXT, CRONET_REQUEST)) {
            val m = env.findClass(name)?.declaredMethods?.firstOrNull {
                it.name == "addSecurityFactor" && it.parameterTypes.contentEquals(arrayOf(String::class.java, Array<String>::class.java))
            } ?: continue
            m.isAccessible = true
            val where = name.substringAfterLast('.')
            any = Hooks.after(m) { c ->
                val self = c.thisObject ?: return@after
                if (signer == null) Diary.i(TAG, "signature comes through $where")
                signer = { url, headers -> pairs(m.invoke(self, url, headers.flatMap { listOf(it.first, it.second) }.toTypedArray()) as? Array<*>) }
                if (signingOnly.get() == true || !TestPrefs.capture) return@after
                val url = c.args[0] as? String ?: return@after
                record(url, pairs(c.args[1] as? Array<*>), pairs(c.result as? Array<*>))
            } != null || any
        }
        return any
    }

    private fun record(url: String, signed: List<Pair<String, String>>, added: List<Pair<String, String>>) {
        val entry = match(url) ?: NetEntry(ids.incrementAndGet(), System.currentTimeMillis()).also {
            it.cronetOnly = true
            it.wire = Http("?", url, signed, null, null, null)
            it.done = it.at
            add(it)
        }
        entry.signed = signed
        entry.signature = added
        changed()
    }

    /** The unfinished entry Cronet is signing: the same address, else the same path and query, else the same path. */
    private fun match(url: String): NetEntry? {
        val open = synchronized(entries) { entries.filter { !it.finished && it.signature == null && !it.cronetOnly } }.asReversed()
        if (open.isEmpty()) return null
        open.firstOrNull { it.url == url }?.let { return it }
        val u = Uri.parse(url)
        val query = u.encodedQuery?.split('&')?.sorted()
        open.firstOrNull { it.path == u.path && it.uri.encodedQuery?.split('&')?.sorted() == query }?.let { return it }
        return open.firstOrNull { it.path == u.path }
    }

    private fun pairs(array: Array<*>?): List<Pair<String, String>> {
        array ?: return emptyList()
        return (0 until array.size / 2).map { (array[2 * it]?.toString() ?: "") to (array[2 * it + 1]?.toString() ?: "") }
    }

    private fun add(entry: NetEntry) {
        synchronized(entries) {
            entries.addLast(entry)
            while (entries.size > MAX_ENTRIES || (total > TOTAL_CAP && entries.size > 1)) total -= entries.removeFirst().bytes
        }
        changed()
    }

    private fun account(entry: NetEntry, bytes: Int) {
        synchronized(entries) {
            entry.bytes += bytes
            total += bytes
        }
    }

    /** A retrofit Request: getMethod(), getUrl(), getHeaders() of Header ("name: value"), getBody() a TypedOutput. */
    private fun http(request: Any): Http {
        val headers = (Reflect.call(request, "getHeaders") as? List<*>).orEmpty().mapNotNull { h ->
            val s = h?.toString() ?: return@mapNotNull null
            val i = s.indexOf(": ")
            if (i < 0) s to "" else s.substring(0, i) to s.substring(i + 2)
        }
        val body = Reflect.call(request, "getBody")
        var bytes: ByteArray? = null
        var note: String? = null
        var mime: String? = null
        if (body != null) {
            mime = runCatching { Reflect.call(body, "mimeType") as? String }.getOrNull()
            val r = readOutput(body)
            bytes = r.first
            note = r.second
        } else {
            Reflect.call(request, "getRequestBody")?.let { note = "тело ${it.javaClass.name} (не TypedOutput, не прочитано)" }
        }
        return Http(
            method = Reflect.call(request, "getMethod") as? String ?: "?",
            url = Reflect.call(request, "getUrl") as? String ?: "",
            headers = headers,
            body = bytes,
            mime = mime,
            bodyNote = note,
        )
    }

    /** Writes a TypedOutput into memory, when it is small and not a file or a stream (those may be one-shot). */
    private fun readOutput(body: Any): Pair<ByteArray?, String?> {
        val cls = body.javaClass.name
        val length = (Reflect.call(body, "length") as? Long) ?: -1L
        if (length > REQUEST_CAP) return null to "${Bodies.size(length)}, не сохранено"
        if (cls.contains("File") || cls.contains("Stream")) return null to "$cls, ${Bodies.size(length)}: не читается повторно"
        Reflect.call(body, "getBytes")?.let { if (it is ByteArray) return it to null }
        val out = CappedStream(REQUEST_CAP)
        return runCatching {
            body.javaClass.getMethod("writeTo", OutputStream::class.java).invoke(body, out)
            out.toByteArray() to null
        }.getOrElse { null to "не прочитано: ${(it.cause ?: it).javaClass.simpleName}" }
    }

    private class CappedStream(private val cap: Int) : ByteArrayOutputStream() {
        override fun write(b: Int) {
            if (count + 1 > cap) throw java.io.IOException("cap")
            super.write(b)
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            if (count + len > cap) throw java.io.IOException("cap")
            super.write(b, off, len)
        }
    }

    private class RawFields(val status: Field, val strings: List<Field>, val headers: Field?, val body: Field?)

    @Volatile private var rawFields: RawFields? = null

    /** TTNet's raw response is obfuscated; its fields go by type: url and reason (String), status (int), headers (List), body (TypedInput). */
    private fun fieldsOf(raw: Class<*>): RawFields? {
        rawFields?.let { return it }
        val input = runCatching { Class.forName(TYPED_INPUT, false, raw.classLoader) }.getOrNull() ?: return null
        val fields = raw.declaredFields.filter { !Modifier.isStatic(it.modifiers) }.onEach { it.isAccessible = true }
        val status = fields.firstOrNull { it.type == Integer.TYPE } ?: return null
        return RawFields(
            status = status,
            strings = fields.filter { it.type == String::class.java },
            headers = fields.firstOrNull { it.type == List::class.java },
            body = fields.firstOrNull { it.type == input },
        ).also { rawFields = it }
    }

    private fun readResponse(entry: NetEntry, raw: Any) {
        val f = fieldsOf(raw.javaClass) ?: return
        entry.info = raw.javaClass.declaredFields.firstOrNull { it.type == Any::class.java && !Modifier.isStatic(it.modifiers) }
            ?.apply { isAccessible = true }?.get(raw)
        entry.status = f.status.getInt(raw)
        entry.reason = f.strings.getOrNull(1)?.get(raw) as? String
        val headers = (f.headers?.get(raw) as? List<*>).orEmpty().mapNotNull { h ->
            val s = h?.toString() ?: return@mapNotNull null
            val i = s.indexOf(": ")
            if (i < 0) s to "" else s.substring(0, i) to s.substring(i + 2)
        }
        val url = f.strings.firstOrNull()?.get(raw) as? String ?: entry.url
        val input = f.body?.get(raw)
        var bytes: ByteArray? = null
        var note: String? = null
        var mime: String? = null
        if (input != null && !TestPrefs.bodies && !entry.ours) {
            // Left alone: TikTok reads its answer as it comes, without waiting for a copy.
            mime = Reflect.call(input, "mimeType") as? String
            val length = (Reflect.call(input, "length") as? Long) ?: -1L
            note = (if (length >= 0) "${Bodies.size(length)}: " else "") + "тело не сохраняется, включите «Тела ответов»"
        } else if (input != null) {
            mime = Reflect.call(input, "mimeType") as? String
            val length = (Reflect.call(input, "length") as? Long) ?: -1L
            val media = mime?.let { it.startsWith("image/") || it.startsWith("video/") || it.startsWith("audio/") } == true
            when {
                media -> note = "$mime, ${Bodies.size(length)}: не сохраняется"
                entry.streaming -> {
                    f.body.set(raw, tee(entry, input, url, headers, mime))
                    note = "потоковый ответ: TikTok ещё читает"
                }
                length > RESPONSE_CAP -> note = "${Bodies.size(length)}: больше ${Bodies.size(RESPONSE_CAP.toLong())}, не сохраняется"
                else -> {
                    val stream = input.javaClass.getMethod("in").invoke(input) as? java.io.InputStream
                    if (stream != null) {
                        bytes = stream.use { it.readBytes() }
                        val copy = typedByteArray?.getConstructor(String::class.java, ByteArray::class.java, Array<String>::class.java)
                            ?.newInstance(mime, bytes, emptyArray<String>())
                        if (copy != null) f.body.set(raw, copy)
                        account(entry, bytes.size)
                    }
                }
            }
        }
        entry.response = Http(entry.method, url, headers, bytes, mime, note)
        changed()
    }

    /** String fields of each class of TTNet's record, found once. */
    private val infoFields = java.util.concurrent.ConcurrentHashMap<Class<*>, List<Field>>()

    /**
     * TTNet's record of the call (obfuscated) keeps, among others, JSON
     * strings: the headers it handed to Cronet and Cronet's request log. Only
     * the texts are kept here; NetEntry reads them when the entry is opened.
     */
    private fun infoTexts(info: Any): List<String> {
        val fields = infoFields.getOrPut(info.javaClass) {
            generateSequence(info.javaClass as Class<*>?) { it.superclass?.takeIf { s -> s != Any::class.java } }
                .flatMap { it.declaredFields.asSequence() }
                .filter { !Modifier.isStatic(it.modifiers) && it.type == String::class.java }
                .onEach { it.isAccessible = true }
                .toList()
        }
        return fields.mapNotNull { f -> (f.get(info) as? String)?.takeIf { it.startsWith("{") } }
    }

    /**
     * A @Streaming answer is read by TikTok as it arrives (the feed comes in
     * chunks): it is not read ahead. Its TypedInput is replaced by a proxy with
     * every interface of the original whose in() copies what TikTok reads, up to
     * [RESPONSE_CAP]; the copy is the body once the stream ends or is closed.
     */
    private fun tee(entry: NetEntry, input: Any, url: String, headers: List<Pair<String, String>>, mime: String?): Any {
        val interfaces = generateSequence(input.javaClass as Class<*>?) { it.superclass }.flatMap { it.interfaces.asSequence() }.distinct().toList()
        return java.lang.reflect.Proxy.newProxyInstance(input.javaClass.classLoader, interfaces.toTypedArray()) { _, method, args ->
            val result = try {
                method.invoke(input, *(args ?: emptyArray()))
            } catch (e: java.lang.reflect.InvocationTargetException) {
                throw e.targetException
            }
            if (method.name == "in" && method.parameterTypes.isEmpty() && result is java.io.InputStream) Tee(result) { bytes, cut ->
                account(entry, bytes.size)
                entry.response = Http(entry.method, url, headers, bytes, mime, if (cut) "поток длиннее ${Bodies.size(RESPONSE_CAP.toLong())}, сохранено начало" else null)
                changed()
            } else result
        }
    }

    private class Tee(source: java.io.InputStream, private val done: (ByteArray, Boolean) -> Unit) : java.io.FilterInputStream(source) {
        private val copy = ByteArrayOutputStream()
        private var cut = false
        private var finished = false

        private fun keep(b: ByteArray, off: Int, len: Int) {
            val room = RESPONSE_CAP - copy.size()
            if (len > room) cut = true
            if (room > 0) copy.write(b, off, minOf(len, room))
        }

        private fun finish() {
            if (finished) return
            finished = true
            runCatching { done(copy.toByteArray(), cut) }
        }

        override fun read(): Int {
            val c = super.read()
            if (c < 0) finish() else keep(byteArrayOf(c.toByte()), 0, 1)
            return c
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = super.read(b, off, len)
            if (n < 0) finish() else if (n > 0) keep(b, off, n)
            return n
        }

        override fun close() {
            try {
                super.close()
            } finally {
                finish()
            }
        }
    }
}
