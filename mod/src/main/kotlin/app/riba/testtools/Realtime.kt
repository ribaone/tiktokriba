package app.riba.testtools

import android.os.Handler
import android.os.Looper
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.hook.Hooks
import org.json.JSONObject
import java.lang.ref.WeakReference
import java.nio.ByteBuffer
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Realtime connections: TikTok's Frontier channel (chats, notices, live
 * signals; org.chromium.wschannel.MySelfChannelImpl) and its other Cronet
 * websockets (org.chromium.wschannel.WsClient). Every packet in and out is
 * kept, decoded; own packets go out through the same channel.
 */
object Realtime {
    private const val TAG = "testtools"
    const val MAX = 1000
    private const val CHANNEL = "org.chromium.wschannel.MySelfChannelImpl"
    private const val WS_CLIENT = "org.chromium.wschannel.WsClient"
    private const val MSG = "com.bytedance.common.wschannel.model.WsChannelMsg"
    private const val IM_WS = "com.bytedance.ies.im.core.depend.WsDependImpl"
    private const val IM_WS_API = "com.bytedance.ies.im.core.api.depend.IWsDepend"

    enum class Dir(val arrow: String) { IN("↓"), OUT("↑"), EVENT("•") }

    class Packet(
        val id: Int,
        val time: Long,
        val dir: Dir,
        /** "frontier" or "ws#N". */
        val conn: String,
        val mine: Boolean,
        val channel: Int? = null,
        val service: Int? = null,
        val method: Int? = null,
        val seqId: Long? = null,
        val logId: Long? = null,
        val headers: List<Pair<String, String>> = emptyList(),
        val encoding: String? = null,
        val type: String? = null,
        val payload: ByteArray? = null,
        /** Connection events and raw frames: what there is to say. */
        val note: String? = null,
        /** A raw frame (bytes as sent on the socket), not a channel message. */
        val raw: Boolean = false,
    ) {
        /** Set in the background once read (see PacketDecode). */
        @Volatile var decoded: PacketDecode.Result? = null

        /** The payload with its encoding (gzip) and compression (IM's "__lz4") undone. */
        fun plain(): ByteArray? = payload?.let { p ->
            var b = p
            if (encoding?.contains("gzip", true) == true) b = runCatching { gunzip(b) }.getOrDefault(b)
            if (Lz4.isType(type) && b.isNotEmpty()) b = runCatching { Lz4.decompress(b) }.getOrDefault(b)
            b
        }

        /** Whether the payload was compressed (shown as such). */
        val packed get() = encoding?.contains("gzip", true) == true || Lz4.isType(type)

        val title: String
            get() = when {
                dir == Dir.EVENT -> note.orEmpty().lineSequence().first().take(80)
                raw && service == null -> "кадр ${payload?.size ?: 0} Б"
                else -> "service $service · method $method" + (type?.takeIf { it.isNotEmpty() }?.let { " · $it" } ?: "") + (if (raw) " · кадр" else "")
            }
    }

