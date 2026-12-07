package app.riba.feature.links

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Prefs
import app.riba.feature.Feature
import app.riba.hook.HookCall
import app.riba.hook.Hooks
import app.riba.hook.MethodHook

/**
 * Links to other sites open in the phone's browser instead of TikTok's own.
 *
 * TikTok opens web pages in its in-app browser activities, handing them the
 * address as the intent's data, as a "url" extra, or inside a schema
 * ("sslocal://webview?url=…", Spark's "…?url=…") in the data or an extra.
 * Links from profiles open in SparkThirdActivity with only a "ContainerId":
 * the page's SparkThirdContext (real names: containerId, url) holds the
 * address, so every such context is remembered. TikTok's "leaving TikTok"
 * page (tiktoklinksafety.com/link/v2?target=…) is skipped for its target.
 * When one of them is about to start with an outside http(s) address, the
 * page goes to the browser and
 * the in-app one never starts. TikTok's own pages (help, policies, its CDN,
 * internal Lynx pages) stay in the app.
 */
object ExternalBrowser : Feature {
    override val id = "browser"

    private val IN_APP_BROWSERS = setOf(
        "com.ss.android.ugc.aweme.crossplatform.activity.CrossPlatformActivity",
        "com.ss.android.ugc.aweme.bullet.BulletContainerActivity",
        "com.ss.android.ugc.aweme.bullet.SingleTaskBulletContainerActivity",
        "com.bytedance.hybrid.spark.page.SparkActivity",
        "com.bytedance.hybrid.spark.third.container.SparkThirdActivity",
    )

    private const val THIRD_CONTEXT = "com.bytedance.hybrid.spark.third.router.SparkThirdContext"
    private val thirdContexts = java.util.Collections.synchronizedMap(java.util.WeakHashMap<Any, Boolean>())

    /** Extras that may hold the page's address or its schema, in the order they are trusted. */
    private val ADDRESS_EXTRAS = listOf("url", "uri", "schema", "spark_schema", "bundle_url", "target_url", "web_url", "link")

    /** TikTok and ByteDance hosts: these pages are part of the app. */
    private val OWN_DOMAINS = listOf(
        "tiktok.com", "tiktokv.com", "tiktokcdn.com", "tiktokcdn-us.com", "tiktokcdn-eu.com", "tiktok.us",
        "tiktokw.us", "byteoversea.com", "byteintl.com", "bytedance.com", "ibytedtos.com", "ibyteimg.com",
        "musical.ly", "tiktokshop.com", "tiktoklinksafety.com",
    )

    override fun wants(env: Env) = env.isMainProcess

