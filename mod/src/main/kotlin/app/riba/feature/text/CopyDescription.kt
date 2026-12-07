package app.riba.feature.text

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import app.riba.core.Env
import app.riba.core.Reflect
import app.riba.feature.Feature
import app.riba.feature.details.SharePanel
import app.riba.ui.Glyph
import app.riba.ui.Strings

/**
 * "Copy description" in a video's share and long-press panel: the post's
 * description (Aweme.getDesc(), real name), hashtags included.
 *
 * It used to be a long press on the description itself, but the description's
 * "more" is part of the same view, so pressing "more" copied too.
 */
object CopyDescription : Feature {
    override val id = "copy"

    override fun wants(env: Env) = env.isMainProcess

    override fun install(env: Env): Boolean {
        SharePanel.add(SharePanel.Action("riba_copy_desc", { it.copyDescription }, { Glyph.document(it) }, "icon_doc_on_doc") { activity, aweme ->
            val text = (Reflect.call(aweme, "getDesc") as? String)?.trim().orEmpty()
            val s = Strings.of(activity.resources)
            if (text.isEmpty()) {
                Toast.makeText(activity, s.noDescription, Toast.LENGTH_SHORT).show()
                return@Action
            }
            copy(activity, text, s.descriptionCopied)
        })
        return true
    }

    /** Puts [text] on the clipboard; before Android 13, which says so itself, also [said]. */
    fun copy(context: Context, text: String, said: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("TikTok", text))
        if (android.os.Build.VERSION.SDK_INT < 33) Toast.makeText(context, said, Toast.LENGTH_SHORT).show()
    }
}
