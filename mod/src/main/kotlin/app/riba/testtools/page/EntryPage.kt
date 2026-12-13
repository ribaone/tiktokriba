package app.riba.testtools.page

import android.view.View
import app.riba.testtools.Apis
import app.riba.testtools.Bodies
import app.riba.testtools.Draft
import app.riba.testtools.Http
import app.riba.testtools.NetEntry
import app.riba.testtools.NetLog
import app.riba.testtools.NetSend
import app.riba.testtools.Proto
import app.riba.testtools.Saved
import app.riba.testtools.TestPrefs
import app.riba.ui.Glyph
import app.riba.ui.Kit
import app.riba.ui.Page
import app.riba.ui.RibaScreen
import app.riba.ui.Strings
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One recorded request: overview, the request at each stage, the answer and the signature. */
class EntryPage(private val id: Int) : Page() {
    private enum class Tab(val label: String) { OVERVIEW("Обзор"), REQUEST("Запрос"), RESPONSE("Ответ"), SIGNATURE("Подпись") }
    private enum class Stage(val label: String) { APP("Код"), WIRE("Интерсепторы"), CRONET("В Cronet") }
    private enum class View3(val label: String) { TREE("Дерево"), PRETTY("Текст"), SCHEMA("Схема"), RAW("Сырое") }

    private var tab = Tab.OVERVIEW
    private var stage = Stage.WIRE
    private var bodyView = View3.TREE
    private val trees = HashMap<String, JsonTree.State>()

    override fun title(strings: Strings) = "Запрос #$id"

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val root = kit.vertical()
        val e = NetLog.byId(id) ?: return kit.note("Этого запроса больше нет в мониторе (вытеснен или очищен).")