    override fun install(env: Env): Boolean {
        val hook = object : MethodHook() {
            override fun before(call: HookCall) {
                if (!Prefs.externalBrowser) return
                val intent = call.args[0] as? Intent ?: return
                if (app.riba.BuildConfig.DEV) logStart(intent)
                if (intent.component?.className !in IN_APP_BROWSERS) return
                val uri = outsideAddress(intent) ?: return
                val context = call.thisObject as? Context ?: return
                val view = Intent(Intent.ACTION_VIEW, uri)
                    .addCategory(Intent.CATEGORY_BROWSABLE)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(view) }
                    .onSuccess {
                        call.result = null // the in-app browser does not start
                        Diary.i(id, "opened ${uri.host} in the browser")
                    }
                    .onFailure { Diary.w(id, "no browser for $uri", it) }
            }
        }
        var hooks = 0
        env.findClass(THIRD_CONTEXT)?.declaredConstructors?.forEach { c ->
            if (Hooks.after(c) { call -> call.thisObject?.let { thirdContexts[it] = true } } != null) hooks++
        }
        val fromActivity = Activity::class.java.getMethod("startActivityForResult", Intent::class.java, Int::class.javaPrimitiveType, Bundle::class.java)
        if (Hooks.hook(fromActivity, hook) != null) hooks++
        // Starts from non-activity contexts end in ContextImpl.startActivity(Intent, Bundle).
        env.base.javaClass.declaredMethods
            .firstOrNull { it.name == "startActivity" && it.parameterTypes.contentEquals(arrayOf(Intent::class.java, Bundle::class.java)) }
            ?.let { if (Hooks.hook(it, hook) != null) hooks++ }
        Diary.i(id, "$hooks hooks")
        return hooks > 0
    }

    private fun outsideAddress(intent: Intent): Uri? {
        val extras = runCatching { intent.extras }.getOrNull()
        (runCatching { extras?.get("ContainerId") }.getOrNull() as? String)?.let { containerId ->
            val context = synchronized(thirdContexts) { thirdContexts.keys.toList() }.lastOrNull { field(it, "containerId") == containerId }
            if (app.riba.BuildConfig.DEV) Diary.i(id, "container $containerId: ${context?.let { field(it, "url") }?.toString()?.take(200)}, no system browser: ${context?.let { field(it, "disableOpenInSystem") }}")
            if (context != null) {
                // disableOpenInSystem only hides TikTok's own "open in browser" item: the switch decides here.
                (field(context, "url") as? String)?.let { url ->
                    return address(url)?.let(::outside)
                }
            }
        }
        val candidates = sequence {
            intent.dataString?.let { yield(it) }
            for (key in ADDRESS_EXTRAS) (runCatching { extras?.get(key) }.getOrNull() as? String)?.let { yield(it) }
        }
        for (raw in candidates) {
            val uri = address(raw) ?: continue
            // The first address found is the page: TikTok's own stays in the app.
            return outside(uri)
        }
        return null
    }

    /** Parameters of TikTok's "leaving TikTok" redirect pages that hold the outside address. */
    private val REDIRECT_PARAMS = listOf("target", "url", "link", "u", "redirect_url")

    /**
     * The outside address [uri] leads to: itself, or for one of TikTok's own
     * redirect pages the outside address it carries; null for TikTok's own pages.
     */
    private fun outside(uri: Uri): Uri? {
        if (!own(uri)) return uri
        if (uri.isOpaque) return null
        for (p in REDIRECT_PARAMS) {
            val inner = runCatching { uri.getQueryParameter(p) }.getOrNull() ?: continue
            val target = runCatching { Uri.parse(inner) }.getOrNull() ?: continue
            if ((target.scheme == "http" || target.scheme == "https") && !own(target)) return target
        }
        return null
    }

    private fun own(uri: Uri): Boolean {
        val host = uri.host?.lowercase() ?: return true
        return OWN_DOMAINS.any { host == it || host.endsWith(".$it") }
    }

    private fun field(o: Any, name: String): Any? = runCatching { o.javaClass.getField(name).get(o) }.getOrNull()

    /** An http(s) address, given as is or as a schema's "url" parameter. */
    private fun address(raw: String): Uri? {
        // Some addresses come HTML-escaped ("&amp;" between parameters).
        val uri = runCatching { Uri.parse(raw.replace("&amp;", "&")) }.getOrNull() ?: return null
        if (uri.scheme == "http" || uri.scheme == "https") return uri.takeIf { it.host != null }
        if (uri.isOpaque) return null
        val inner = runCatching { uri.getQueryParameter("url") }.getOrNull() ?: return null
        return runCatching { Uri.parse(inner) }.getOrNull()?.takeIf { (it.scheme == "http" || it.scheme == "https") && it.host != null }
    }

    /** Dev builds: which page TikTok starts and with what, to see how links travel. */
    private fun logStart(intent: Intent) {
        val cls = intent.component?.className ?: return
        if (listOf("Spark", "Web", "Hybrid", "Bullet", "CrossPlatform", "Browser").none { cls.contains(it) }) return
        val extras = runCatching { intent.extras?.let { b -> b.keySet().joinToString { k -> "$k=" + runCatching { b.get(k) }.getOrNull().toString().take(160) } } }.getOrNull()
        Diary.i(id, "start $cls data=${intent.dataString?.take(200)} extras={$extras}")
    }
}
