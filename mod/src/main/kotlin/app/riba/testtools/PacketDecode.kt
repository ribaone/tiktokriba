package app.riba.testtools

import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

/** What a realtime packet is: its model, its fields by name, and one line saying what it does. */
object PacketDecode {
    class Result(
        val model: Protos.Model?,
        val alternatives: List<Protos.Model>,
        /** The payload read with names (or its JSON), JSON inside strings unfolded. */
        val tree: Any?,
        val summary: String,
        val format: String,
    )

    private val worker = Executors.newSingleThreadExecutor { Thread(it, "riba-decode").apply { isDaemon = true } }
    /** Model picked by hand for a kind of packet (direction, service, method). */
    private val chosen = HashMap<String, String>()

    private fun key(p: Realtime.Packet) = "${p.dir}/${p.conn}/${p.service}/${p.method}"

    fun later(p: Realtime.Packet, done: () -> Unit) {
        worker.execute { runCatching { p.decoded = of(p) }; done() }
    }

    fun choose(p: Realtime.Packet, model: String) {
        synchronized(chosen) { chosen[key(p)] = model }
        p.decoded = of(p, model)
    }

    fun of(p: Realtime.Packet, force: String? = null): Result {
        if (p.dir == Realtime.Dir.EVENT) return Result(null, emptyList(), null, p.note.orEmpty().lineSequence().first().take(90), "")
        val bytes = p.plain() ?: ByteArray(0)
        if (bytes.isEmpty()) {
            val ack = p.headers.any { it.first == "is_ack" && it.second == "1" }
            return Result(null, emptyList(), null, if (ack) "подтверждение (ack)" else "пусто", "")
        }
        val text = Bodies.textOrNull(bytes)
        val json = text?.let(Bodies::parseJson)
        if (json != null) {
            val tree = unfold(json)
            return Result(null, emptyList(), tree, jsonSummary(tree), "JSON")
        }
        val wanted = force ?: synchronized(chosen) { chosen[key(p)] }
        val matches = Protos.match(bytes)
        val model = wanted?.let { Protos.all()[it] } ?: matches.firstOrNull()?.first
        if (model != null) {
            val tree = unfold(Protos.named(bytes, model))
            return Result(model, matches.map { it.first }.filter { it !== model }, tree, protoSummary(p, model, tree), "protobuf")
        }
        Proto.tree(bytes)?.let { return Result(null, emptyList(), unfold(it), "protobuf, модель не найдена", "protobuf") }
        if (text != null) return Result(null, emptyList(), text, text.take(90), "текст")
        return Result(null, emptyList(), null, "${bytes.size} Б двоичных", "байты")
    }

    private val SUMMARY_KEYS = listOf("biz_type", "sub_type", "type", "event", "method", "cmd", "action", "msg_type", "message_type")

    private fun jsonSummary(o: Any?): String {
        val obj = o as? JSONObject ?: return (o as? JSONArray)?.let { "массив из ${it.length()}" } ?: "JSON"
        val parts = SUMMARY_KEYS.mapNotNull { k -> obj.opt(k)?.takeIf { it is String || it is Number }?.toString() }
        return parts.ifEmpty { obj.keys().asSequence().take(4).toList() }.joinToString(" · ")
    }

    private fun protoSummary(p: Realtime.Packet, m: Protos.Model, tree: Any?): String {
        val o = tree as? JSONObject ?: return m.short
        val parts = mutableListOf(m.short)
        // The server's own words for it: X-Method (and the service, X-PSM).
        p.headers.firstOrNull { it.first.equals("X-Method", true) }?.second?.let { parts += it }
        o.opt("cmd")?.let { parts += it.toString().substringBefore(" (") }
        // IM bodies hold one filled branch (new_message_notify, send_message_body…): that is what the packet is.
        (o.opt("body") as? JSONObject)?.keys()?.asSequence()?.firstOrNull()?.let { parts += it }
        if (parts.size == 1) parts += o.keys().asSequence().take(3).toList()
        p.headers.firstOrNull { it.first.equals("X-PSM", true) }?.second?.let { parts += it.substringAfterLast('.') }
        return parts.joinToString(" · ")
    }

    /** JSON kept in string values, as the tree it is. */
    fun unfold(v: Any?): Any? = when (v) {
        is JSONObject -> JSONObject().also { o -> v.keys().forEach { k -> o.put(k, unfold(v.get(k))) } }
        is JSONArray -> JSONArray().also { a -> for (i in 0 until v.length()) a.put(unfold(v.get(i))) }
        is String -> if (v.length > 1 && (v[0] == '{' || v[0] == '[')) Bodies.parseJson(v)?.let(::unfold) ?: v else v
        else -> v
    }
}
