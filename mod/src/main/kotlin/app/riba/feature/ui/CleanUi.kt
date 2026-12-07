package app.riba.feature.ui

import android.content.Context
import android.view.View
import android.view.ViewGroup
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Prefs
import app.riba.feature.Feature
import app.riba.hook.Hooks
import java.lang.reflect.Field

/**
 * Takes clutter out of TikTok's interface, each piece with its own switch:
 *  - the LIVE button at the top of the feed: TikTok asks each toolbar icon's
 *    generator enabled() before adding it; LiveIconGenerator answers no;
 *  - the Shop tabs (bottom bar and top bar, in regions that have them): their
 *    tab protocols answer enable() no, so TikTok never adds them;
 *  - the "Interesting / Not interested" bar under videos and the feed's survey
 *    bar: their feed triggers answer no (see FeedTriggers);
 *  - hint bubbles ("Try adding a sticker" and the like): TUX tooltips are not
 *    shown (TuxTooltipPopupWindow.show()). TikTok also builds small menus on the
 *    same window, such as the sort menu under the profile's Videos tab; those
 *    have several tappable rows and are let through (see [isMenu]).
 * All are real class and method names. The Shop and LIVE switches apply when
 * the home screen is built, so after a restart.
 */
object CleanUi : Feature {
    override val id = "ui"

    private const val LIVE_ICON = "com.bytedance.tiktok.homepage.mainfragment.toolbar.LiveIconGenerator"
    private val SHOP_TABS = listOf(
        "com.ss.android.ugc.aweme.ecommerce.mall.ShopBottomTabProtocol",
        "com.ss.android.ugc.aweme.ecommerce.mall.ShopTopTabProtocol",
    )
    /** The "Interesting / Not interested" bar under a video, and the feed's survey bar. */
    private val SURVEYS = listOf(
        "com.ss.android.ugc.aweme.feed.assem.earlyfeedback.EarlyFeedbackButtonTrigger",
        "com.ss.android.ugc.feed.platform.cell.interact.bottom.bar.BottomSurveyAssemTrigger",
    )
    private const val TOOLTIP = "com.bytedance.tux.tooltip.popup.TuxTooltipPopupWindow"

    override fun wants(env: Env) = env.isMainProcess

    override fun install(env: Env): Boolean {
        val done = mutableListOf<String>()

        env.findClass(LIVE_ICON)?.let { cls ->
            runCatching { cls.getDeclaredMethod("enabled") }.getOrNull()?.let { m ->
                Hooks.before(m) { call -> if (Prefs.hideLiveButton) call.result = false }?.let { done += "live" }
            }
        }
        for (name in SHOP_TABS) {
            val m = env.findClass(name)?.let { runCatching { it.getDeclaredMethod("enable") }.getOrNull() } ?: continue
            Hooks.before(m) { call -> if (Prefs.hideShop) call.result = false }?.let { done += name.substringAfterLast('.') }
        }
        env.findClass(TOOLTIP)?.let { cls ->
            val views = contentFields(cls)
            if (views == null) Diary.w(id, "tooltip settings not found, menus on tooltips stay hidden with hints")
            runCatching { cls.getDeclaredMethod("show") }.getOrNull()?.let { m ->
                Hooks.before(m) { call ->
                    if (Prefs.hideHints && !isMenu(call.thisObject, views)) call.result = null
                }?.let { done += "tooltips" }
            }
        }

        if (FeedTriggers.hide(env, SURVEYS) { Prefs.hideSurveys } > 0) done += "surveys"

        if (done.isEmpty()) Diary.w(id, "nothing to hide in this TikTok")
        else Diary.i(id, done.joinToString())
        return done.isNotEmpty()
    }

    /**
     * The window keeps its settings in the object its constructor takes after the
     * Context; the content and the anchor are View fields there. Returns the field
     * holding that object and its View fields, or null if the shape is different.
     */
    private fun contentFields(window: Class<*>): Pair<Field, List<Field>>? {
        val configType = window.declaredConstructors.firstNotNullOfOrNull { c ->
            c.parameterTypes.takeIf { it.size == 2 && it[0] == Context::class.java }?.get(1)
        } ?: return null
        val config = window.declaredFields.firstOrNull { it.type == configType } ?: return null
        val views = configType.declaredFields.filter { View::class.java.isAssignableFrom(it.type) }
        if (views.isEmpty()) return null
        config.isAccessible = true
        views.forEach { it.isAccessible = true }
        return config to views
    }

    /**
     * A menu, not a hint: its content (a View of the settings not yet on screen,
     * unlike the anchor) has at least two tappable views. A hint is one text,
     * sometimes with a close button.
     */
    private fun isMenu(window: Any?, fields: Pair<Field, List<Field>>?): Boolean {
        if (window == null || fields == null) return false
        return runCatching {
            val config = fields.first.get(window) ?: return false
            fields.second.any { f ->
                val v = f.get(config) as? View
                v != null && !v.isAttachedToWindow && tappable(v, 2) >= 2
            }
        }.getOrDefault(false)
    }

    /** Tappable views in this tree, counting up to [enough]. */
    private fun tappable(v: View, enough: Int): Int {
        var n = if (v.hasOnClickListeners() || v.isClickable) 1 else 0
        if (v is ViewGroup) for (i in 0 until v.childCount) {
            if (n >= enough) break
            n += tappable(v.getChildAt(i), enough - n)
        }
        return n
    }
}
