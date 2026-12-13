package app.riba.testtools.page

import android.net.Uri
import android.view.View
import android.widget.LinearLayout
import app.riba.testtools.Apis
import app.riba.testtools.Bodies
import app.riba.testtools.Draft
import app.riba.testtools.NetLog
import app.riba.testtools.NetSend
import app.riba.testtools.Proto
import app.riba.testtools.Saved
import app.riba.ui.Page
import app.riba.ui.RibaScreen
import app.riba.ui.Strings
import java.net.URLEncoder

/**
 * The request builder: address, query, headers and body, sent or only signed
 * through TikTok's own stack. Keeps its state while pages above it come and go.
 * Opened from a captured request ([from]), it is a replay with changes: the
 * request as TikTok's code made it, every value editable (a JSON body right in
 * its tree), what differs from the original listed, and a way back to it.
 */
class BuilderPage(draft: Draft, private val from: Int? = null, private var savedId: Long? = null) : Page() {
    private enum class BodyMode(val label: String, val mime: String) { FORM("Форма", Bodies.FORM), JSON("JSON", Bodies.JSON), TEXT("Текст", "text/plain") }

    private var method = draft.method
    private var base = draft.url.substringBefore('?')
    private val query = Bodies.query(draft.url).toMutableList()
    private val headers = draft.headers.toMutableList()
    private var mode = when {
        draft.mime.startsWith(Bodies.FORM) -> BodyMode.FORM
        draft.mime.contains("json") -> BodyMode.JSON
        else -> BodyMode.TEXT
    }
    private var mime = draft.mime
    private val form = if (mode == BodyMode.FORM) Bodies.form(draft.body).toMutableList() else mutableListOf()
    private var text = if (mode == BodyMode.FORM) "" else draft.body
    private var bytes = draft.bytes
    private var commonParams = draft.commonParams

    private var result: (LinearLayout) -> Unit = {}

    /** The draft as it came, to list changes and go back to. */
    private val original = Draft(draft.method, draft.url, draft.headers.toMutableList(), draft.body, draft.mime, draft.bytes, draft.commonParams)
    /** The JSON body as a tree while it is edited that way; null when shown as text. */
    private var tree: Any? = null
    private var asText = false
    private val treeState = JsonTree.State()
    private val answerState = JsonTree.State()

    override fun title(strings: Strings) = when {
        from != null -> "Реплей #$from"
        savedId != null -> Saved.get(savedId!!)?.name ?: "Сохранённый"
        else -> "Запрос"
    }
    private val replay = from != null || savedId != null

    /** The JSON body's tree, parsed from the text once and kept while edited. */
    private fun jsonTree(): Any? {
        if (mode != BodyMode.JSON || asText) return null
        if (tree == null) tree = Bodies.parseJson(text)
        return tree
    }

    /** What differs from the draft this page was opened with. */
    private fun changes(): List<Pair<String, String>> {
        val now = draft()
        val out = mutableListOf<Pair<String, String>>()
        if (now.method != original.method) out += "метод" to "${original.method} → ${now.method}"
        if (now.url.substringBefore('?') != original.url.substringBefore('?')) out += "адрес" to now.url.substringBefore('?')
        fun diff(label: String, was: List<Pair<String, String>>, isNow: List<Pair<String, String>>) {
            val a = was.toMap()
            val b = isNow.toMap()
            for ((k, v) in b) if (a[k] != v) out += "$label $k" to (if (k in a) "${a[k]} → $v" else "+ $v")
            for (k in a.keys - b.keys) out += "$label $k" to "удалён"
        }
        diff("query", Bodies.query(original.url), Bodies.query(now.url))
        diff("заголовок", original.headers, now.headers)
        if (original.mime.startsWith(Bodies.FORM) && now.mime.startsWith(Bodies.FORM)) diff("поле", Bodies.form(original.body), Bodies.form(now.body))
        else if (now.body != original.body) {
            val a = Bodies.parseJson(original.body)
            val b = Bodies.parseJson(now.body)
            if (a == null || b == null || a.toString() != b.toString()) out += "тело" to if (treeState.changed.isNotEmpty()) treeState.changed.joinToString(", ") else "изменено"
        }
        if (now.commonParams != original.commonParams) out += "common-параметры" to if (now.commonParams) "вкл" else "выкл"
        return out
    }

