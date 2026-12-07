package app.riba.feature.save

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Reflect
import app.riba.feature.Feature
import app.riba.hook.Hooks
import app.riba.ui.Glyph
import app.riba.ui.Strings

/**
 * A download button on TikTok's enlarged profile photo (a long press on an
 * avatar in a profile). The screen is TikTok's EnlargeAvatarActivity (or its
 * newer EnlargeAvatarOptActivity); the profile's User comes in its intent as
 * "user_key". The button sits opposite TikTok's close button and saves the
 * largest picture the User carries.
 */
object AvatarSave : Feature {
    override val id = "avatar"

    private val SCREENS = listOf(
        "com.ss.android.ugc.profile.business.ur.enlarge.EnlargeAvatarActivity",
        "com.ss.android.ugc.profile.business.ur.enlarge.EnlargeAvatarOptActivity",
    )
    private const val TAG = "riba_avatar_save"
    private const val TUX_ICON = "com.bytedance.tux.icon.TuxIconView"

    override fun wants(env: Env) = env.isMainProcess

    override fun install(env: Env): Boolean {
        val hooked = SCREENS.mapNotNull(env::findClass).count { screen ->
            val onCreate = runCatching { screen.getDeclaredMethod("onCreate", Bundle::class.java) }.getOrNull() ?: return@count false
            Hooks.after(onCreate) { call ->
                val activity = call.thisObject as? Activity ?: return@after
                runCatching { addButton(activity) }.onFailure { Diary.e(id, "could not add the button", it) }
            } != null
        }
        if (hooked == 0) Diary.w(id, "no enlarged avatar screen")
        return hooked > 0
    }

    /** The User's avatar, largest first. */
    private fun urls(user: Any): List<String> =
        listOf("getAvatarLarger", "getAvatar300", "getAvatarMedium", "getAvatarThumb")
            .flatMap { (Reflect.call(Reflect.call(user, it), "getUrlList") as? List<*>).orEmpty() }
            .filterIsInstance<String>().filter { it.startsWith("http") }.distinct()

    private fun addButton(activity: Activity) {
        val user = activity.intent?.getSerializableExtra("user_key") ?: return
        val urls = urls(user)
        if (urls.isEmpty()) return
        val content = activity.findViewById<ViewGroup>(android.R.id.content) as? FrameLayout ?: return
        if (content.findViewWithTag<View>(TAG) != null) return
        val name = Reflect.call(user, "getUniqueId") as? String ?: Reflect.call(user, "getUid") as? String ?: "user"
        val strings = Strings.of(activity.resources)
        val button = ImageView(activity).apply {
            tag = TAG
            setImageDrawable(Glyph.download(0xFFFFFFFF.toInt()))
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = strings.saveAvatar
            visibility = View.INVISIBLE
            setOnClickListener { Saver.saveUrls(activity, urls, "avatar_$name", Saver.Kind.IMAGE, strings.savedAvatar) }
        }
        content.addView(button, FrameLayout.LayoutParams(1, 1, Gravity.TOP or Gravity.START))
        // A mirror of TikTok's close button: same size and height, as far from the right edge
        // as it is from the left. It is the TUX icon nearest the top-left corner.
        content.viewTreeObserver.addOnGlobalLayoutListener(object : android.view.ViewTreeObserver.OnGlobalLayoutListener {
            override fun onGlobalLayout() {
                val close = closeButton(content) ?: return
                val at = IntArray(2).also(close::getLocationInWindow)
                val root = IntArray(2).also(content::getLocationInWindow)
                val lp = button.layoutParams as FrameLayout.LayoutParams
                val left = content.width - (at[0] - root[0]) - close.width
                val top = at[1] - root[1]
                if (lp.width != close.width || lp.leftMargin != left || lp.topMargin != top) {
                    lp.width = close.width
                    lp.height = close.height
                    lp.leftMargin = left
                    lp.topMargin = top
                    button.setPadding(close.paddingLeft, close.paddingTop, close.paddingRight, close.paddingBottom)
                    button.layoutParams = lp
                }
                button.visibility = View.VISIBLE
            }
        })
    }

    /** TikTok's close button: the TUX icon closest to the top-left corner of the screen. */
    private fun closeButton(root: ViewGroup): View? {
        var best: View? = null
        var bestScore = Int.MAX_VALUE
        val at = IntArray(2)
        fun walk(v: View) {
            if (v.tag == TAG || v.visibility != View.VISIBLE) return
            if (v.javaClass.name == TUX_ICON && v.width > 0) {
                v.getLocationInWindow(at)
                val score = at[0] + at[1]
                if (at[0] < root.width / 3 && score < bestScore) { best = v; bestScore = score }
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
        return best
    }
}
