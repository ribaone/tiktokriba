package app.riba.testtools.page

import android.view.View
import android.widget.LinearLayout
import app.riba.testtools.Apis
import app.riba.testtools.Bodies
import app.riba.testtools.Draft
import app.riba.testtools.NetEntry
import app.riba.testtools.NetLog
import app.riba.testtools.NetSend
import app.riba.testtools.Proto
import app.riba.ui.Glyph
import app.riba.ui.Page
import app.riba.ui.Palette
import app.riba.ui.RibaScreen
import app.riba.ui.Strings
import app.riba.ui.Tux
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/**
 * One declared API, and a form to call it: a field per parameter, labelled
 * with its role (path, query, form field, header, body) and type, filled from
 * the last call the monitor saw and remembered between visits. The body, when
 * it is an object, is edited in its tree; the answer is shown as a tree.
 */
class ApiPage(private val api: Apis.Api) : Page() {
    private val params = api.params.filter { it.kind != "continuation" }
    private val values: MutableMap<String, String> = remembered.getOrPut("${api.owner}#${api.method}") { HashMap() }
    private val extra = mutableListOf<Pair<String, String>>()
    private var host = Apis.preferredHost()
    private var commonParams = true
    private var body: Any? = null
    private val bodyState = JsonTree.State()
    private val answerState = JsonTree.State()
    private var result: (LinearLayout) -> Unit = {}
    private var filledFrom: Int? = null
    private var details = false

    /** The path's last meaningful parts (names in the code are obfuscated). */
    override fun title(strings: Strings) = api.path.trim('/').split('/')
        .filter { it.isNotEmpty() && !it.startsWith("{") && !Regex("v\\d+").matches(it) }
        .takeLast(2).joinToString("/").ifEmpty { "${api.shortOwner}.${api.method}" }

    private fun id(p: Apis.Param, i: Int) = "${p.kind}:${p.name ?: "#$i"}"

    private val calls get() = if (api.absolute) emptyList() else NetLog.snapshot().filter { api.matches(it.path) }