    private fun reset() {
        method = original.method
        base = original.url.substringBefore('?')
        query.clear(); query += Bodies.query(original.url)
        headers.clear(); headers += original.headers
        mime = original.mime
        mode = when {
            original.mime.startsWith(Bodies.FORM) -> BodyMode.FORM
            original.mime.contains("json") -> BodyMode.JSON
            else -> BodyMode.TEXT
        }
        form.clear(); if (mode == BodyMode.FORM) form += Bodies.form(original.body)
        text = if (mode == BodyMode.FORM) "" else original.body
        bytes = original.bytes
        commonParams = original.commonParams
        tree = null
        treeState.changed.clear()
    }

    private fun url(): String {
        if (query.none { it.first.isNotBlank() }) return base.trim()
        return base.trim() + "?" + query.filter { it.first.isNotBlank() }
            .joinToString("&") { "${enc(it.first)}=${enc(it.second)}" }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20").replace("%2C", ",")

    private fun draft() = Draft(
        method = method,
        url = url(),
        headers = headers.filter { it.first.isNotBlank() }.toMutableList(),
        body = when (mode) {
            BodyMode.FORM -> form.filter { it.first.isNotBlank() }.joinToString("&") { "${enc(it.first)}=${enc(it.second)}" }
            else -> text
        },
        mime = mime,
        bytes = bytes,
        commonParams = commonParams,
    )

    /** Redraws the list of changes; set by build, called on every edit. */
    private var edited: () -> Unit = {}

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val root = kit.vertical()

        savedId?.let { id ->
            root.addView(TestUi.caption(kit, "Название"))
            root.addView(TestUi.input(kit, Saved.get(id)?.name.orEmpty(), "название", wrap = true) { Saved.rename(id, it) }
                .apply { layoutParams = kit.fullWidth(kit.dp(6)) })
        }
        root.addView(kit.segments(listOf("GET" to "GET", "POST" to "POST"), method) {
            method = it
            screen.refresh()
        }.apply { layoutParams = kit.fullWidth(kit.dp(12)) })

        root.addView(TestUi.caption(kit, "Адрес (без query)"))
        root.addView(TestUi.input(kit, base, "https://хост/путь", multi = true) { base = it; edited() }.apply { layoutParams = kit.fullWidth(kit.dp(6)) })
        if (Uri.parse(base).host.isNullOrEmpty()) root.addView(kit.note("Хост, куда TikTok сейчас ходит за API: ${Apis.preferredHost()}"))
        if (base.contains('{')) root.addView(kit.note("В пути остались {блоки}: замените их значениями."))

        root.addView(TestUi.caption(kit, "Query"))
        root.addView(TestUi.pairEditor(kit, query, "имя", "значение") { edited() })

        root.addView(TestUi.caption(kit, "Заголовки"))
        root.addView(TestUi.pairEditor(kit, headers, "Имя", "значение") { edited() })

        if (method != "GET") {
            root.addView(TestUi.caption(kit, "Тело"))
            root.addView(kit.segments(BodyMode.entries.map { it to it.label }, mode) {
                if (it == BodyMode.FORM && mode != BodyMode.FORM) {
                    form.clear()
                    form += Bodies.form(text)
                } else if (it != BodyMode.FORM && mode == BodyMode.FORM) {
                    text = draft().body
                }
                mode = it
                mime = it.mime
                tree = null
                screen.refresh()
            }.apply { layoutParams = kit.fullWidth(kit.dp(6)) })
            when (mode) {
                BodyMode.FORM -> root.addView(TestUi.pairEditor(kit, form, "поле", "значение") { edited() })
                BodyMode.JSON -> if (jsonTree() != null && !asText) {
                    root.addView(JsonTree.view(kit, tree!!, treeState) {
                        text = tree.toString()
                        bytes = null
                        edited()
                    })
                    root.addView(TestUi.buttons(kit, "Править текстом" to {
                        text = Bodies.json(tree)
                        asText = true
                        tree = null
                        screen.refresh()
                    }, primaryFirst = false))
                } else {
                    root.addView(TestUi.input(kit, text, "{ … }", multi = true) {
                        text = it
                        tree = null
                        if (it.isNotEmpty()) bytes = null
                        edited()
                    }.apply { layoutParams = kit.fullWidth(kit.dp(6)) })
                    root.addView(TestUi.buttons(kit,
                        "Дерево" to {
                            if (Bodies.parseJson(text) != null) { asText = false; tree = null; screen.refresh() } else TestUi.toast(screen.activity, "Это не JSON")
                        },
                        "Форматировать" to {
                            Bodies.parseJson(text)?.let {
                                text = Bodies.json(it)
                                screen.refresh()
                            } ?: TestUi.toast(screen.activity, "Это не JSON")
                        },
                        primaryFirst = false,
                    ))
                }
                else -> {
                    root.addView(TestUi.input(kit, text, if (mode == BodyMode.JSON) "{ … }" else "тело", multi = true) {
                        text = it
                        if (it.isNotEmpty()) bytes = null
                        edited()
                    }.apply { layoutParams = kit.fullWidth(kit.dp(6)) })
                    if (mode == BodyMode.JSON) root.addView(TestUi.buttons(kit, "Форматировать" to {
                        Bodies.parseJson(text)?.let {
                            text = Bodies.json(it)
                            screen.refresh()
                        } ?: TestUi.toast(screen.activity, "Это не JSON")
                    }, primaryFirst = false))
                }
            }
            bytes?.takeIf { text.isEmpty() }?.let {
                root.addView(kit.note("Тело не текст (${Bodies.kind(it, mime).label}, ${Bodies.size(it.size.toLong())}): уйдёт как было."))
            }
            root.addView(TestUi.caption(kit, "Content-Type"))
            root.addView(TestUi.input(kit, mime, "application/x-www-form-urlencoded") { mime = it; edited() }.apply { layoutParams = kit.fullWidth(kit.dp(6)) })
        } else {
            root.addView(kit.toggle(
                "Common-параметры TikTok",
                "device_id, iid, ts… от интерсепторов",
                null, commonParams,
            ) { commonParams = it; edited() }.apply { layoutParams = kit.fullWidth(kit.dp(12)) })
        }

        if (replay) {
            val box = kit.vertical()
            root.addView(box)
            edited = {
                box.removeAllViews()
                val changed = changes()
                box.addView(TestUi.caption(kit, if (changed.isEmpty()) if (from != null) "Без изменений: как пойманный #$from" else "Без изменений: как сохранён" else "Изменено (${changed.size})"))
                if (changed.isNotEmpty()) {
                    box.addView(TestUi.pairs(kit, changed) { true })
                    box.addView(TestUi.buttons(kit, "Сбросить к оригиналу" to { reset(); screen.refresh() }, primaryFirst = false))
                }
            }
            edited()
        }

        root.addView(TestUi.buttons(kit,
            "Отправить" to { send(screen) },
            "Подписать" to { sign(screen) },
            "curl" to { TestUi.copy(screen.activity, "curl", draft().let { Bodies.curl(it.method, it.url, it.headers, it.bodyBytes()) }) },
            (if (savedId == null) "Сохранить" else "Пересохранить") to {
                val id = savedId
                if (id == null) savedId = Saved.add(draft()) else Saved.update(id, draft())
                TestUi.toast(screen.activity, "Сохранено")
                screen.refresh()
            },
        ))

        val out = kit.vertical()
        root.addView(out)
        result(out)
        return root
    }

