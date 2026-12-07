package app.riba.feature.feed

import android.view.View
import android.view.ViewGroup
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Prefs
import app.riba.feature.Feature
import app.riba.hook.Hooks

/**
 * A tap on the author's avatar in the feed opens the profile, also when the
 * author has a story.
 *
 * The story ring around an avatar (anchor "story.ring") takes taps itself in
 * onInterceptTouchEvent while a story is there and opens the story, so the
 * avatar under it never gets them. For the feed's avatar (the ring holds a
 * view "user_avatar") the ring lets taps through, and the avatar opens the
 * profile as it does without a story. Rings elsewhere (the stories row in
 * Inbox, profiles) keep opening stories.
 */
object AvatarProfile : Feature {
    override val id = "avatarprofile"

    private const val FEED_AVATAR = "user_avatar"

    override fun wants(env: Env) = env.isMainProcess

    override fun install(env: Env): Boolean {
        val ring = env.target.anchor("story.ring")?.let(env::findClass)
        val intercept = ring?.declaredMethods?.firstOrNull { it.name == "onInterceptTouchEvent" }
        if (intercept == null) {
            Diary.w(id, "no story ring (anchor story.ring)")
            return false
        }
        val hooked = Hooks.before(intercept) { call ->
            if (!Prefs.avatarProfile) return@before
            val view = call.thisObject as? ViewGroup ?: return@before
            if (holdsFeedAvatar(view)) call.result = false
        } != null
        Diary.i(id, "story ring: $hooked")
        return hooked
    }

    private fun holdsFeedAvatar(view: View): Boolean {
        if (view.id != View.NO_ID && runCatching { view.resources.getResourceEntryName(view.id) }.getOrNull() == FEED_AVATAR) return true
        if (view is ViewGroup) for (i in 0 until view.childCount) if (holdsFeedAvatar(view.getChildAt(i))) return true
        return false
    }
}
