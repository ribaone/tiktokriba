package app.riba.feature.save

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Reflect
import app.riba.feature.Feature
import app.riba.hook.Hooks
import app.riba.ui.Glyph
import app.riba.ui.Strings
import java.lang.reflect.Method

/**
 * A download button on a sound's page, next to TikTok's share button.
 *
 * The page's top bar gets its share button from
 * MusicDetailNavBarAssem$ShareMusicAction, which holds the page's MusicDetail.
 * Both of its methods that take the TuxNavBar (one adds the icon under the key
 * "share_music", one binds the tap) are hooked; afterwards the bar is asked for
 * the view of that key, and the button goes right after it, in the same row,
 * same size and colour. TikTok sizes the search box to end where the share
 * button starts, so moving that button left makes room without touching the box. A tap saves Music.getPlayUrl() to Music/TikTok Riba,
 * like "Sound only" in the save menu. Sounds TikTok will not play (no play
 * address) get no button.
 */
object MusicSave : Feature {
    override val id = "musicsave"

    private const val SHARE_ACTION = "com.ss.android.ugc.aweme.music.v2.assem.MusicDetailNavBarAssem\$ShareMusicAction"
    private const val NAV_BAR = "com.bytedance.tux.navigation.TuxNavBar"
    private const val MUSIC_DETAIL = "com.ss.android.ugc.aweme.music.model.MusicDetail"
    private const val SHARE_KEY = "share_music"
    private const val TAG = "riba_music_save"

    override fun wants(env: Env) = env.isMainProcess

    override fun install(env: Env): Boolean {
        val action = env.findClass(SHARE_ACTION)
        val bar = env.findClass(NAV_BAR)
        val detailClass = env.findClass(MUSIC_DETAIL)
        if (action == null || bar == null || detailClass == null) {
            Diary.w(id, "no sound page share action")
            return false
        }
        // TuxNavBar's lookup of an action's view by its key: (Object) -> View.
        val viewOf = bar.declaredMethods.firstOrNull {
            it.parameterTypes.contentEquals(arrayOf(Any::class.java)) && View::class.java.isAssignableFrom(it.returnType)
        }?.apply { isAccessible = true } ?: run {
            Diary.w(id, "TuxNavBar has no view lookup")
            return false
        }
        val hooked = action.declaredMethods.filter { it.parameterTypes.contentEquals(arrayOf(bar)) }.count { m ->
            Hooks.after(m) { call ->
                val navBar = call.args[0] as? ViewGroup ?: return@after
                val detail = call.thisObject?.let { Reflect.fieldOfType(it, detailClass)?.get(it) } ?: return@after
                val music = Reflect.field(detail, "music")?.get(detail) ?: return@after
                navBar.post { runCatching { addButton(navBar, viewOf, music) }.onFailure { Diary.e(id, "could not add the button", it) } }
            } != null
        }
        if (hooked == 0) Diary.w(id, "share action has no TuxNavBar methods")
        return hooked > 0
    }

    private fun addButton(navBar: ViewGroup, viewOf: Method, music: Any) {
        val urls = (Reflect.call(Reflect.call(music, "getPlayUrl"), "getUrlList") as? List<*>).orEmpty()
            .filterIsInstance<String>().filter { it.startsWith("http") }.distinct()
        if (urls.isEmpty()) return
        val share = viewOf.invoke(navBar, SHARE_KEY) as? View ?: return
        val row = share.parent as? LinearLayout ?: return
        val context = navBar.context
        val s = Strings.of(context.resources)
        val button = row.findViewWithTag<ImageView>(TAG) ?: ImageView(context).apply {
            tag = TAG
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = s.saveSound
            val lp = share.layoutParams as? LinearLayout.LayoutParams
            // After the share button: TikTok sizes the search box to end where the share
            // button starts, on every layout of the bar, so the box makes room by itself.
            row.addView(this, row.indexOfChild(share) + 1, if (lp != null) LinearLayout.LayoutParams(lp) else LinearLayout.LayoutParams(share.width, share.height))
            navBar.requestLayout()
        }
        if (button.drawable == null && share.width > 0) dress(button, share)
        if (button.drawable == null) share.post { if (share.width > 0) dress(button, share) }
        button.setOnClickListener { Saver.saveUrls(context, urls, fileName(music), Saver.Kind.AUDIO, s.savedAudio) }
    }

    /** "Author - Title", the way music players list a file; the sound id when both are missing. */
    private fun fileName(music: Any): String {
        val title = (Reflect.call(music, "getMusicName") as? String)?.trim().orEmpty()
        val author = listOf("getAuthorName", "getOwnerNickName", "getOwnerHandle")
            .firstNotNullOfOrNull { (Reflect.call(music, it) as? String)?.trim()?.takeIf(String::isNotEmpty) }.orEmpty()
        val name = listOf(author, title).filter(String::isNotEmpty).joinToString(" - ")
        return name.ifEmpty { "sound_" + (Reflect.call(music, "getMid") ?: System.currentTimeMillis()) }
    }

    /**
     * Gives the button the share icon's look: its colour (the most common opaque
     * pixel of the icon as drawn) and the same inset, so both glyphs are one size.
     */
    private fun dress(button: ImageView, share: View) {
        val bmp = Bitmap.createBitmap(share.width, share.height, Bitmap.Config.ARGB_8888)
        share.draw(Canvas(bmp))
        val counts = HashMap<Int, Int>()
        var left = share.width; var top = share.height; var right = -1; var bottom = -1
        for (y in 0 until bmp.height) for (x in 0 until bmp.width) {
            val p = bmp.getPixel(x, y)
            if (p ushr 24 < 0xC0) continue
            counts.merge(p or (0xFF shl 24), 1, Int::plus)
            if (x < left) left = x
            if (x > right) right = x
            if (y < top) top = y
            if (y > bottom) bottom = y
        }
        bmp.recycle()
        val color = counts.maxByOrNull { it.value }?.key ?: return
        // The glyph is drawn on a 24-unit grid; the share icon's ink spans about 20 of them.
        val ink = maxOf(right - left, bottom - top).coerceAtLeast(1)
        val box = ink * 24 / 20
        val padX = ((share.width - box) / 2).coerceAtLeast(0)
        val padY = ((share.height - box) / 2).coerceAtLeast(0)
        button.setPadding(padX, padY, padX, padY)
        button.setImageDrawable(Glyph.download(color, stroke = 2f))
    }
}
