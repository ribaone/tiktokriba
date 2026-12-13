package app.riba.testtools

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject

/** Requests kept for replay, across restarts. */
object Saved {
    class Item(val id: Long, var name: String, val time: Long, val draft: Draft)

    private var prefs: SharedPreferences? = null
    private var items: MutableList<Item>? = null

    fun init(context: Context) {
        prefs = context.getSharedPreferences("riba_testtools_saved", Context.MODE_PRIVATE)
    }

    @Synchronized
    fun all(): List<Item> = load().toList()

    @Synchronized
    fun get(id: Long) = load().firstOrNull { it.id == id }

    /** Saves a copy of [draft]; returns its id. */
    @Synchronized
    fun add(draft: Draft, name: String = nameOf(draft)): Long {
        val id = System.currentTimeMillis()
        load().add(0, Item(id, name, id, copy(draft)))
        store()
        return id
    }

    @Synchronized
    fun update(id: Long, draft: Draft) {
        val list = load()
        val i = list.indexOfFirst { it.id == id }.takeIf { it >= 0 } ?: return
        list[i] = Item(id, list[i].name, System.currentTimeMillis(), copy(draft))
        store()
    }

    @Synchronized
    fun rename(id: Long, name: String) {
        load().firstOrNull { it.id == id }?.name = name
        store()
    }

    @Synchronized
    fun remove(id: Long) {
        load().removeAll { it.id == id }
        store()
    }

    fun nameOf(d: Draft) = "${d.method} " + (android.net.Uri.parse(d.url).path ?: d.url).trimEnd('/').substringAfterLast("/v1/").ifEmpty { d.url }

    fun copy(d: Draft) = Draft(d.method, d.url, d.headers.toMutableList(), d.body, d.mime, d.bytes, d.commonParams)

    private fun load(): MutableList<Item> {
        items?.let { return it }
        val list = mutableListOf<Item>()
        runCatching {
            val a = JSONArray(prefs?.getString("items", null) ?: "[]")
            for (i in 0 until a.length()) list += read(a.getJSONObject(i))
        }
        items = list
        return list
    }

    private fun store() {
        val a = JSONArray()
        load().forEach { a.put(write(it)) }
        prefs?.edit()?.putString("items", a.toString())?.apply()
    }

    private fun write(it: Item) = JSONObject().apply {
        val d = it.draft
        put("id", it.id); put("name", it.name); put("time", it.time)
        put("method", d.method); put("url", d.url); put("body", d.body); put("mime", d.mime); put("common", d.commonParams)
        put("headers", JSONArray().apply { d.headers.forEach { (k, v) -> put(JSONArray().put(k).put(v)) } })
        d.bytes?.let { b -> put("bytes", Base64.encodeToString(b, Base64.NO_WRAP)) }
    }

    private fun read(o: JSONObject): Item {
        val h = o.optJSONArray("headers") ?: JSONArray()
        val headers = (0 until h.length()).map { h.getJSONArray(it).let { p -> p.getString(0) to p.getString(1) } }.toMutableList()
        val draft = Draft(
            method = o.optString("method", "GET"),
            url = o.optString("url"),
            headers = headers,
            body = o.optString("body"),
            mime = o.optString("mime", Bodies.FORM),
            bytes = o.optString("bytes").takeIf { it.isNotEmpty() }?.let { Base64.decode(it, Base64.NO_WRAP) },
            commonParams = o.optBoolean("common", true),
        )
        return Item(o.getLong("id"), o.optString("name"), o.optLong("time"), draft)
    }
}
