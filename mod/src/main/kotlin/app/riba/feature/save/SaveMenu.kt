package app.riba.feature.save

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Reflect
import app.riba.feature.Feature
import app.riba.hook.Hooks
import app.riba.ui.Glyph
import app.riba.ui.Sheet
import app.riba.ui.Strings
import java.lang.reflect.Method

/**
 * "Save video" in the share panel asks first: the video (or a photo post's pictures) without the watermark,
 * only its sound, or TikTok's own save.
 *
 * The panel's save action is obfuscated; the patcher finds it (anchors
 * "save.class" / "save.click": the action whose key() is "save", that holds an
 * Aweme and reads its download settings, and the method a tap runs). Photo posts
 * have an action of their own (anchor "save.photo", key() "save_photo") and
 * offer all their pictures, without the watermark. Posts with nothing the mod
 * can download go to TikTok's own save untouched.
 */
object SaveMenu : Feature {
    override val id = "save"

    private const val AWEME = "com.ss.android.ugc.aweme.feed.model.Aweme"

    override fun wants(env: Env) = env.isMainProcess

    override fun install(env: Env): Boolean {
        val action = env.target.anchor("save.class")?.let(env::findClass)
        val clickName = env.target.anchor("save.click")
        val awemeClass = env.findClass(AWEME)
        if (action == null || clickName == null || awemeClass == null) {
            Diary.w(id, "no save action anchor")
            return false
        }
        val click = action.declaredMethods.firstOrNull {
            it.name == clickName && it.parameterTypes.size == 2 && it.parameterTypes[0] == Context::class.java
        } ?: run {
            Diary.w(id, "save action has no $clickName(Context, …)")
            return false
        }
        val photo = env.target.anchor("save.photo")?.split('#')?.let { (cls, name) ->
            env.findClass(cls)?.declaredMethods?.firstOrNull { it.name == name && it.parameterTypes.size == 2 && it.parameterTypes[0] == Context::class.java }
        }
        val photoHooked = photo != null && ask(photo, awemeClass)
        Diary.i(id, "photo posts' own save: $photoHooked")
        return ask(click, awemeClass)
    }

    /** Puts the mod's choice before the save action's [click]. */
    private fun ask(click: Method, awemeClass: Class<*>): Boolean =
        Hooks.before(click) { call ->
            val aweme = call.thisObject?.let { Reflect.fieldOfType(it, awemeClass)?.get(it) } ?: return@before
            val activity = activityOf(call.args[0] as? Context) ?: return@before
            if (Saver.videoUrls(aweme).isEmpty() && Saver.photoUrls(aweme).isEmpty()) return@before // nothing the mod can save
            call.result = null // TikTok's save does not run now; it is one of the choices
            offer(activity, aweme) { runCatching { call.invokeOriginal() }.onFailure { Diary.e(id, "TikTok's save failed", it) } }
        } != null

    private fun offer(activity: Activity, aweme: Any, tiktokSave: () -> Unit) {
        val s = Strings.of(activity.resources)
        val photos = Saver.photoUrls(aweme).size
        val options = mutableListOf(
            if (photos > 0) {
                Sheet.Option(s.savePhotos(photos), s.savePhotosHint, { Glyph.download(it) }) { Saver.savePhotos(activity, aweme) }
            } else {
                Sheet.Option(s.saveClean, s.saveCleanHint, { Glyph.download(it) }) { Saver.save(activity, aweme, Saver.Kind.VIDEO) }
            },
        )
        if (Saver.audioUrls(aweme).isNotEmpty()) {
            options += Sheet.Option(s.saveAudio, Saver.musicTitle(aweme), { Glyph.note(it) }) { Saver.save(activity, aweme, Saver.Kind.AUDIO) }
        }
        options += Sheet.Option(s.saveTikTok, s.saveTikTokHint, { Glyph.restart(it) }) { tiktokSave() }
        Sheet.show(activity, s.saveTitle, options)
    }

    private fun activityOf(context: Context?): Activity? {
        var c = context
        while (c != null) {
            if (c is Activity) return c
            c = (c as? ContextWrapper)?.baseContext
        }
        return null
    }
}