    private val packets = ArrayDeque<Packet>()
    private val nextId = AtomicInteger(1)
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())
    private var notifyQueued = false
    private val sending = ThreadLocal<Boolean>()
    private val wsNames = java.util.WeakHashMap<Any, String>()
    private var wsCount = 0

    /** The channel TikTok uses, once it has been seen. */
    @Volatile private var channel: WeakReference<Any>? = null
    private var msgClass: Class<*>? = null

    @Volatile var installed = false
        private set

    val ready get() = (imClass != null || channel?.get() != null) && msgClass != null

    @Synchronized
    fun snapshot(): List<Packet> = packets.toList().asReversed()

    @Synchronized
    fun byId(id: Int) = packets.firstOrNull { it.id == id }

    @Synchronized
    fun clear() { packets.clear(); changed() }

    fun listen(l: () -> Unit): () -> Unit { listeners += l; return { listeners -= l } }

    /** The same packet seen twice: as IM's message and as the socket's frame. */
    private fun same(a: Packet, b: Packet) = a.raw != b.raw && a.dir == b.dir && a.service == b.service && a.method == b.method &&
        a.logId != null && a.logId != 0L && a.logId == b.logId && (a.payload?.size ?: 0) == (b.payload?.size ?: 0)

    private fun add(p: Packet) {
        synchronized(this) {
            val recent = packets.takeLast(40)
            // The same event seen by IM and by the channel.
            if (p.dir == Dir.EVENT && recent.any { it.dir == Dir.EVENT && it.note?.substringBefore('\n') == p.note?.substringBefore('\n') && p.time - it.time < 2000 }) return
            val twin = recent.firstOrNull { same(it, p) }
            if (twin != null) {
                // Keep the message (it knows its channel); a frame alone says less.
                if (p.raw) return
                packets.remove(twin)
            }
            packets.addLast(p)
            while (packets.size > MAX) packets.removeFirst()
        }
        changed()
        PacketDecode.later(p, ::changed)
    }

    private fun changed() {
        synchronized(this) { if (notifyQueued) return; notifyQueued = true }
        main.postDelayed({
            synchronized(this) { notifyQueued = false }
            listeners.forEach { runCatching(it).onFailure { t -> Diary.e(TAG, "realtime listener", t) } }
        }, 300)
    }

    private fun capturing() = TestPrefs.capture || sending.get() == true

    fun install(env: Env): Boolean {
        val im = runCatching { installIm(env) }.onFailure { Diary.e(TAG, "realtime im", it) }.getOrDefault(false)
        val frontier = runCatching { installChannel(env) }.onFailure { Diary.e(TAG, "realtime channel", it) }.getOrDefault(false)
        val ws = runCatching { installWs(env) }.onFailure { Diary.e(TAG, "realtime ws", it) }.getOrDefault(false)
        Diary.i(TAG, "realtime: im $im, frontier $frontier, ws $ws")
        installed = im || frontier || ws
        return installed
    }

    /** IM's link to the socket: it sends chat packets and gets every packet of its services (-10000: all). */
    private var imSend: java.lang.reflect.Method? = null
    private var im: Any? = null
    private var imClass: Class<*>? = null

    /** IM's instance: seen in a call, else its static one (read only when needed, not at start). */
    private fun imInstance(): Any? = im ?: imClass?.let { c ->
        c.declaredFields.firstOrNull { java.lang.reflect.Modifier.isStatic(it.modifiers) && it.type == c }
            ?.apply { isAccessible = true }?.get(null)
    }?.also { im = it }

    /** Whether IM's socket is up (its own isWsConnected); null when unknown. */
    fun connected(): Boolean? = runCatching { imInstance()?.let { it.javaClass.getMethod("isWsConnected").invoke(it) as? Boolean } }.getOrNull()

    private fun installIm(env: Env): Boolean {
        val impl = env.findClass(IM_WS) ?: return false
        val api = env.findClass(IM_WS_API) ?: return false
        val msg = env.findClass(MSG) ?: return false
        msgClass = msg
        val sendName = api.declaredMethods.firstOrNull { it.parameterTypes.contentEquals(arrayOf(msg)) }?.name ?: return false
        val send = impl.getDeclaredMethod(sendName, msg)
        imSend = send
        imClass = impl
        var ok = 0
        if (Hooks.before(send) { c ->
                im = c.thisObject ?: im
                if (capturing()) runCatching { add(fromMsg(c.args[0]!!, Dir.OUT, "im")) }
            } != null) ok++
        impl.declaredMethods.filter { it.name != sendName && it.parameterTypes.contentEquals(arrayOf(msg)) }.forEach { m ->
            if (Hooks.before(m) { c -> if (capturing()) runCatching { add(fromMsg(c.args[0]!!, Dir.IN, "im")) } } != null) ok++
        }
        impl.declaredMethods.filter { it.parameterTypes.size == 2 && it.parameterTypes[1] == JSONObject::class.java }.forEach { m ->
            Hooks.before(m) { c -> if (capturing()) add(event("im", connection(c.args[1]))) }
        }
        return ok >= 2
    }

    private fun installChannel(env: Env): Boolean {
        val impl = env.findClass(CHANNEL) ?: return false
        val msg = env.findClass(MSG) ?: return false
        msgClass = msg
        var ok = 0
        fun on(name: String, vararg types: Class<*>, block: (app.riba.hook.HookCall) -> Unit) {
            val m = runCatching { impl.getDeclaredMethod(name, *types) }.getOrNull() ?: return Diary.w(TAG, "realtime: no $name")
            if (Hooks.before(m) { c ->
                    channel = WeakReference(c.thisObject)
                    if (capturing()) runCatching { block(c) }.onFailure { Diary.e(TAG, "realtime $name", it) }
                } != null) ok++
        }
        on("sendMessage", msg) { add(fromMsg(it.args[0]!!, Dir.OUT)) }
        on("onMessage", msg) { add(fromMsg(it.args[0]!!, Dir.IN)) }
        on("sendMessage", ByteArray::class.java) { add(rawFrame(it.args[0] as ByteArray, Dir.OUT, "frontier")) }
        on("onMessage", ByteArray::class.java) { add(rawFrame(it.args[0] as ByteArray, Dir.IN, "frontier")) }
        on("onConnection", JSONObject::class.java) { add(event("frontier", connection(it.args[0]))) }
        on("openConnection", Map::class.java, List::class.java) { add(event("frontier", "открывается · " + hosts(it.args[1]) + "\n${it.args[1]}\n${it.args[0]}")) }
        runCatching { impl.declaredMethods.first { it.name == "init" } }.getOrNull()?.let { m ->
            Hooks.after(m) { c -> channel = WeakReference(c.thisObject) }
        }
        return ok > 0
    }

    private fun installWs(env: Env): Boolean {
        val ws = env.findClass(WS_CLIENT) ?: return false
        var ok = 0
        ws.declaredMethods.firstOrNull { it.name == "sendMessage" && it.parameterTypes.firstOrNull() == ByteArray::class.java }?.let { m ->
            if (Hooks.before(m) { c ->
                    if (capturing()) add(rawFrame(c.args[0] as ByteArray, Dir.OUT, wsName(c.thisObject ?: return@before), wsType(c.args.getOrNull(1))))
                } != null) ok++
        }
        ws.declaredMethods.filter { it.name == "openConnection" }.forEach { m ->
            Hooks.before(m) { c -> if (capturing()) add(event(wsName(c.thisObject ?: return@before), "открывается: " + c.args.take(3).joinToString("\n"))) }
        }
        // Incoming: the client's Cronet callback, an inner class held in a field.
        val callback = runCatching { ws.getDeclaredField("mCallback").type }.getOrNull()
            ?: ws.declaredFields.map { it.type }.firstOrNull { it.name.startsWith("$WS_CLIENT$") }
        val owner = callback?.declaredFields?.firstOrNull { it.type == ws }?.apply { isAccessible = true }
        if (callback != null) {
            fun name(c: app.riba.hook.HookCall) = owner?.get(c.thisObject)?.let(::wsName) ?: "ws"
            callback.declaredMethods.filter { it.name == "onMessageReceived" }.forEach { m ->
                if (Hooks.before(m) { c ->
                        if (!capturing()) return@before
                        val buf = c.args.firstOrNull { it is ByteBuffer } as? ByteBuffer ?: return@before
                        val copy = buf.duplicate()
                        val bytes = ByteArray(copy.remaining()).also { copy.get(it) }
                        add(rawFrame(bytes, Dir.IN, name(c), wsType(c.args.lastOrNull())))
                    } != null) ok++
            }
            callback.declaredMethods.filter { it.name == "onConnectionStateChanged" || it.name == "onConnectionError" }.forEach { m ->
                Hooks.before(m) { c ->
                    if (capturing()) add(event(name(c), (if (m.name == "onConnectionError") "ошибка: " else "состояние: ") +
                        c.args.drop(1).joinToString(" · ")))
                }
            }
        }
        return ok > 0
    }

    private fun wsName(client: Any): String = synchronized(wsNames) { wsNames.getOrPut(client) { "ws#${++wsCount}" } }

    private fun wsType(v: Any?) = when (v) { 1 -> "текст"; 2 -> "binary"; else -> null }

    /** Frontier's connection state (its ConnectionState numbers), said plainly, the JSON below. */
    private fun connection(o: Any?): String {
        val j = o as? JSONObject ?: return "соединение: $o"
        val state = when (j.optInt("state", -1)) {
            0 -> "состояние неизвестно"
            1 -> "подключается"
            2 -> "не подключилось"
            3 -> "закрыто"
            4 -> "подключено"
            else -> "соединение"
        }
        val host = j.optString("url").substringAfter("://").substringBefore('/').takeIf { it.isNotEmpty() }
        return listOfNotNull(state, host).joinToString(" · ") + "\n" + j.toString(2)
    }

    private fun hosts(urls: Any?) = (urls as? List<*>).orEmpty().joinToString(", ") { it.toString().substringAfter("://").substringBefore('/') }

    private fun event(conn: String, note: String) = Packet(nextId.getAndIncrement(), System.currentTimeMillis(), Dir.EVENT, conn, sending.get() == true, note = note)

    private fun rawFrame(bytes: ByteArray, dir: Dir, conn: String, type: String? = null): Packet {
        // Frontier's socket frames are its Frame protobuf: read the envelope out of them.
        val f = if (conn == "frontier") runCatching { Proto.editable(bytes) }.getOrNull() else null
        if (f != null && f.has("3") && f.has("4")) {
            val headers = f.optJSONArray("5")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }
                ?: listOfNotNull(f.optJSONObject("5"))
            return Packet(
                nextId.getAndIncrement(), System.currentTimeMillis(), dir, conn, sending.get() == true,
                seqId = f.optLong("1"), logId = f.optLong("2"), service = f.optInt("3"), method = f.optInt("4"),
                headers = headers.map { it.optString("1") to it.optString("2") },
                encoding = f.optString("6").takeIf { it.isNotEmpty() }, type = f.optString("7").takeIf { it.isNotEmpty() },
                payload = (f.opt("8") as? String)?.let(::bytesOf) ?: ByteArray(0), raw = true,
            )
        }
        return Packet(nextId.getAndIncrement(), System.currentTimeMillis(), dir, conn, sending.get() == true, type = type, payload = bytes.copyOf(), raw = true)
    }

    /** A string of an [Proto.editable] tree back to bytes. */
    private fun bytesOf(s: String): ByteArray = if (s.startsWith("hex:")) s.substring(4).chunked(2).map { it.toInt(16).toByte() }.toByteArray() else s.toByteArray()

    private fun field(o: Any, name: String): Any? {
        var c: Class<*>? = o.javaClass
        while (c != null) {
            val f = runCatching { c.getDeclaredField(name) }.getOrNull()
            if (f != null) return runCatching { f.isAccessible = true; f.get(o) }.getOrNull()
            c = c.superclass
        }
        return null
    }

    private fun fromMsg(m: Any, dir: Dir, conn: String = "frontier"): Packet {
        val headers = (field(m, "msgHeaders") as? List<*>).orEmpty().mapNotNull { h ->
            h ?: return@mapNotNull null
            (field(h, "key") as? String ?: return@mapNotNull null) to (field(h, "value") as? String).orEmpty()
        }
        return Packet(
            nextId.getAndIncrement(), System.currentTimeMillis(), dir, conn, sending.get() == true,
            channel = field(m, "channelId") as? Int,
            service = field(m, "service") as? Int,
            method = field(m, "method") as? Int,
            seqId = field(m, "seqId") as? Long,
            logId = field(m, "logId") as? Long,
            headers = headers,
            encoding = field(m, "payloadEncoding") as? String,
            type = field(m, "payloadType") as? String,
            payload = (field(m, "payload") as? ByteArray)?.copyOf(),
        )
    }

    /** A packet to send: a channel message, as the app builds them. */
    class Draft(
        var channel: Int = 0,
        var service: Int = 0,
        var method: Int = 0,
        var logId: Long = 0,
        val headers: MutableList<Pair<String, String>> = mutableListOf(),
        var encoding: String = "",
        var type: String = "pb",
        /** Payload before [encoding] and [type] (gzip and "__lz4" are applied when sent). */
        var payload: ByteArray = ByteArray(0),
    ) {
        companion object {
            fun of(p: Packet) = Draft(
                p.channel ?: 0, p.service ?: 0, p.method ?: 0, p.logId ?: 0, p.headers.toMutableList(),
                p.encoding.orEmpty(), p.type ?: "pb", p.plain() ?: ByteArray(0),
            )
        }
    }

    /** Sends [d] through TikTok's Frontier channel; returns an error, or null when the channel took it. */
    fun send(d: Draft): String? {
        val imObj = runCatching { imInstance() }.getOrNull()
        val ch = channel?.get()
        if (imObj == null && ch == null) return "Канал ещё не виден: зайдите во входящие."
        val cls = msgClass ?: return "Нет класса сообщения"
        return runCatching {
            val msg = cls.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
            fun set(name: String, v: Any?) = cls.getDeclaredField(name).apply { isAccessible = true }.set(msg, v)
            val headerCls = Class.forName("$MSG\$MsgHeader", false, cls.classLoader)
            val headers = d.headers.filter { it.first.isNotBlank() }.map { (k, v) ->
                val h = headerCls.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
                headerCls.getDeclaredField("key").apply { isAccessible = true }.set(h, k)
                headerCls.getDeclaredField("value").apply { isAccessible = true }.set(h, v)
                h
            }
            set("channelId", d.channel)
            set("service", d.service)
            set("method", d.method)
            set("seqId", System.currentTimeMillis())
            set("logId", d.logId)
            set("msgHeaders", ArrayList(headers))
            set("payloadEncoding", d.encoding)
            set("payloadType", d.type)
            var body = d.payload
            if (Lz4.isType(d.type)) body = Lz4.compress(body)
            if (d.encoding.contains("gzip", true)) body = gzip(body)
            set("payload", body)
            sending.set(true)
            val ok = try {
                if (imObj != null) { imSend!!.invoke(imObj, msg); true }
                else ch!!.javaClass.getDeclaredMethod("sendMessage", cls).invoke(ch, msg) as? Boolean
            } finally { sending.remove() }
            Diary.i(TAG, "realtime: sent service ${d.service} method ${d.method}, ${d.payload.size} B, accepted $ok")
            if (ok == false) "Канал не принял пакет (не подключён?)" else null
        }.getOrElse { (it as? java.lang.reflect.InvocationTargetException)?.targetException?.toString() ?: it.toString() }
    }

    fun gunzip(b: ByteArray) = GZIPInputStream(b.inputStream()).use { it.readBytes() }
    fun gzip(b: ByteArray): ByteArray = java.io.ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(b) } }.toByteArray()
}
