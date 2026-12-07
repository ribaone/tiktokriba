package app.riba.feature.feed

import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Prefs
import app.riba.feature.Feature
import app.riba.hook.Hooks

/**
 * The ads that come before the feed: the full-screen splash ad at a cold
 * start, and its TopView, the same ad put in as the first video of For You.
 * Neither goes through a feed page, so FeedFilter never sees them.
 *
 * Both are TikTok's ISplashAdService (real name):
 *  - the call that shows a splash ad and answers whether it did, its only
 *    one-argument method returning boolean: answered "no" without showing one,
 *    TikTok carries on as on a start without an ad;
 *  - the TopView post by id, its only (String) -> Aweme: answered null, TikTok
 *    gives up the insert by itself ("topView insert failed, aweme null").
 * With "Remove ads" off both run as usual.
 */
object SplashAds : Feature {
    override val id = "splash"

    private const val SERVICE = "com.bytedance.ies.ugc.aweme.commercialize.splash.service.ISplashAdService"
    private const val IMPL = "com.bytedance.ies.ugc.aweme.commercialize.splash.core.SplashAdServiceImpl"
    private const val AWEME = "com.ss.android.ugc.aweme.feed.model.Aweme"

    override fun wants(env: Env) = env.isMainProcess

    override fun install(env: Env): Boolean {
        val service = env.findClass(SERVICE)
        val impl = env.findClass(IMPL)
        val aweme = env.findClass(AWEME)
        if (service == null || impl == null || aweme == null) {
            Diary.w(id, "no splash ad service")
            return false
        }
        val show = service.declaredMethods.filter {
            it.returnType == java.lang.Boolean.TYPE && it.parameterTypes.size == 1 && !it.parameterTypes[0].isPrimitive &&
                !it.parameterTypes[0].name.startsWith("java.") && !it.parameterTypes[0].name.startsWith("android.")
        }
        val topView = service.declaredMethods.filter { it.returnType == aweme && it.parameterTypes.contentEquals(arrayOf(String::class.java)) }
        if (show.size != 1 || topView.size != 1) {
            Diary.w(id, "splash service changed: ${show.size} show, ${topView.size} topview methods")
            return false
        }
        val showImpl = impl.getDeclaredMethod(show[0].name, *show[0].parameterTypes)
        val topViewImpl = impl.getDeclaredMethod(topView[0].name, *topView[0].parameterTypes)
        val a = Hooks.before(showImpl) { call ->
            if (!Prefs.noAds) return@before
            call.result = false
            Diary.i(id, "splash ad skipped")
        }
        val b = Hooks.before(topViewImpl) { call ->
            if (!Prefs.noAds) return@before
            call.result = null
            Diary.i(id, "TopView ad ${call.args[0]} not put in the feed")
        }
        return a != null && b != null
    }
}
