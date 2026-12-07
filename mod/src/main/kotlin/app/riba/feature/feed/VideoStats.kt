package app.riba.feature.feed

import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Prefs
import app.riba.core.Reflect
import app.riba.feature.Feature
import app.riba.feature.details.SharePanel
import app.riba.feature.text.CommentCounts
import app.riba.hook.Hooks
import app.riba.ui.Glyph
import app.riba.ui.NumbersSheet
import app.riba.ui.Strings
import java.lang.reflect.Field

/**
 * "Boost numbers" in a video's share and long-press panel: the likes, comments,
 * saves and shares this phone shows for the post. Nothing is sent anywhere.
 *
 * The numbers are the post's AwemeStatistics fields (diggCount, commentCount,
 * collectCount, shareCount: real names), which every screen reads. They are set
 * on the post at hand when saved, and on every post with numbers set as feed
 * pages arrive (FeedItemList.getItems(), real name). The real ones are kept to
 * put back when a number is cleared.
 */
object VideoStats : Feature {
    override val id = "videostats"

    private const val AWEME = "com.ss.android.ugc.aweme.feed.model.Aweme"
    private const val STATS = "com.ss.android.ugc.aweme.feed.model.AwemeStatistics"
    private const val FEED_ITEM_LIST = "com.ss.android.ugc.aweme.feed.model.FeedItemList"
    /**
     * Every view model of a video's parts (likes, comments, saves, shares) builds
     * its state from the post in itemSync2StateAccept(state, params, list), and
     * AssemViewModel.setState(Function1) replaces it (real names).
     */
    private const val FEED_VM = "com.ss.android.ugc.aweme.feed.assem.base.FeedBaseViewModel"
    private const val ASSEM_VM = "com.bytedance.assem.arch.viewModel.AssemViewModel"

    /** The view models showing each post (by aid) and the params they got, to build their state again after a change. */
    private val shown = java.util.WeakHashMap<Any, Pair<String, Any>>()
    private var sync: java.lang.reflect.Method? = null
    private var setState: java.lang.reflect.Method? = null
    private lateinit var awemeType: Class<*>
    private val postField = java.util.concurrent.ConcurrentHashMap<Class<*>, java.util.Optional<Field>>()

    /** The numbers, by the letter they are kept under: likes, comments, saves, shares. */
    private val KINDS = listOf('L' to "diggCount", 'C' to "commentCount", 'S' to "collectCount", 'F' to "shareCount")

    private lateinit var statistics: Field
    private var fields: List<Pair<Char, Field>> = emptyList()
    private val real = java.util.WeakHashMap<Any, MutableMap<Field, Long>>()

    override fun wants(env: Env) = env.isMainProcess

    override fun install(env: Env): Boolean {
        val aweme = env.findClass(AWEME)
        val stats = env.findClass(STATS)
        if (aweme == null || stats == null) {
            Diary.w(id, "no Aweme or AwemeStatistics")
            return false
        }
        statistics = aweme.getDeclaredField("statistics").apply { isAccessible = true }
        awemeType = aweme
        fields = KINDS.mapNotNull { (kind, name) -> runCatching { kind to stats.getDeclaredField(name).apply { isAccessible = true } }.getOrNull() }
        env.findClass(FEED_ITEM_LIST)?.let { page ->
            Hooks.after(page.getDeclaredMethod("getItems")) { call ->
                if (!Prefs.hasCommentCounts) return@after
                (call.result as? List<*>)?.forEach { item -> if (item != null) runCatching { apply(item) } }
            }
        }
        // The parts of a video read the numbers once, when their view model builds its
        // state from the post: they are put in before, and the view model is remembered.
        val feedVm = env.findClass(FEED_VM)
        feedVm?.declaredMethods?.firstOrNull { it.name == "itemSync2StateAccept" && it.parameterTypes.size == 3 && it.parameterTypes[2] == List::class.java }?.let { m ->
            sync = m.apply { isAccessible = true }
            Hooks.before(m) { call -> seen(call.thisObject, call.args[1]) }
        }
        setState = env.findClass(ASSEM_VM)?.declaredMethods?.firstOrNull { it.name == "setState" && it.parameterTypes.size == 1 }?.apply { isAccessible = true }
        if (sync == null || setState == null) Diary.w(id, "no state sync (${sync != null}) or setState (${setState != null}): numbers show from the next time a video shows")
        SharePanel.add(SharePanel.Action("riba_boost_video", { it.boostVideo }, { Glyph.heart(it) }, "icon_heart") { activity, post ->
            val aid = Reflect.call(post, "getAid") as? String ?: return@Action
            val s = Strings.of(activity.resources)
            val stats = statistics.get(post)
            val labels = listOf(s.statLikes, s.statComments, s.statSaves, s.statShares)
            val now = fields.mapIndexed { i, (kind, field) ->
                labels[i] to (Prefs.commentCount(kind, aid) ?: stats?.let { real[it]?.get(field) ?: field.getLong(it) })?.toString().orEmpty()
            }
            NumbersSheet.show(activity, s.boostVideo, s.boostVideoNote, now, s.saveTitle) { typed ->
                typed.forEachIndexed { i, text ->
                    val kind = fields.getOrNull(i)?.first ?: return@forEachIndexed
                    val value = CommentCounts.parse(text)
                    val original = stats?.let { real[it]?.get(fields[i].second) ?: fields[i].second.getLong(it) }
                    // The real number typed back (or 0 or nothing) gives it back to TikTok.
                    Prefs.setCommentCount(kind, aid, value?.takeIf { it > 0 && it != original })
                }
                apply(post)
                refresh(Reflect.call(post, "getAid") as? String)
            }
        })
        Diary.i(id, "${fields.size} numbers")
        return true
    }

