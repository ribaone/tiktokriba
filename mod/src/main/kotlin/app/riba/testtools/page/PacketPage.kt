package app.riba.testtools.page

import android.view.View
import app.riba.testtools.Bodies
import app.riba.testtools.Lz4
import app.riba.testtools.PacketDecode
import app.riba.testtools.Proto
import app.riba.testtools.Realtime
import app.riba.ui.Page
import app.riba.ui.RibaScreen
import app.riba.ui.Strings
import app.riba.ui.Tux
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One realtime packet: its envelope, headers and payload as a tree. */
class PacketPage(private val id: Int) : Page() {
    private val state = JsonTree.State()
    private var raw = false

    override fun title(strings: Strings) = "Пакет #$id"

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val root = kit.vertical()
        val k = Realtime.byId(id) ?: return root.apply { addView(kit.note("Пакета уже нет (хранятся последние ${Realtime.MAX}).")) }
        val d = k.decoded ?: PacketDecode.of(k).also { k.decoded = it }
        val plain = k.plain()
        // What it is.
        root.addView(TestUi.caption(kit, "${k.dir.arrow} ${k.conn}${if (k.mine) " · мой" else ""} · " +
            SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date(k.time))))
        root.addView(kit.text(d.summary, Tux.Font.BODY_SEMIBOLD).apply { setPadding(kit.dp(16), 0, kit.dp(16), kit.dp(4)) })
        d.model?.let { m ->
            root.addView(kit.note("Модель: ${m.short}" + (if (m.name.substringAfterLast('.') != m.short) " (${m.name})" else "") + if (d.alternatives.isNotEmpty()) " · ещё ${d.alternatives.size} подходят" else ""))
        }
        // The payload, by name.
        if (plain != null && plain.isNotEmpty()) {
            val packed = if (k.packed && k.payload != null && k.payload.size != plain.size) " (сжато ${Bodies.size(k.payload.size.toLong())}${if (Lz4.isType(k.type)) ", lz4" else ""})" else ""
            root.addView(TestUi.caption(kit, "Данные · ${d.format} · ${Bodies.size(plain.size.toLong())}$packed"))
            val tree = if (raw) Proto.tree(plain) ?: Bodies.textOrNull(plain) else d.tree
            when (tree) {
                is org.json.JSONObject, is org.json.JSONArray -> root.addView(JsonTree.view(kit, tree, state))
                null -> root.addView(TestUi.code(kit, hex(plain)))
                else -> root.addView(TestUi.code(kit, tree.toString()))
            }
        }
        k.note?.takeIf { k.dir == Realtime.Dir.EVENT || plain == null }?.let { root.addView(TestUi.code(kit, it)) }
        root.addView(TestUi.buttons(kit, *buildList {
            add("Изменить" to { screen.push(PacketBuilderPage(Realtime.Draft.of(k))) })
            if (d.model != null || d.alternatives.isNotEmpty()) add("Модель…" to { pickModel(screen, k, d) })
            if (d.format == "protobuf") add((if (raw) "По именам" else "Номера полей") to { raw = !raw; screen.refresh() })
            add("Hex" to { TestUi.copy(screen.activity, "hex", plain?.let(::hex).orEmpty()) })
        }.toTypedArray(), perRow = 2))
        // The envelope.
        root.addView(TestUi.caption(kit, "Конверт"))
        root.addView(TestUi.pairs(kit, buildList {
            k.service?.let { add("service" to "$it") }
            k.method?.let { add("method" to "$it") }
            k.channel?.let { add("channel" to "$it") }
            k.type?.takeIf { it.isNotEmpty() }?.let { add("payload type" to it) }
            k.encoding?.takeIf { it.isNotEmpty() }?.let { add("encoding" to it) }
            k.seqId?.let { add("seqId" to "$it") }
            k.logId?.let { add("logId" to "$it") }
            add("время" to SimpleDateFormat("dd.MM HH:mm:ss.SSS", Locale.US).format(Date(k.time)))
            if (k.raw) add("вид" to "кадр сокета")
        }))
        if (k.headers.isNotEmpty()) {
            root.addView(TestUi.caption(kit, "Заголовки (${k.headers.size})"))
            root.addView(TestUi.pairs(kit, k.headers))
        }
        return root
    }

    /** The models this payload fits, to read it as another one; remembered for packets of its kind. */
    private fun pickModel(screen: RibaScreen, k: Realtime.Packet, d: PacketDecode.Result) {
        val options = listOfNotNull(d.model) + d.alternatives
        if (options.size < 2) { TestUi.toast(screen.activity, "Других моделей не подходит"); return }
        android.app.AlertDialog.Builder(screen.activity)
            .setTitle("Читать как")
            .setItems(options.map { it.short + "\n" + it.name }.toTypedArray()) { _, i ->
                PacketDecode.choose(k, options[i].name)
                screen.refresh()
            }
            .show()
    }

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
}
