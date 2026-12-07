package app.riba.feature.feed

import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Prefs
import app.riba.core.Reflect
import app.riba.feature.Feature
import app.riba.hook.Hooks

/**
 * Feed videos always play in the best quality they come in.
 *
 * Each post's Video lists the encodings the server offers (getBitRate(): one
 * per quality "gear", with its bitrate and address). TikTok's player picks one
 * for the network and the screen, usually a lower one. As each feed page is
 * read (FeedItemList.getItems()), the list is cut down to its best entry, so
 * whatever the player decides, it plays that. HDR encodings are passed over
 * when an SDR one exists: most phones show them washed out.
 */
object MaxQuality : Feature {
    override val id = "quality"

    private const val FEED_ITEM_LIST = "com.ss.android.ugc.aweme.feed.model.FeedItemList"

    override fun wants(env: Env) = env.isMainProcess

    override fun install(env: Env): Boolean {
        val page = env.findClass(FEED_ITEM_LIST) ?: return false
        return Hooks.after(page.getDeclaredMethod("getItems")) { call ->
            if (!Prefs.maxQuality) return@after
            val items = call.result as? List<*> ?: return@after
            var raised = 0
            for (aweme in items) if (aweme != null && runCatching { best(aweme) }.getOrDefault(false)) raised++
            if (raised > 0) Diary.i(id, "best quality for $raised video(s)")
        } != null
    }

    /** Leaves only the best encoding of [aweme]'s video; true if it changed anything. */
    private fun best(aweme: Any): Boolean {
        val video = Reflect.call(aweme, "getVideo") ?: return false
        val rates = (Reflect.call(video, "getBitRate") as? List<*>)?.filterNotNull() ?: return false
        if (rates.size < 2) return false
        val sdr = rates.filter { ((Reflect.call(it, "getHdrType") as? Int) ?: 0) == 0 }.ifEmpty { rates }
        val top = sdr.maxWithOrNull(compareBy<Any>({ pixels(it) }, { (Reflect.call(it, "getBitRate") as? Int) ?: 0 })) ?: return false
        video.javaClass.getMethod("setBitRate", List::class.java).invoke(video, arrayListOf(top))
        return true
    }

    private fun pixels(rate: Any): Long {
        val addr = Reflect.call(rate, "getPlayAddr") ?: return 0
        val w = (Reflect.call(addr, "getWidth") as? Int) ?: 0
        val h = (Reflect.call(addr, "getHeight") as? Int) ?: 0
        return w.toLong() * h
    }
}
