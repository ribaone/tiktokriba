package app.riba.feature.feed

import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Prefs
import app.riba.core.Reflect
import app.riba.feature.Feature
import app.riba.hook.Hooks
import java.util.Locale

/**
 * What the feed shows: ads out, and whatever the filters say.
 *
 * Every feed page arrives as a FeedItemList and every post describes itself
 * through real (unobfuscated) getters on Aweme. Posts are taken out where the
 * page is read, FeedItemList.getItems(), so no screen that shows a feed ever
 * sees them (the splash ad and its TopView never come in a page: see SplashAds):
 *  - ads: isAd();
 *  - LIVE: getLiveId() / getRoomFeedCellStruct();
 *  - photo posts: getImageInfos() / getPhotoModeImageInfo();
 *  - stories: getStory();
 *  - paid content and series: isPaidContent() / isSubOnlyVideo() / a filled-in getMPaidContentInfo();
 *  - words: getDesc() (hashtags included, they are in the description);
 *  - too few likes or views: getStatistics().getDiggCount() / getPlayCount();
 *  - too old: getCreateTime().
 */
object FeedFilter : Feature {
    override val id = "feed"

    private const val FEED_ITEM_LIST = "com.ss.android.ugc.aweme.feed.model.FeedItemList"

    override fun wants(env: Env) = env.isMainProcess

    override fun install(env: Env): Boolean {
        val page = env.findClass(FEED_ITEM_LIST) ?: run {
            Diary.w(id, "no $FEED_ITEM_LIST in this TikTok")
            return false
        }
        return Hooks.after(page.getDeclaredMethod("getItems")) { call ->
            val items = call.result as? List<*> ?: return@after
            val rules = Rules.now()
            if (!rules.any) return@after
            val reasons = items.map { rules.reason(it) }
            if (reasons.all { it == null }) return@after
            val kept = ArrayList<Any?>(items.size)
            items.forEachIndexed { i, item -> if (reasons[i] == null) kept += item }
            // An empty page reads to TikTok as a broken feed ("Something went wrong"):
            // keep the last post that is only filtered, never an ad.
            if (kept.isEmpty()) items.indices.lastOrNull { reasons[it] != "ad" }?.let { kept += items[it] }
            // Keep the page itself consistent (size(), later reads) with what we return.
            call.thisObject?.let { Reflect.field(it, "items")?.set(it, kept) }
            call.result = kept
            Diary.i(id, "hid ${items.size - kept.size}: " + reasons.filterNotNull().groupingBy { it }.eachCount())
        } != null
    }

    private class Rules(
        val ads: Boolean,
        val live: Boolean,
        val photos: Boolean,
        val stories: Boolean,
        val paid: Boolean,
        val words: List<String>,
        val minLikes: Long,
        val minViews: Long,
        val maxAgeDays: Int,
    ) {
        val any = ads || live || photos || stories || paid || words.isNotEmpty() || minLikes > 0 || minViews > 0 || maxAgeDays > 0

        fun reason(aweme: Any?): String? {
            aweme ?: return null
            return when {
                ads && Reflect.call(aweme, "isAd") == true -> "ad"
                live && isLive(aweme) -> "live"
                photos && isPhoto(aweme) -> "photo"
                stories && Reflect.call(aweme, "getStory") != null -> "story"
                paid && isPaid(aweme) -> "paid"
                words.isNotEmpty() && hasWord(aweme) -> "words"
                minLikes > 0 && likes(aweme)?.let { it < minLikes } == true -> "likes"
                minViews > 0 && views(aweme)?.let { it < minViews } == true -> "views"
                maxAgeDays > 0 && ageDays(aweme)?.let { it > maxAgeDays } == true -> "old"
                else -> null
            }
        }

        private fun isLive(a: Any) =
            ((Reflect.call(a, "getLiveId") as? Long) ?: 0L) != 0L || Reflect.call(a, "getRoomFeedCellStruct") != null

        private fun isPhoto(a: Any) =
            !(Reflect.call(a, "getImageInfos") as? List<*>).isNullOrEmpty() || Reflect.call(a, "getPhotoModeImageInfo") != null

        /**
         * Every post carries a PaidContentInfo; for an ordinary one it is empty.
         * A paid one belongs to a paid collection, has a price, or is a mini-drama episode.
         */
        private fun isPaid(a: Any): Boolean {
            if (Reflect.call(a, "isPaidContent") == true || Reflect.call(a, "isSubOnlyVideo") == true) return true
            val info = Reflect.call(a, "getMPaidContentInfo") ?: return false
            fun value(name: String) = runCatching { Reflect.field(info, name)?.get(info) }.getOrNull()
            return ((value("paidCollectionId") as? Long) ?: 0L) != 0L ||
                value("price") != null || value("singleVideoPrice") != null ||
                value("miniDramaInfo") != null || value("paidContentMiniDramaInfo") != null
        }

        private fun hasWord(a: Any): Boolean {
            val desc = (Reflect.call(a, "getDesc") as? String)?.lowercase(Locale.ROOT) ?: return false
            return words.any { desc.contains(it) }
        }

        private fun likes(a: Any): Long? = Reflect.call(Reflect.call(a, "getStatistics"), "getDiggCount") as? Long

        private fun views(a: Any): Long? = Reflect.call(Reflect.call(a, "getStatistics"), "getPlayCount") as? Long

        /** Whole days since the post was published, or null when TikTok didn't say. */
        private fun ageDays(a: Any): Long? {
            val created = (Reflect.call(a, "getCreateTime") as? Long)?.takeIf { it > 0 } ?: return null
            return (System.currentTimeMillis() / 1000 - created) / 86_400
        }

        companion object {
            fun now() = Rules(
                ads = Prefs.noAds,
                live = Prefs.hideLive,
                photos = Prefs.hidePhotos,
                stories = Prefs.hideStories,
                paid = Prefs.hidePaid,
                words = Prefs.filterWords.map { it.trim().lowercase(Locale.ROOT) }.filter { it.isNotEmpty() },
                minLikes = Prefs.minLikes,
                minViews = Prefs.minViews,
                maxAgeDays = Prefs.maxAgeDays,
            )
        }
    }
}