    private fun send(screen: RibaScreen) {
        val d = draft()
        result = { it.addView(screen.kit.note("Отправляю ${d.method} ${d.url.take(120)}…")) }
        screen.refresh()
        NetSend.send(d) { r ->
            result = { out ->
                val kit = screen.kit
                val e = r.entry
                if (e == null) {
                    out.addView(kit.note("Не отправлено: ${r.error}"))
                } else {
                    out.addView(TestUi.caption(kit, "Ответ: ${if (e.status > 0) "HTTP ${e.status}" else "нет"} · ${e.millis} мс · ${if (e.signature.isNullOrEmpty()) "подпись не видна" else "подписан: ${e.signature!!.joinToString(", ") { it.first }}"}"))
                    r.error?.let { out.addView(kit.note(it)) }
                    from?.let(NetLog::byId)?.let { o ->
                        out.addView(kit.note("Оригинал #$from: ${if (o.status > 0) "HTTP ${o.status}" else "нет ответа"}, ${o.response?.body?.size?.let { Bodies.size(it.toLong()) } ?: "без тела"}"))
                    }
                    val body = e.response?.body
                    val answer = Proto.treeOf(body, e.response?.mime)
                    when {
                        answer != null -> out.addView(JsonTree.view(kit, answer, answerState))
                        body != null -> out.addView(TestUi.code(kit, Bodies.pretty(body, e.response?.mime).take(20_000)))
                    }
                    out.addView(TestUi.buttons(kit, "Открыть в мониторе" to { screen.push(EntryPage(e.id)) }))
                }
            }
            if (screen.isTop(this)) screen.refresh()
        }
    }

