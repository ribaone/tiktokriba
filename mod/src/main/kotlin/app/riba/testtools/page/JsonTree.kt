package app.riba.testtools.page

import android.graphics.Typeface
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import app.riba.testtools.Bodies
import app.riba.ui.Kit
import app.riba.ui.Palette
import org.json.JSONArray
import org.json.JSONObject

/**
 * JSON (or decoded protobuf) as a tree: objects and arrays fold and unfold
 * with a tap, a long press opens a menu (copy the value or its path). A search
 * finds keys and values anywhere and opens the way to them. When editable, a
 * tap on a value edits it in place (the tree's own JSONObject changes), the
 * menu also changes a value's type, edits any node as JSON text, adds fields
 * and items and removes them, and the whole tree can be edited as text.
 * Changed values are marked. What is open is kept in [State], held by the
 * page, so it survives going to another page and back.
 */
internal object JsonTree {
    class State {
        val open = HashSet<String>().apply { add("") }
        var search = ""
        /** How many children of a node are shown, for very long arrays. */
        val shown = HashMap<String, Int>()
        /** The value being edited, by path. */
        var editing: String? = null
        val changed = HashSet<String>()
    }

    private const val PAGE = 200
    private const val MATCHES = 150

    /**
     * [changed] is told after an edit. Values keep their kind: a number stays a
     * number when the new text is one, true/false and null are understood.
     */
    fun view(kit: Kit, root: Any, state: State, changed: (() -> Unit)? = null): View {
        val box = kit.vertical().apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val tree = kit.vertical().apply {
            background = kit.rounded(kit.palette.card, 8)
            setPadding(kit.dp(8), kit.dp(8), kit.dp(8), kit.dp(8))
        }
        val found = kit.vertical()
        lateinit var draw: () -> Unit
        var searchField: EditText? = null
        val ctx = Ctx(kit, state, changed) { draw() }
        draw = {
            tree.removeAllViews()
            found.removeAllViews()
            val q = state.search.trim()
            if (q.isNotEmpty()) {
                val hits = ArrayList<Pair<String, Any?>>()
                find(root, "", q, hits)
                found.addView(kit.note(if (hits.isEmpty()) "Не найдено" else "Найдено ${hits.size}${if (hits.size >= MATCHES) "+" else ""}"))
                for ((path, v) in hits) found.addView(line(kit, SpannableStringBuilder().apply {
                    append(path.ifEmpty { "(корень)" }, ForegroundColorSpan(kit.palette.textSecondary), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    append(" = ")
                    append(short(v))
                }, 0).apply {
                    setPadding(kit.dp(16), kit.dp(4), kit.dp(16), kit.dp(4))
                    setOnClickListener {
                        reveal(state, path)
                        state.search = ""
                        searchField?.setText("")
                        draw()
                    }
                    setOnLongClickListener { TestUi.copy(context, path, text(v)); true }
                })
            }
            node(ctx, tree, null, root, "", 0, null)
        }
        val field = TestUi.input(kit, state.search, "Поиск по ключам и значениям") {
            state.search = it
            draw()
        }.apply { layoutParams = kit.fullWidth(kit.dp(4)) }
        searchField = field
        box.addView(field)
        box.addView(found)
        box.addView(tree, kit.fullWidth(kit.dp(6)))
        box.addView(TestUi.buttons(kit, *buildList {
            add("Раскрыть" to { openAll(root, "", state, 3); draw() })
            add("Свернуть" to { state.open.clear(); state.open.add(""); draw() })
            add("Копировать" to { TestUi.copy(kit.context, "JSON", Bodies.json(root)) })
            if (changed != null) add("Текстом" to { editText(ctx, null, root, "", null) })
        }.toTypedArray(), perRow = if (changed != null) 4 else 3, primaryFirst = false))
        if (changed != null) box.addView(kit.note("Нажатие — изменить, удержание — меню. Изменённые отмечены •."))
        draw()
        return box
    }

    private class Ctx(val kit: Kit, val state: State, val changed: (() -> Unit)?, val redraw: () -> Unit) {
        /** After an edit at [path]: marked, told, drawn again. */
        fun edited(path: String) {
            state.changed += path
            changed?.invoke()
            redraw()
        }
    }

    /** Where a value sits in its parent: [set] puts another there, [remove] takes it out. */
    private class Slot(val set: (Any?) -> Unit, val remove: () -> Unit)

    private fun node(c: Ctx, into: LinearLayout, key: String?, value: Any?, path: String, depth: Int, slot: Slot?) {
        val set = slot?.set
        val kit = c.kit
        val p = kit.palette
        val state = c.state
        val size = when (value) { is JSONObject -> value.length(); is JSONArray -> value.length(); else -> 0 }
        val container = (value is JSONObject || value is JSONArray) && (size > 0 || key == null)
        val isOpen = container && path in state.open
        val shownRow = key != null || !container
        if (shownRow) {
            if (!container && c.changed != null && set != null && state.editing == path) {
                into.addView(editor(c, key, value, path, depth, set))
            } else {
                val b = SpannableStringBuilder()
                if (path in state.changed) b.append("• ", ForegroundColorSpan(Palette.PINK), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                if (container) b.append(if (isOpen) "▾ " else "▸ ", ForegroundColorSpan(p.textSecondary), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                if (key != null) {
                    b.append(key, ForegroundColorSpan(p.accent), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    b.append(if (container) " " else ": ")
                }
                when (value) {
                    is JSONObject -> b.append("{$size}", ForegroundColorSpan(p.textSecondary), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    is JSONArray -> b.append("[$size]", ForegroundColorSpan(p.textSecondary), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    else -> b.append(short(value))
                }
                val row = line(kit, b, depth)
                row.setOnLongClickListener { menu(c, key, value, path, slot); true }
                if (container) row.setOnClickListener {
                    if (!state.open.remove(path)) state.open.add(path)
                    c.redraw()
                } else if (c.changed != null && set != null && value !is JSONObject && value !is JSONArray) row.setOnClickListener {
                    state.editing = path
                    c.redraw()
                }
                into.addView(row)
            }
        }
        if (!(isOpen || (key == null && container))) return
        val limit = state.shown[path] ?: PAGE
        val childDepth = depth + if (key == null) 0 else 1
        var n = 0
        when (value) {
            is JSONObject -> for (k in value.keys().asSequence().toList()) {
                if (n++ >= limit) break
                node(c, into, k, value.opt(k), join(path, k), childDepth, Slot({ value.put(k, it ?: JSONObject.NULL) }, { value.remove(k) }))
            }
            is JSONArray -> for (i in 0 until value.length()) {
                if (n++ >= limit) break
                node(c, into, "[$i]", value.opt(i), "$path[$i]", childDepth, Slot({ value.put(i, it ?: JSONObject.NULL) }, { value.remove(i) }))
            }
        }
        if (size > limit) into.addView(line(kit, "… ещё ${size - limit}, показать", childDepth).apply {
            setTextColor(p.accent)
            setOnClickListener {
                state.shown[path] = limit + PAGE
                c.redraw()
            }
        })
    }

    /** What can be done with the value under a long press. */
    private fun menu(c: Ctx, key: String?, value: Any?, path: String, slot: Slot?) {
        val ctx = c.kit.context
        val items = mutableListOf<Pair<String, () -> Unit>>()
        val editable = c.changed != null
        val container = value is JSONObject || value is JSONArray
        if (editable && !container && slot != null) items += "Изменить" to { c.state.editing = path; c.redraw() }
        if (editable && (slot != null || container)) items += "Изменить как JSON" to { editText(c, key, value, path, slot) }
        if (editable && value is JSONObject) items += "Добавить поле" to { addField(c, value, path) }
        if (editable && value is JSONArray) items += "Добавить элемент" to { addItem(c, value, path) }
        if (editable && !container && slot != null) items += "Тип…" to { retype(c, value, path, slot) }
        if (editable && slot != null) {
            if (value is JSONObject || value is JSONArray) items += "Очистить" to {
                slot.set(if (value is JSONObject) JSONObject() else JSONArray())
                c.edited(path)
            }
            items += "Удалить" to {
                slot.remove()
                c.state.changed += if (path.endsWith("]")) path.substringBeforeLast('[') else path.substringBeforeLast('.', "")
                c.changed?.invoke()
                c.redraw()
            }
        }
        items += "Копировать значение" to { TestUi.copy(ctx, path.ifEmpty { "JSON" }, text(value)) }
        if (path.isNotEmpty()) items += "Копировать путь" to { TestUi.copy(ctx, "путь", path) }
        if (key != null && !key.startsWith("[")) items += "Копировать ключ" to { TestUi.copy(ctx, "ключ", key) }
        TestUi.menu(ctx, path.ifEmpty { null }, items)
    }

    /** A value or a whole node typed as JSON; the root changes in place. */
    private fun editText(c: Ctx, key: String?, value: Any?, path: String, slot: Slot?) {
        val now = if (value is JSONObject || value is JSONArray) Bodies.json(value, "") else literalText(value)
        TestUi.ask(c.kit, key ?: path.ifEmpty { "Весь JSON" }, listOf("JSON" to now)) { (typed) ->
            val v = literal(typed)
            if (slot != null) slot.set(v)
            else when {
                value is JSONObject && v is JSONObject -> {
                    value.keys().asSequence().toList().forEach(value::remove)
                    v.keys().forEach { value.put(it, v.get(it)) }
                }
                value is JSONArray && v is JSONArray -> {
                    while (value.length() > 0) value.remove(value.length() - 1)
                    for (i in 0 until v.length()) value.put(v.get(i))
                }
                else -> return@ask if (value is JSONObject) "Нужен объект { … }" else "Нужен массив [ … ]"
            }
            c.edited(path)
            null
        }
    }

    private fun addField(c: Ctx, obj: JSONObject, path: String) {
        TestUi.ask(c.kit, "Новое поле в ${path.ifEmpty { "корне" }}", listOf("ключ" to "", "значение (JSON или текст)" to "")) { (k, v) ->
            if (k.isEmpty()) return@ask "Нужен ключ"
            if (obj.has(k)) return@ask "Такой ключ уже есть"
            obj.put(k, literal(v))
            c.state.open.add(path)
            c.edited(join(path, k))
            null
        }
    }

    private fun addItem(c: Ctx, arr: JSONArray, path: String) {
        val sample = if (arr.length() > 0) arr.opt(arr.length() - 1) else null
        val start = when (sample) { is JSONObject, is JSONArray -> Bodies.json(sample, ""); null -> ""; else -> literalText(sample) }
        TestUi.ask(c.kit, "Новый элемент в ${path.ifEmpty { "корне" }}", listOf("значение (JSON или текст)" to start)) { (v) ->
            arr.put(literal(v))
            c.state.open.add(path)
            c.edited("$path[${arr.length() - 1}]")
            null
        }
    }

    /** The value as another kind: text, a number, yes/no or null. */
    private fun retype(c: Ctx, value: Any?, path: String, slot: Slot) {
        val s = if (value == null || value == JSONObject.NULL) "" else value.toString()
        TestUi.menu(c.kit.context, "Тип", listOf(
            "Строка" to { slot.set(s); c.edited(path) },
            "Число" to { slot.set(s.trim().toLongOrNull() ?: s.trim().toDoubleOrNull() ?: 0); c.edited(path) },
            "true / false" to { slot.set(s.trim().let { it == "true" || (it.toDoubleOrNull() ?: 0.0) != 0.0 }); c.edited(path) },
            "null" to { slot.set(JSONObject.NULL); c.edited(path) },
            "Объект {}" to { slot.set(JSONObject()); c.edited(path) },
            "Массив []" to { slot.set(JSONArray()); c.edited(path) },
        ))
    }

    /** Typed text as a JSON value: objects, arrays, numbers, true/false, null, "quoted"; anything else is a string. */
    internal fun literal(text: String): Any {
        val t = text.trim()
        return when {
            t == "null" -> JSONObject.NULL
            t == "true" -> true
            t == "false" -> false
            t.startsWith("{") || t.startsWith("[") -> Bodies.parseJson(t) ?: throw IllegalArgumentException("Не JSON: проверьте скобки и кавычки")
            t.length >= 2 && t.startsWith("\"") && t.endsWith("\"") -> runCatching { org.json.JSONTokener(t).nextValue() as String }.getOrDefault(t)
            t.toLongOrNull() != null -> t.toLong().let { if (it in Int.MIN_VALUE..Int.MAX_VALUE) it.toInt() else it }
            t.isNotEmpty() && t.any(Char::isDigit) && t.toDoubleOrNull() != null && !t.endsWith(".") -> t.toDouble()
            else -> text
        }
    }

    /** A plain value as [literal] reads it back: strings that look like something else are quoted. */
    private fun literalText(v: Any?): String = when (v) {
        null, JSONObject.NULL -> "null"
        is String -> if (runCatching { literal(v) }.getOrNull().let { it is String && it == v }) v else Bodies.quote(v)
        else -> v.toString()
    }

    private fun editor(c: Ctx, key: String?, value: Any?, path: String, depth: Int, set: (Any?) -> Unit): View {
        val kit = c.kit
        val field = EditText(kit.context).apply {
            setText(if (value == null || value == JSONObject.NULL) "null" else value.toString())
            typeface = Typeface.MONOSPACE
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(kit.palette.text)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            maxLines = 8
            background = kit.rounded(kit.palette.background, 6)
            setPadding(kit.dp(8), kit.dp(6), kit.dp(8), kit.dp(6))
            setSelectAllOnFocus(true)
            post { requestFocus() }
        }
        fun done(save: Boolean) {
            if (save) {
                val v = typed(field.text.toString(), value)
                if (v != value) {
                    set(v)
                    c.state.changed += path
                    c.changed?.invoke()
                }
            }
            c.state.editing = null
            c.redraw()
        }
        return kit.vertical().apply {
            setPadding(kit.dp(4 + depth * 14), kit.dp(4), kit.dp(4), kit.dp(4))
            addView(kit.text(key ?: "значение", app.riba.ui.Tux.Font.SMALL, kit.palette.accent))
            addView(field, kit.fullWidth(0))
            addView(LinearLayout(kit.context).apply {
                gravity = Gravity.END
                addView(kit.button("Отмена", primary = false) { done(false) })
                addView(kit.button("Готово") { done(true) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = kit.dp(8) })
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = kit.dp(4) })
        }
    }

    /** The edited text as a value of the old one's kind when it fits, else as a string. */
    private fun typed(text: String, old: Any?): Any? {
        val t = text.trim()
        if (t == "null") return JSONObject.NULL
        return when (old) {
            is Int, is Long -> t.toLongOrNull() ?: t.toDoubleOrNull() ?: text
            is Double, is Float, is Number -> t.toDoubleOrNull() ?: text
            is Boolean -> t.toBooleanStrictOrNull() ?: text
            is String -> text
            else -> t.toLongOrNull() ?: t.toDoubleOrNull() ?: t.toBooleanStrictOrNull() ?: text
        }
    }

    private fun join(path: String, key: String) = if (path.isEmpty()) key else "$path.$key"

    private fun line(kit: Kit, text: CharSequence, depth: Int) = TextView(kit.context).apply {
        this.text = text
        typeface = Typeface.MONOSPACE
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        setTextColor(kit.palette.text)
        maxLines = 6
        ellipsize = TextUtils.TruncateAt.END
        setPadding(kit.dp(4 + depth * 14), kit.dp(2), kit.dp(4), kit.dp(2))
        background = kit.ripple()
    }

    private fun short(v: Any?): String = when (v) {
        null, JSONObject.NULL -> "null"
        is String -> Bodies.quote(if (v.length > 400) v.take(400) + "…" else v)
        is JSONObject -> "{${v.length()}}"
        is JSONArray -> "[${v.length()}]"
        else -> v.toString()
    }

    private fun text(v: Any?): String = when (v) {
        is JSONObject, is JSONArray -> Bodies.json(v)
        null, JSONObject.NULL -> "null"
        else -> v.toString()
    }

    private fun find(v: Any?, path: String, q: String, out: MutableList<Pair<String, Any?>>) {
        if (out.size >= MATCHES) return
        when (v) {
            is JSONObject -> for (k in v.keys()) {
                val child = v.opt(k)
                val p = join(path, k)
                if (k.contains(q, true) || (child !is JSONObject && child !is JSONArray && "$child".contains(q, true))) out += p to child
                find(child, p, q, out)
            }
            is JSONArray -> for (i in 0 until v.length()) {
                val child = v.opt(i)
                val p = "$path[$i]"
                if (child !is JSONObject && child !is JSONArray && "$child".contains(q, true)) out += p to child
                find(child, p, q, out)
            }
        }
    }

    /** Opens every node on the way to [path]. */
    private fun reveal(state: State, path: String) {
        for (i in path.indices) if (path[i] == '.' || path[i] == '[') state.open.add(path.substring(0, i))
        state.open.add(path)
    }

    private fun openAll(v: Any?, path: String, state: State, depth: Int) {
        if (depth < 0) return
        when (v) {
            is JSONObject -> { state.open.add(path); for (k in v.keys()) openAll(v.opt(k), join(path, k), state, depth - 1) }
            is JSONArray -> { state.open.add(path); for (i in 0 until minOf(v.length(), PAGE)) openAll(v.opt(i), "$path[$i]", state, depth - 1) }
        }
    }
}