        root.addView(kit.tabs(Tab.entries.map { it to it.label }, tab) {
            tab = it
            screen.refresh()
        })
        when (tab) {
            Tab.OVERVIEW -> overview(screen, root, e)
            Tab.REQUEST -> request(screen, root, e)
            Tab.RESPONSE -> response(screen, root, e)
            Tab.SIGNATURE -> signature(screen, root, e)
        }
        return root
    }

    private fun overview(screen: RibaScreen, root: android.widget.LinearLayout, e: NetEntry) {
        val kit = screen.kit
        val p = screen.palette
        root.addView(TestUi.caption(kit, "${e.method} · ${status(e)}"))
        root.addView(TestUi.code(kit, e.url))
        root.addView(TestUi.pairs(kit, buildList {
            add("время" to SimpleDateFormat("dd.MM HH:mm:ss.SSS", Locale.US).format(Date(e.at)))
            if (e.millis >= 0) add("длительность" to "${e.millis} мс")
            e.wire?.let { w -> add("тело запроса" to (w.body?.let { "${Bodies.kind(it, w.mime).label}, ${Bodies.size(it.size.toLong())}" } ?: w.bodyNote ?: "нет")) }
            e.response?.let { r -> add("тело ответа" to (r.body?.let { "${Bodies.kind(it, r.mime).label}, ${Bodies.size(it.size.toLong())}" } ?: r.bodyNote ?: "нет")) }
            e.response?.mime?.let { add("тип ответа" to it) }
            add("подпись" to if (e.signature.isNullOrEmpty()) "в нативе (MetaSec), см. «Подпись»" else e.signature!!.joinToString(", ") { it.first })
            e.requestLog?.optJSONObject("base")?.optString("ttnet_conn_host")?.takeIf { it.isNotEmpty() && it != e.host }?.let { add("хост на деле" to it) }
            if (e.ours) add("источник" to "отправлен из билдера")
            if (e.cronetOnly) add("источник" to "только Cronet (без retrofit)")
            e.error?.let { add("ошибка" to it) }
        }))

        val known = Apis.forPath(e.path)
        if (known.isNotEmpty()) {
            root.addView(kit.group("Объявлен в коде TikTok", *known.take(6).map { api ->
                kit.row("${api.verb} ${api.path}", "${api.shortOwner}.${api.method} · ${api.params.size} парам.", Glyph.document(p.text)) { screen.push(ApiPage(api)) }
            }.toTypedArray(), note = if (known.size > 6) "и ещё ${known.size - 6}" else null))
        } else if (Apis.all().isNotEmpty() && !e.cronetOnly) {
            root.addView(kit.note("В списке API этого пути нет: его адрес собирается в коде (@Url) или это не retrofit."))
        }

        root.addView(TestUi.buttons(kit,
            "Изменить" to { screen.push(BuilderPage(Draft.of(e), from = e.id)) },
            "Повторить" to { replay(screen, e) },
            "Сохранить" to { Saved.add(Draft.of(e)); TestUi.toast(screen.activity, "Сохранено") },
            "curl" to { TestUi.copy(screen.activity, "curl", curl(e)) },
            "Лог TTNet" to { TestUi.copy(screen.activity, "лог TTNet", e.requestLog?.let(Bodies::json) ?: "нет") },
            "URL" to { TestUi.copy(screen.activity, "URL", e.url) },
            "Ответ" to { TestUi.copy(screen.activity, "ответ", e.response?.body?.let { Bodies.pretty(it, e.response?.mime) } ?: "") },
            "JSON записи" to { TestUi.copy(screen.activity, "запись", dump(e)) },
            "Сохранённые" to { screen.push(SavedPage()) },
            "Скрыть хост" to { hide(screen, e.host) },
            "Скрыть путь" to { hide(screen, e.path) },
            perRow = 2,
        ))
    }

    /** Leaves rows with [part] in their host or path out of the monitor (undone in its "Скрытые"). */
    private fun hide(screen: RibaScreen, part: String) {
        if (part.isEmpty()) return
        if (part !in TestPrefs.hidden) TestPrefs.hidden = TestPrefs.hidden + part
        TestUi.toast(screen.activity, "Скрыто: $part")
    }

    private fun replay(screen: RibaScreen, e: NetEntry) {
        TestUi.toast(screen.activity, "Отправляю…")
        NetSend.send(Draft.of(e)) { r ->
            when {
                r.entry != null -> screen.push(EntryPage(r.entry.id))
                else -> TestUi.toast(screen.activity, r.error ?: "не отправлено")
            }
        }
    }

    private fun request(screen: RibaScreen, root: android.widget.LinearLayout, e: NetEntry) {
        val kit = screen.kit
        val app = e.app
        val wire = e.wire
        val stages = buildList {
            if (app != null && app !== wire) add(Stage.APP)
            add(Stage.WIRE)
            if (e.sent != null) add(Stage.CRONET)
        }
        if (stage !in stages) stage = Stage.WIRE
        if (stages.size > 1) root.addView(kit.segments(stages.map { it to it.label }, stage) {
            stage = it
            screen.refresh()
        }.apply { layoutParams = kit.fullWidth(kit.dp(12)) })
        root.addView(kit.note(when (stage) {
            Stage.APP -> "Запрос, каким его собрал код TikTok (retrofit), до интерсепторов."
            Stage.WIRE -> "После интерсепторов TikTok: common-параметры и прочее. Это отдаётся клиенту TTNet."
            Stage.CRONET -> "Заголовки, которые TTNet отдал Cronet (из его записи о запросе): cookie, токены, ticket guard. " +
                "Подпись MetaSec (X-Argus, X-Gorgon…) Cronet добавляет уже после, в нативе."
        }))
        if (stage == Stage.WIRE && app != null && wire != null && app !== wire) added(kit, root, app, wire)
        val http = (if (stage == Stage.APP) app else wire) ?: wire ?: app ?: return
        root.addView(TestUi.caption(kit, "${http.method} ${http.url.substringBefore('?')}"))
        val query = Bodies.query(http.url)
        root.addView(TestUi.caption(kit, "Query (${query.size})"))
        root.addView(TestUi.pairs(kit, query))
        val headers = if (stage == Stage.CRONET) e.sent.orEmpty() else http.headers
        root.addView(TestUi.caption(kit, "Заголовки (${headers.size})"))
        root.addView(TestUi.pairs(kit, headers) { NetSend.isSecurity(it) })
        body(screen, root, "Тело", http)
        e.requestLog?.optJSONObject("base")?.let { base ->
            root.addView(TestUi.caption(kit, "TTNet"))
            root.addView(TestUi.pairs(kit, buildList {
                base.optString("ttnet_conn_host").takeIf { it.isNotEmpty() }?.let { add("хост на деле" to it) }
                base.optJSONArray("redirect_info")?.let { r ->
                    for (i in 0 until r.length()) r.optJSONObject(i)?.let { add("редирект ${it.optInt("code")}" to it.optString("url")) }
                }
                base.optString("module_check").takeIf { it.isNotEmpty() }?.let { add("module_check" to it) }
            }))
        }
    }

    /** What TikTok's interceptors added between the code's request and the one sent. */
    private fun added(kit: Kit, root: android.widget.LinearLayout, app: Http, wire: Http) {
        val appQuery = Bodies.query(app.url).map { it.first }.toSet()
        val newQuery = Bodies.query(wire.url).filter { it.first !in appQuery }
        val appHeaders = app.headers.map { it.first.lowercase() }.toSet()
        val newHeaders = wire.headers.filter { it.first.lowercase() !in appHeaders }
        if (newQuery.isEmpty() && newHeaders.isEmpty()) return
        root.addView(TestUi.caption(kit, "Добавили интерсепторы TikTok"))
        root.addView(TestUi.pairs(kit, newQuery.map { "?${it.first}" to it.second } + newHeaders))
    }

    private fun response(screen: RibaScreen, root: android.widget.LinearLayout, e: NetEntry) {
        val kit = screen.kit
        val r = e.response
        if (r == null) {
            root.addView(kit.note(e.error ?: if (e.finished) "Ответа нет." else "Ждём ответ…"))
            return
        }
        root.addView(TestUi.caption(kit, "${status(e)}${e.reason?.let { " $it" } ?: ""}"))
        root.addView(TestUi.caption(kit, "Заголовки (${r.headers.size})"))
        root.addView(TestUi.pairs(kit, r.headers))
        body(screen, root, "Тело", r)
    }

    private fun body(screen: RibaScreen, root: android.widget.LinearLayout, title: String, http: Http) {
        val kit = screen.kit
        val bytes = http.body
        if (bytes == null) {
            root.addView(TestUi.caption(kit, title))
            root.addView(kit.note(http.bodyNote ?: "нет"))
            return
        }
        val kind = Bodies.kind(bytes, http.mime)
        root.addView(TestUi.caption(kit, "$title · ${kind.label} · ${Bodies.size(bytes.size.toLong())}${http.mime?.let { " · $it" } ?: ""}"))
        val tree = Proto.treeOf(bytes, http.mime)
        val views = buildList {
            if (tree != null) add(View3.TREE)
            add(View3.PRETTY)
            if (kind == Bodies.Kind.JSON) add(View3.SCHEMA)
            if (kind != Bodies.Kind.TEXT) add(View3.RAW)
        }
        val view = if (bodyView in views) bodyView else views.first()
        if (views.size > 1) root.addView(kit.segments(views.map { it to it.label }, view) {
            bodyView = it
            screen.refresh()
        }.apply { layoutParams = kit.fullWidth(kit.dp(8)) })
        if (view == View3.TREE && tree != null) {
            root.addView(JsonTree.view(kit, tree, trees.getOrPut(title) { JsonTree.State() }))
            return
        }
        val text = when (view) {
            View3.TREE, View3.PRETTY -> Bodies.pretty(bytes, http.mime)
            View3.SCHEMA -> Bodies.parseJson(Bodies.textOrNull(bytes)!!)?.let(Bodies::schema).orEmpty()
            View3.RAW -> Bodies.textOrNull(bytes) ?: Bodies.hex(bytes)
        }
        root.addView(TestUi.code(kit, text))
        root.addView(TestUi.buttons(kit, "Копировать" to { TestUi.copy(screen.activity, title, text) }, primaryFirst = false))
    }

    private var fresh: List<Pair<String, String>>? = null
    private var freshError: String? = null

    private fun signature(screen: RibaScreen, root: android.widget.LinearLayout, e: NetEntry) {
        val kit = screen.kit
        val sig = e.signature
        if (!sig.isNullOrEmpty()) {
            root.addView(TestUi.caption(kit, "Подпись, которую Cronet получил для этого запроса (${sig.size})"))
            root.addView(TestUi.pairs(kit, sig) { true })
            root.addView(TestUi.pairs(kit, sig.mapNotNull { (k, v) -> explain(k, v, e)?.let { k to it } }))
            e.signed?.let {
                root.addView(TestUi.caption(kit, "Что подписывалось: адрес и эти заголовки (${it.size})"))
                root.addView(TestUi.pairs(kit, it))
            }
        } else {
            root.addView(kit.note("Подпись ставит MetaSec в нативе, Java её не видит. Ниже — подпись тем же SDK заново."))
        }
        val visible = (e.sent ?: e.wire?.headers).orEmpty().filter { NetSend.isSecurity(it.first) }
        if (visible.isNotEmpty()) {
            root.addView(TestUi.caption(kit, "Защитные заголовки TTNet / паспорта (${visible.size})"))
            root.addView(TestUi.pairs(kit, visible) { true })
        }

        root.addView(TestUi.caption(kit, "Подписать сейчас (SDK MetaSec, через его Java-вход)"))
        fresh?.let {
            root.addView(TestUi.pairs(kit, it) { true })
            root.addView(TestUi.pairs(kit, it.mapNotNull { (k, v) -> explain(k, v, e)?.let { k to it } }))
        }
        freshError?.let { root.addView(kit.note("Не подписано: $it")) }
        root.addView(TestUi.buttons(kit,
            "Подписать" to {
                NetSend.sign(signDraft(e)) { pairs, error ->
                    fresh = pairs
                    freshError = error
                    if (screen.isTop(this)) screen.refresh()
                }
            },
            "curl" to { TestUi.copy(screen.activity, "curl", curl(e)) },
            "Подписи" to { TestUi.copy(screen.activity, "подписи", (sig ?: fresh).orEmpty().joinToString("\n") { "${it.first}: ${it.second}" }) },
        ))
        root.addView(kit.note("Подпись живёт недолго: привязана к адресу, телу и времени."))
    }

    /** The request as Cronet got it, for signing again: the wire address, the headers TTNet handed over, the body. */
    private fun signDraft(e: NetEntry): Draft {
        val w = e.wire
        return Draft(
            method = e.method,
            url = e.url,
            headers = (e.sent ?: w?.headers).orEmpty().toMutableList(),
            body = "",
            mime = w?.mime ?: Bodies.FORM,
            bytes = w?.body,
            commonParams = false,
        )
    }

    private fun explain(name: String, value: String, e: NetEntry): String? = when (name.lowercase()) {
        "x-khronos" -> value.toLongOrNull()?.let { "время подписи: " + SimpleDateFormat("dd.MM HH:mm:ss", Locale.US).format(Date(it * 1000)) }
        "x-ss-stub" -> e.wire?.body?.let { b ->
            val md5 = java.security.MessageDigest.getInstance("MD5").digest(b).joinToString("") { "%02X".format(it) }
            if (md5.equals(value, ignoreCase = true)) "MD5 тела, совпадает" else "MD5 тела другой ($md5): тело меняли после ретрофита"
        } ?: "MD5 тела"
        "x-gorgon" -> "подпись адреса, stub, cookie и времени (длина ${value.length})"
        "x-argus", "x-ladon", "x-helios", "x-medusa" -> "зашифрованный блок SDK (длина ${value.length})"
        else -> null
    }

    private fun status(e: NetEntry) = when {
        e.error != null -> "ошибка"
        e.status > 0 -> "HTTP ${e.status}"
        e.cronetOnly -> "видно только в Cronet"
        else -> "в пути"
    }

    /** curl with the headers TTNet handed to Cronet (or what went out) and the signature: caught, or made by "Подписать". */
    private fun curl(e: NetEntry): String {
        val base = e.signed ?: e.sent ?: e.wire?.headers.orEmpty()
        val sig = e.signature ?: fresh.orEmpty()
        val names = sig.map { it.first.lowercase() }.toSet()
        return Bodies.curl(e.method, e.url, base.filter { it.first.lowercase() !in names } + sig, e.wire?.body)
    }

    private fun dump(e: NetEntry): String {
        fun http(h: Http?) = h?.let {
            org.json.JSONObject().put("method", it.method).put("url", it.url)
                .put("headers", org.json.JSONArray(it.headers.map { p -> "${p.first}: ${p.second}" }))
                .put("mime", it.mime).put("body", it.body?.let { b -> Bodies.textOrNull(b) ?: android.util.Base64.encodeToString(b, android.util.Base64.NO_WRAP) })
        }
        val o = org.json.JSONObject()
            .put("id", e.id).put("at", e.at).put("ms", e.millis).put("status", e.status).put("error", e.error)
            .put("app", http(e.app)).put("wire", http(e.wire)).put("response", http(e.response))
            .put("sent", e.sent?.let { org.json.JSONArray(it.map { p -> "${p.first}: ${p.second}" }) })
            .put("request_log", e.requestLog)
            .put("signed", e.signed?.let { org.json.JSONArray(it.map { p -> "${p.first}: ${p.second}" }) })
            .put("signature", e.signature?.let { org.json.JSONArray(it.map { p -> "${p.first}: ${p.second}" }) })
        return Bodies.json(o)
    }
}
