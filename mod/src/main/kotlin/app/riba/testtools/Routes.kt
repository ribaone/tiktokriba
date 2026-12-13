package app.riba.testtools

import android.app.Activity
import app.riba.Riba
import app.riba.core.Diary

/**
 * TikTok's internal router (bytedance SmartRouter, real names): every screen
 * or action it can open by an address like "//aweme/landscape". The table
 * comes from the generated mapping classes, filled the way the router fills
 * its own; opening goes through SmartRouter.buildRoute(context, url).open(),
 * as TikTok's own code does, with the router's interceptors (login and so on).
 */
object Routes {
    private const val TAG = "testtools"
    private const val ROUTER = "com.bytedance.router.SmartRouter"
    /** The generated tables: the app's own and the one for links from outside. */
    private val MAPPINGS = listOf(
        "com.bytedance.router.mapping.SmartRouter\$\$Mapping" to false,
        "com.bytedance.router.mapping.ExternalSmartRouter\$\$Mapping" to true,
    )

    enum class Kind(val label: String) {
        ACTIVITY("экран"), FRAGMENT("фрагмент"), PAGE("страница"), ACTION("действие"), OTHER("другое")
    }

    class Route(
        val url: String,
        val target: String,
        val external: Boolean,
        val interceptors: List<String>,
    ) {
        val shortTarget get() = target.substringAfterLast('.')
        val kind
            get() = when {
                shortTarget.endsWith("Activity") || shortTarget.endsWith("Acticity") -> Kind.ACTIVITY
                shortTarget.endsWith("Fragment") || shortTarget.endsWith("Sheet") || shortTarget.endsWith("Dialog") -> Kind.FRAGMENT
                shortTarget.endsWith("Page") -> Kind.PAGE
                shortTarget.contains("RouteAction") || shortTarget.endsWith("Router") || shortTarget.endsWith("Action") -> Kind.ACTION
                else -> Kind.OTHER
            }
        val debug get() = DEBUG.containsMatchIn(url) || DEBUG.containsMatchIn(target)
        /** Might change the account, spend money or tell others something: opened only on purpose. */
        val risky get() = RISKY.containsMatchIn(url) || RISKY.containsMatchIn(shortTarget)
    }

    private val DEBUG = Regex("debug|demo|_test|test_|internal|sandbox|monitor", RegexOption.IGNORE_CASE)
    private val RISKY = Regex(
        "logout|log_out|delete|deleted|unbind|remove|close|send|share_message|pay|checkout|order|bnpl|giftcard|recharge|" +
            "confirm|sign_agreement|accept|invite|kyc|verify|passkey|pin|2sv|two_step|device_approval|authorize|publish|post_|create|" +
            "report|unsubscribe|session_complete|relaunch",
        RegexOption.IGNORE_CASE,
    )

    @Volatile private var loaded: List<Route>? = null
    @Volatile var problem: String? = null
        private set

    fun all(): List<Route> {
        loaded?.let { return it }
        synchronized(this) {
            loaded?.let { return it }
            val loader = Riba.env.classLoader
            val routes = LinkedHashMap<String, Route>()
            val failures = mutableListOf<String>()
            for ((name, external) in MAPPINGS) {
                runCatching {
                    val mapping = Class.forName(name, true, loader).getDeclaredConstructor().newInstance()
                    val table = HashMap<String, String>()
                    mapping.javaClass.getMethod("init", Map::class.java).invoke(mapping, table)
                    val interceptors = HashMap<String, List<String>>()
                    runCatching { mapping.javaClass.getMethod("initInterceptorMap", Map::class.java).invoke(mapping, interceptors) }
                    for ((url, target) in table) {
                        if (url in routes) continue
                        routes[url] = Route(url, target, external, interceptors[url].orEmpty())
                    }
                }.onFailure {
                    failures += "${name.substringAfterLast('.')}: $it"
                    Diary.e(TAG, "routes $name", it)
                }
            }
            problem = if (routes.isEmpty()) "Таблица роутера не прочиталась. ${failures.joinToString("; ")}" else null
            return routes.values.sortedBy { it.url.removePrefix("aweme:").trimStart('/') }.also { loaded = it }
        }
    }

    /** Whether the router knows the address (its own check, before interceptors). */
    fun canOpen(url: String): Boolean? = runCatching {
        Class.forName(ROUTER, false, Riba.env.classLoader).getMethod("canOpen", String::class.java).invoke(null, url) as Boolean
    }.getOrNull()

    /** Opens [url] from [activity] through TikTok's router. Returns an error, or null when handed over. */
    fun open(activity: Activity, url: String): String? = runCatching {
        val router = Class.forName(ROUTER, false, Riba.env.classLoader)
        val route = router.getMethod("buildRoute", android.content.Context::class.java, String::class.java).invoke(null, activity, url)
            ?: return "buildRoute ничего не вернул"
        route.javaClass.getMethod("open").invoke(route)
        Diary.i(TAG, "route opened: $url")
        null
    }.getOrElse {
        val cause = (it as? java.lang.reflect.InvocationTargetException)?.targetException ?: it
        Diary.e(TAG, "route $url", cause)
        cause.toString()
    }
}