    private fun sign(screen: RibaScreen) {
        val d = draft()
        NetSend.sign(d) { sig, error ->
            result = { out ->
                val kit = screen.kit
                if (sig == null) {
                    out.addView(kit.note("Не подписано: $error"))
                } else {
                    out.addView(TestUi.caption(kit, "Подпись для этого адреса и тела, сейчас"))
                    out.addView(TestUi.pairs(kit, sig) { true })
                    out.addView(kit.note("Подписан адрес как есть, без common-параметров."))
                    val all = d.headers.filterNot { NetSend.isSignature(it.first) } + sig
                    out.addView(TestUi.buttons(kit,
                        "curl с подписью" to { TestUi.copy(screen.activity, "curl", Bodies.curl(d.method, d.url, all, d.bodyBytes())) },
                        "Подписи" to { TestUi.copy(screen.activity, "подписи", sig.joinToString("\n") { "${it.first}: ${it.second}" }) },
                    ))
                }
            }
            if (screen.isTop(this)) screen.refresh()
        }
    }

    companion object {
        /** A draft for a declared API: its path on TikTok's API host, its parameters by name with empty values. */
        fun of(api: Apis.Api): Draft {
            val host = Apis.preferredHost()
            val url = if (api.absolute) api.path else host + "/" + api.path.trimStart('/')
            val query = api.params.filter { it.kind == "query" && it.name != null }.joinToString("&") { "${it.name}=" }
            val fields = api.params.filter { it.kind == "field" && it.name != null }.joinToString("&") { "${it.name}=" }
            val headers = (api.headers.map { it.substringBefore(':').trim() to it.substringAfter(':', "").trim() } +
                api.params.filter { it.kind == "header" && it.name != null }.map { it.name!! to "" }).toMutableList()
            val body = api.params.firstOrNull { it.kind == "body" }
            return Draft(
                method = if (api.verb == "GET") "GET" else "POST",
                url = if (query.isEmpty()) url else "$url?$query",
                headers = headers,
                body = when {
                    fields.isNotEmpty() -> fields
                    body != null -> "{}"
                    else -> ""
                },
                mime = if (body != null && fields.isEmpty()) Bodies.JSON else Bodies.FORM,
            )
        }
    }
}
