package app.riba.testtools

import app.riba.Riba
import app.riba.core.Diary
import org.json.JSONObject
import java.lang.reflect.Field
import java.lang.reflect.Modifier
import java.lang.reflect.ParameterizedType
import java.lang.reflect.Type

/**
 * TikTok's APIs as its retrofit interfaces declare them: the list the patcher
 * wrote to assets/riba/apis.json (see the patcher's ApiCatalog), read once.
 */
object Apis {
    class Param(val kind: String, val name: String?, val type: String)

    class Api(
        val owner: String,
        val method: String,
        val verb: String,
        val path: String,
        val encoding: String?,
        val headers: List<String>,
        val params: List<Param>,
        val returns: String,
        val model: String?,
    ) {
        val absolute get() = path.startsWith("http")
        val shortOwner get() = owner.substringAfterLast('.')
        fun matches(p: String): Boolean = !absolute && path.isNotEmpty() && pathPattern.matches(p)
        private val pathPattern by lazy {
            Regex("^/?" + path.trimStart('/').split(Regex("\\{[^}]+\\}")).joinToString("[^/]+") { Regex.escape(it) } + "/?$")
        }
    }

    /** What each parameter kind means, for the screens. */
    val KINDS = mapOf(
        "query" to "query", "querymap" to "query (map)", "field" to "поле формы", "fieldmap" to "поля формы (map)",
        "path" to "часть пути", "header" to "заголовок", "headerlist" to "заголовки (list)", "body" to "тело",
        "part" to "часть multipart", "partmap" to "части multipart (map)", "url" to "адрес (@Url)",
        "maxlength" to "макс. длина", "commonparam" to "common params", "extra" to "extra info",
        "continuation" to "suspend", "other" to "?",
    )

    @Volatile private var loaded: List<Api>? = null
    @Volatile var tiktokVersion: String? = null
        private set
    @Volatile var problem: String? = null
        private set
    /** "Class#field" holding the security SDK's Java signer, found by the patcher. */
    @Volatile var signer: String? = null
        private set

    fun all(): List<Api> {
        loaded?.let { return it }
        synchronized(this) {
            loaded?.let { return it }
            val list = runCatching {
                val text = Riba.env.base.assets.open("riba/apis.json").use { it.readBytes().toString(Charsets.UTF_8) }
                val root = JSONObject(text)
                tiktokVersion = root.optString("tiktok")
                signer = root.optString("signer").ifEmpty { null }
                val apis = root.getJSONArray("apis")
                (0 until apis.length()).map { i ->
                    val o = apis.getJSONObject(i)
                    val a = o.optJSONArray("a")
                    val hd = o.optJSONArray("hd")
                    Api(
                        owner = o.getString("c"),
                        method = o.getString("m"),
                        verb = o.getString("h"),
                        path = o.optString("p"),
                        encoding = o.optString("e").ifEmpty { null },
                        headers = if (hd == null) emptyList() else (0 until hd.length()).map { hd.getString(it) },
                        params = if (a == null) emptyList() else (0 until a.length()).map { j ->
                            val p = a.getJSONObject(j)
                            Param(p.getString("k"), p.optString("n").ifEmpty { null }, p.optString("t"))
                        },
                        returns = o.optString("r"),
                        model = o.optString("o").ifEmpty { null },
                    )
                }
                    // By path; methods whose address comes from a @Url parameter (no path) last.
                    .sortedWith(compareBy<Api>({ it.path.isEmpty() }, { it.path }, { it.owner }, { it.method }))
            }.getOrElse {
                problem = "Нет списка API (assets/riba/apis.json): APK собран не патчером ветки testtools? $it"
                Diary.e("testtools", "api list", it)
                emptyList()
            }
            loaded = list
            return list
        }
    }

    /** The declared APIs a request's path is, most specific (fewest {blocks}) first. */
    fun forPath(path: String): List<Api> = all().filter { it.matches(path) }.sortedBy { it.path.count { c -> c == '{' } }

    /** The host TikTok sends most of its API calls to, as seen in the monitor; else a usual one. */
    fun preferredHost(): String {
        val seen = NetLog.snapshot().filter { it.path.startsWith("/aweme/") || it.path.startsWith("/tiktok/") }
            .groupingBy { "${it.uri.scheme}://${it.uri.encodedAuthority}" }.eachCount()
        return seen.maxByOrNull { it.value }?.key ?: "https://api16-normal-c-useast1a.tiktokv.com"
    }

    /**
     * The fields of an answer's model, as Gson reads them: the JSON name from
     * the field's @SerializedName (obfuscated: the annotation with value() and
     * alternate()), else the field's own name; superclasses included.
     */
    class ModelField(val json: String, val field: String, val type: String, val nested: String?)

    fun model(className: String): List<ModelField>? {
        val cls = runCatching { Class.forName(className, false, Riba.env.classLoader) }.getOrNull() ?: return null
        val out = mutableListOf<ModelField>()
        var c: Class<*>? = cls
        while (c != null && c != Any::class.java) {
            for (f in c.declaredFields) {
                if (Modifier.isStatic(f.modifiers) || Modifier.isTransient(f.modifiers)) continue
                out += ModelField(jsonName(f), f.name, typeName(f.genericType), nestedModel(f.genericType))
            }
            c = c.superclass
        }
        return out
    }

    private fun jsonName(f: Field): String = f.annotations.firstNotNullOfOrNull { a ->
        val type = a.annotationClass.java
        val value = runCatching { type.getMethod("value") }.getOrNull()?.takeIf { it.returnType == String::class.java } ?: return@firstNotNullOfOrNull null
        if (runCatching { type.getMethod("alternate") }.isFailure) return@firstNotNullOfOrNull null
        value.invoke(a) as? String
    } ?: f.name

    private fun typeName(t: Type): String = when (t) {
        is Class<*> -> if (t.isArray) typeName(t.componentType!!) + "[]" else t.name.removePrefix("java.lang.").removePrefix("java.util.")
        is ParameterizedType -> typeName(t.rawType) + t.actualTypeArguments.joinToString(", ", "<", ">") { typeName(it) }
        else -> t.toString()
    }

    /** The model class inside a field's type (itself, or the element of a List/Map), when it is not a JDK type. */
    private fun nestedModel(t: Type): String? {
        val classes = mutableListOf<Class<*>>()
        fun walk(x: Type) {
            when (x) {
                is Class<*> -> classes += if (x.isArray) x.componentType!! else x
                is ParameterizedType -> x.actualTypeArguments.forEach(::walk)
            }
        }
        walk(t)
        return classes.lastOrNull { !it.isPrimitive && !it.name.startsWith("java.") && !it.name.startsWith("kotlin.") && !it.name.startsWith("android.") }?.name
    }
}