    /** Fills the fields from a call TikTok made (its request as the code built it). */
    private fun fill(e: NetEntry) {
        val http = e.app ?: e.wire ?: return
        val uri = android.net.Uri.parse(http.url)
        if (uri.host != null) host = "${uri.scheme}://${uri.host}"
        val names = Regex("\\{([^}]+)\\}").findAll(api.path).map { it.groupValues[1] }.toList()
        val pattern = Regex("^/?" + api.path.trimStart('/').split(Regex("\\{[^}]+\\}")).joinToString("([^/]+)") { Regex.escape(it) } + "/?$")
        val pathValues = pattern.find(uri.path.orEmpty())?.groupValues?.drop(1).orEmpty()
        val query = Bodies.query(http.url).toMap()
        val text = http.body?.let { Bodies.textOrNull(it) }
        val form = if (http.mime?.startsWith(Bodies.FORM) == true && text != null) Bodies.form(text).toMap() else emptyMap()
        params.forEachIndexed { i, p ->
            val v = when (p.kind) {
                "path" -> names.indexOf(p.name).takeIf { it >= 0 }?.let { pathValues.getOrNull(it) }
                    ?.let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }
                "query" -> query[p.name]
                "field" -> form[p.name]
                "header" -> http.header(p.name ?: "")
                "body" -> text
                else -> null
            }
            if (v != null) values[id(p, i)] = v
        }
        body = null
        bodyState.changed.clear()
        filledFrom = e.id
    }

    /** The body parameter's tree: from its value, else a skeleton of its model. */
    private fun bodyTree(): Any? {
        body?.let { return it }
        val i = params.indexOfFirst { it.kind == "body" }
        if (i < 0) return null
        val p = params[i]
        body = values[id(p, i)]?.let(Bodies::parseJson) ?: skeleton(p.type, 0)
        return body
    }

    private fun skeleton(type: String, depth: Int): Any {
        val fields = Apis.model(type) ?: return JSONObject()
        val o = JSONObject()
        for (f in fields) o.put(f.json, when {
            f.type.startsWith("List") || f.type.endsWith("[]") -> JSONArray()
            f.type == "String" -> ""
            f.type in NUMBERS -> 0
            f.type == "boolean" || f.type == "Boolean" -> false
            f.nested != null && depth < 2 -> skeleton(f.nested, depth + 1)
            else -> JSONObject.NULL
        })
        return o
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    private fun draft(): Draft {
        var path = api.path
        val query = mutableListOf<Pair<String, String>>()
        val form = mutableListOf<Pair<String, String>>()
        val headers = api.headers.map { it.substringBefore(':').trim() to it.substringAfter(':', "").trim() }.toMutableList()
        var json: String? = null
        params.forEachIndexed { i, p ->
            val v = values[id(p, i)].orEmpty()
            when (p.kind) {
                "path" -> path = path.replace("{${p.name}}", enc(v))
                "query" -> if (v.isNotEmpty() && p.name != null) query += p.name to v
                "field" -> if (v.isNotEmpty() && p.name != null) form += p.name to v
                "header" -> if (v.isNotEmpty() && p.name != null) headers += p.name to v
                "url" -> if (v.isNotEmpty()) path = v
                "body" -> json = bodyTree()?.toString() ?: v
            }
        }
        query += extra.filter { it.first.isNotBlank() }
        val base = if (path.startsWith("http")) path else host.trimEnd('/') + "/" + path.trimStart('/')
        val url = if (query.isEmpty()) base else base + (if ('?' in base) "&" else "?") + query.joinToString("&") { "${enc(it.first)}=${enc(it.second)}" }
        return Draft(
            method = if (api.verb == "GET") "GET" else "POST",
            url = url,
            headers = headers,
            body = json ?: form.joinToString("&") { "${enc(it.first)}=${enc(it.second)}" },
            mime = if (json != null) Bodies.JSON else Bodies.FORM,
            commonParams = commonParams,
        )
    }

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val root = kit.vertical()
        val seen = calls
        if (filledFrom == null && values.isEmpty()) seen.firstOrNull()?.let(::fill)

        root.addView(TestUi.caption(kit, api.verb + (api.encoding?.let { " · $it" } ?: "")))
        root.addView(TestUi.code(kit, api.path.ifEmpty { "(адрес передаётся параметром @Url)" }))
        if (details) root.addView(TestUi.pairs(kit, buildList {
            add("интерфейс" to api.owner)
            add("метод" to api.method)
            add("возвращает" to api.returns)
            api.model?.let { add("модель ответа" to it) }
            api.headers.forEach { add("@Headers" to it) }
        }))

        // The call form.
        root.addView(TestUi.caption(kit, "Вызов" + (filledFrom?.let { " · значения из вызова #$it" } ?: "")))
        if (api.verb != "GET" && api.verb != "POST") {
            root.addView(kit.note("${api.verb} уйдёт как POST.").apply { setTextColor(Palette.PINK) })
        }
        if (!api.absolute) {
            root.addView(label(kit, "хост", p.textSecondary))
            root.addView(TestUi.input(kit, host, "https://хост", wrap = true) { host = it }.apply { layoutParams = kit.fullWidth(kit.dp(2)) })
        }
        params.forEachIndexed { i, prm ->
            if (prm.kind == "body") return@forEachIndexed
            root.addView(label(kit, "${prm.name ?: "#$i"} · ${Apis.KINDS[prm.kind] ?: prm.kind} · ${prm.type.substringAfterLast('.')}",
                if (prm.kind == "path") p.accent else p.textSecondary))
            if (prm.kind in FORMLESS) {
                root.addView(kit.note("Такой параметр формой не задаётся; для него — «В билдер»."))
            } else {
                root.addView(TestUi.input(kit, values[id(prm, i)].orEmpty(), prm.type.substringAfterLast('.'), wrap = true) { values[id(prm, i)] = it }
                    .apply { layoutParams = kit.fullWidth(kit.dp(2)) })
            }
        }
        val bodyIndex = params.indexOfFirst { it.kind == "body" }
        if (bodyIndex >= 0) {
            val b = params[bodyIndex]
            root.addView(TestUi.caption(kit, "Тело · ${b.type.substringAfterLast('.')}"))
            val tree = bodyTree()
            if (tree != null) {
                root.addView(JsonTree.view(kit, tree, bodyState) { values[id(b, bodyIndex)] = tree.toString() })
            } else {
                root.addView(kit.note("Тело не JSON: задайте его в билдере."))
            }
        }
        root.addView(TestUi.caption(kit, "Ещё query"))
        root.addView(TestUi.pairEditor(kit, extra, "имя", "значение"))
        if (api.verb == "GET") root.addView(kit.toggle(
            "Common-параметры TikTok", "device_id, iid, ts… от интерсепторов", null, commonParams,
        ) { commonParams = it }.apply { layoutParams = kit.fullWidth(kit.dp(8)) })

        root.addView(TestUi.buttons(kit,
            "Отправить" to { send(screen) },
            "В билдер" to { screen.push(BuilderPage(draft())) },
            "curl" to { draft().let { TestUi.copy(screen.activity, "curl", Bodies.curl(it.method, it.url, it.headers, it.bodyBytes())) } },
            (if (seen.isEmpty()) "Очистить" else "Из вызова") to {
                if (seen.isEmpty()) values.clear() else fill(seen.first())
                body = null
                screen.refresh()
            },
            "Путь" to { TestUi.copy(screen.activity, "путь", api.path) },
            (if (details) "Скрыть детали" else "Детали") to { details = !details; screen.refresh() },
        ))
        val out = kit.vertical()
        root.addView(out)
        result(out)

        val rows = mutableListOf<View>()
        api.model?.let { m -> rows += kit.row("Структура ответа", m.substringAfterLast('.'), Glyph.document(p.text)) { screen.push(ModelPage(m)) } }
        if (bodyIndex >= 0) params[bodyIndex].let { b ->
            rows += kit.row("Структура тела", b.type.substringAfterLast('.'), Glyph.document(p.text)) { screen.push(ModelPage(b.type)) }
        }
        if (rows.isNotEmpty()) root.addView(kit.group("Модели", *rows.toTypedArray()))

        if (seen.isNotEmpty()) {
            root.addView(kit.group("В мониторе (${seen.size})", *seen.take(8).map { e ->
                kit.row("${e.method} ${if (e.status > 0) e.status else "…"} · ${e.millis} мс", e.url.substringAfter('?', "").take(80), Glyph.clock(p.text)) {
                    screen.push(EntryPage(e.id))
                }
            }.toTypedArray()))
        } else if (!api.absolute) {
            root.addView(kit.note("Вызовов ещё не было: откройте это место в TikTok — поля заполнятся."))
        }
        return root
    }

    private fun label(kit: app.riba.ui.Kit, text: String, color: Int) =
        kit.text(text, Tux.Font.SMALL, color).apply { setPadding(kit.dp(16), kit.dp(8), kit.dp(16), 0) }

    private fun send(screen: RibaScreen) {
        val d = draft()
        result = { it.addView(screen.kit.note("Отправляю ${d.method} ${d.url.take(160)}…")) }
        screen.refresh()
        NetSend.send(d) { r ->
            result = { out ->
                val kit = screen.kit
                val e = r.entry
                if (e == null) {
                    out.addView(kit.note("Не отправлено: ${r.error}"))
                } else {
                    out.addView(TestUi.caption(kit, "Ответ: ${if (e.status > 0) "HTTP ${e.status}" else "нет"} · ${e.millis} мс · ${e.response?.body?.size?.let { Bodies.size(it.toLong()) } ?: "без тела"}"))
                    r.error?.let { out.addView(kit.note(it)) }
                    val bytes = e.response?.body
                    val tree = Proto.treeOf(bytes, e.response?.mime)
                    when {
                        tree != null -> out.addView(JsonTree.view(kit, tree, answerState))
                        bytes != null -> out.addView(TestUi.code(kit, Bodies.pretty(bytes, e.response?.mime).take(20_000)))
                    }
                    out.addView(TestUi.buttons(kit,
                        "В мониторе" to { screen.push(EntryPage(e.id)) },
                        "Изменить" to { screen.push(BuilderPage(Draft.of(e), from = e.id)) },
                        perRow = 2,
                    ))
                }
            }
            if (screen.isTop(this)) screen.refresh()
        }
    }

    companion object {
        /** What was typed for each API, kept while TikTok runs. */
        private val remembered = HashMap<String, MutableMap<String, String>>()
        private val NUMBERS = setOf("int", "long", "Integer", "Long", "short", "byte", "double", "float", "Double", "Float")
        /** Parameter roles a text field cannot hold. */
        private val FORMLESS = setOf("querymap", "fieldmap", "headerlist", "part", "partmap", "maxlength", "commonparam", "extra", "other")
    }
}