    /** A view model got [item] (a video's params, holding the post): the numbers go in first. */
    private fun seen(vm: Any?, item: Any?) {
        if (vm == null || item == null) return
        val post = if (awemeType.isInstance(item)) item else {
            // Which field of an item's class holds the post, looked up once per class (this runs on every bind).
            val field = postField.getOrPut(item.javaClass) {
                java.util.Optional.ofNullable(runCatching { Reflect.fieldOfType(item, awemeType) }.getOrNull())
            }.orElse(null) ?: return
            runCatching { field.get(item) }.getOrNull() ?: return
        }
        val aid = Reflect.call(post, "getAid") as? String ?: return
        synchronized(shown) { shown[vm] = aid to item }
        if (Prefs.hasCommentCounts || synchronized(real) { real.isNotEmpty() }) runCatching { apply(post) }
    }

    /** The view models showing [aid] build their state from the post again, so the new numbers show now. */
    private fun refresh(aid: String?) {
        aid ?: return
        val build = sync ?: return
        val set = setState ?: return
        val targets = synchronized(shown) { shown.entries.filter { it.value.first == aid }.map { it.key to it.value.second } }
        val function1 = set.parameterTypes[0]
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            var done = 0
            for ((vm, params) in targets) {
                val reduce = java.lang.reflect.Proxy.newProxyInstance(function1.classLoader, arrayOf(function1)) { proxy, method, args ->
                    when (method.name) {
                        "invoke" -> {
                            val state = args!![0]
                            runCatching { build.invoke(vm, state, params, null) }.getOrElse {
                                Diary.w(id, "could not rebuild ${vm.javaClass.simpleName}", it)
                                state
                            }
                        }
                        "equals" -> proxy === args?.firstOrNull()
                        "hashCode" -> System.identityHashCode(proxy)
                        else -> "riba numbers"
                    }
                }
                runCatching { set.invoke(vm, reduce); done++ }.onFailure { Diary.w(id, "could not refresh ${vm.javaClass.simpleName}", it) }
            }
            Diary.i(id, "$aid: $done of ${targets.size} view models refreshed")
        }
    }

    /** Puts the numbers set for [aweme] in its statistics, or the real ones back where none is set. */
    private fun apply(aweme: Any) {
        val aid = Reflect.call(aweme, "getAid") as? String ?: return
        val stats = statistics.get(aweme) ?: return
        synchronized(real) {
            for ((kind, field) in fields) {
                val set = Prefs.commentCount(kind, aid)
                val kept = real[stats]
                if (set == null) {
                    kept?.remove(field)?.let { field.setLong(stats, it) }
                    if (kept?.isEmpty() == true) real.remove(stats)
                    continue
                }
                if (kept?.containsKey(field) != true) real.getOrPut(stats) { HashMap() }[field] = field.getLong(stats)
                field.setLong(stats, set)
            }
        }
    }
}
