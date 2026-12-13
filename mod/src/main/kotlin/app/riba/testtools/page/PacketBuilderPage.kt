package app.riba.testtools.page

import android.app.AlertDialog
import android.view.View
import android.widget.LinearLayout
import app.riba.testtools.Bodies
import app.riba.testtools.Proto
import app.riba.testtools.Realtime
import app.riba.ui.Page
import app.riba.ui.RibaScreen
import app.riba.ui.Strings
import org.json.JSONObject

/**
 * A Frontier packet to send: envelope fields, headers, and the payload edited
 * as a protobuf tree (encoded back exactly), JSON, text or hex.
 */
class PacketBuilderPage(private val d: Realtime.Draft) : Page() {
    private enum class Mode(val label: String) { PROTO("Protobuf"), JSON("JSON"), TEXT("Текст"), HEX("Hex") }

    private var mode: Mode
    private var tree: Any? = null
    private var text = ""
    private val state = JsonTree.State()
    private var result: String? = null

    init {
        val asText = Bodies.textOrNull(d.payload)
        val json = asText?.let(Bodies::parseJson)
        val proto = if (json == null && d.payload.isNotEmpty()) Proto.editable(d.payload)?.takeIf { it.length() > 0 } else null
        mode = when {
            json != null -> Mode.JSON.also { tree = json }
            proto != null -> Mode.PROTO.also { tree = proto }
            d.payload.isEmpty() -> Mode.PROTO.also { tree = JSONObject() }
            asText != null -> Mode.TEXT.also { text = asText }
            else -> Mode.HEX.also { text = hex(d.payload) }
        }
    }

    override fun title(strings: Strings) = "Пакет"

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    private fun payload(): ByteArray = when (mode) {
        Mode.PROTO -> Proto.encode(tree as? JSONObject ?: JSONObject())
        Mode.JSON -> (tree?.toString() ?: text).toByteArray()
        Mode.TEXT -> text.toByteArray()
        Mode.HEX -> text.filter { !it.isWhitespace() }.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    }

    /** Switches the payload editor, carrying the bytes over. */
    private fun switch(to: Mode) {
        val bytes = runCatching { payload() }.getOrElse { return }
        when (to) {
            Mode.PROTO -> tree = Proto.editable(bytes) ?: return
            Mode.JSON -> tree = Bodies.textOrNull(bytes)?.let(Bodies::parseJson) ?: return
            Mode.TEXT -> text = Bodies.textOrNull(bytes) ?: return
            Mode.HEX -> text = hex(bytes)
        }
        mode = to
    }

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val root = kit.vertical()
        fun num(label: String, v: String, set: (String) -> Unit) {
            root.addView(TestUi.caption(kit, label))
            root.addView(TestUi.input(kit, v, label, wrap = true, changed = set).apply { layoutParams = kit.fullWidth(kit.dp(4)) })
        }
        if (!Realtime.ready) root.addView(kit.note("Канал ещё не виден: откройте входящие или чат."))
        num("service", "${d.service}") { d.service = it.toIntOrNull() ?: 0 }
        num("method", "${d.method}") { d.method = it.toIntOrNull() ?: 0 }
        num("channel", "${d.channel}") { d.channel = it.toIntOrNull() ?: 0 }
        num("logId", "${d.logId}") { d.logId = it.toLongOrNull() ?: 0 }
        num("payload type (__lz4 — сожмётся при отправке)", d.type) { d.type = it }
        num("encoding (gzip — сожмётся при отправке)", d.encoding) { d.encoding = it }
        root.addView(TestUi.caption(kit, "Заголовки"))
        root.addView(TestUi.pairEditor(kit, d.headers, "ключ", "значение"))

        root.addView(TestUi.caption(kit, "Payload"))
        root.addView(kit.segments(Mode.entries.map { it to it.label }, mode) {
            switch(it)
            if (mode != it) TestUi.toast(screen.activity, "Не переводится в ${it.label}")
            screen.refresh()
        }.apply { layoutParams = kit.fullWidth(kit.dp(6)) })
        when (mode) {
            Mode.PROTO, Mode.JSON -> {
                val t = tree ?: JSONObject().also { tree = it }
                root.addView(JsonTree.view(kit, t, state) {})
                if (mode == Mode.PROTO) root.addView(kit.note("Ключи — номера полей. Байты — hex:…, fixed — f32:/f64:."))
            }
            else -> root.addView(TestUi.input(kit, text, if (mode == Mode.HEX) "0a 03 …" else "текст", multi = true) { text = it }
                .apply { layoutParams = kit.fullWidth(kit.dp(6)) })
        }

        root.addView(TestUi.buttons(kit,
            "Отправить" to { confirm(screen) },
            "Hex" to { TestUi.copy(screen.activity, "hex", runCatching { hex(payload()) }.getOrDefault("")) },
            perRow = 2,
        ))
        result?.let { root.addView(kit.note(it)) }
        return root
    }

    private fun confirm(screen: RibaScreen) {
        val bytes = runCatching { payload() }.getOrElse { result = "Payload не собрался: ${it.message}"; screen.refresh(); return }
        AlertDialog.Builder(screen.activity)
            .setTitle("Отправить пакет?")
            .setMessage("service ${d.service}, method ${d.method}, ${bytes.size} Б — уйдёт с вашего аккаунта.")
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Отправить") { _, _ ->
                d.payload = bytes
                Thread {
                    val error = Realtime.send(d)
                    screen.activity.runOnUiThread {
                        result = error ?: "Отправлен: смотрите ↑ в «Реалтайм»."
                        if (screen.isTop(this)) screen.refresh()
                    }
                }.start()
            }
            .show()
    }
}
