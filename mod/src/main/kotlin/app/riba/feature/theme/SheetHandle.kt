package app.riba.feature.theme

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Prefs
import app.riba.feature.Feature
import app.riba.hook.Hooks

/**
 * A drag handle on the comments sheet, as Material 3 sheets have.
 *
 * TikTok's TUX sheets (the long-press menu and others) already draw one, 4dp
 * tall a few dp under the top edge; the comments sheet is its own layout and
 * has none. Its fragment, DefaultCommentPageContainerFragment (real name),
 * builds a column of the empty area above the sheet (tapping it closes the
 * sheet) and the sheet itself; the sheet gets a foreground that draws the
 * handle: 32 by 4dp, 6dp under the top, in the colour of the sheet's title at
 * 40% (Material: on-surface-variant at 40%).
 */
object SheetHandle : Feature {
    override val id = "sheethandle"

    private const val COMMENTS = "com.ss.android.ugc.aweme.commentv2.commentpage.commonvideo.DefaultCommentPageContainerFragment"

    override fun wants(env: Env) = env.isMainProcess && Prefs.theme == ThemeEngine.MATERIAL

    override fun install(env: Env): Boolean {
        val cls = env.findClass(COMMENTS) ?: return false.also { Diary.w(id, "no comments page in this TikTok") }
        val created = cls.declaredMethods.firstOrNull { it.name == "onViewCreated" && it.parameterTypes.size == 2 && it.parameterTypes[0] == View::class.java }
            ?: return false.also { Diary.w(id, "comments page has no onViewCreated") }
        return Hooks.after(created) { call ->
            val root = call.args[0] as? View ?: return@after
            root.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
                override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int) {
                    val sheet = runCatching { sheetIn(root) }.getOrNull() ?: return
                    root.removeOnLayoutChangeListener(this)
                    if (sheet.foreground !is Handle) sheet.foreground = Handle(sheet)
                }
            })
        } != null
    }

    /**
     * The sheet: a full-width child that starts below the top and comes right
     * after a full-width tappable view starting at the top (the area above it).
     */
    private fun sheetIn(view: View): ViewGroup? {
        if (view !is ViewGroup) return null
        for (i in 1 until view.childCount) {
            val above = view.getChildAt(i - 1)
            val sheet = view.getChildAt(i) as? ViewGroup ?: continue
            if (above !is ViewGroup && above.isClickable && above.top == 0 && above.width == view.width &&
                sheet.width == view.width && sheet.top > 0 && sheet.top == above.bottom
            ) return sheet
        }
        for (i in 0 until view.childCount) sheetIn(view.getChildAt(i))?.let { return it }
        return null
    }

    private fun firstText(view: View): TextView? {
        if (view is TextView && view.isShown && !view.text.isNullOrBlank()) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) firstText(view.getChildAt(i))?.let { return it }
        return null
    }

    /** Drawn over [sheet]; its colour is taken from the sheet's title once there is one. */
    private class Handle(private val sheet: ViewGroup) : Drawable() {
        private val density = sheet.resources.displayMetrics.density
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var inked = false
        private val rect = RectF()

        override fun draw(canvas: Canvas) {
            if (!inked) {
                val ink = firstText(sheet)?.currentTextColor ?: return
                paint.color = ThemeEngine.fixed(ink)
                paint.alpha = (android.graphics.Color.alpha(ink) * 0.4f).toInt()
                inked = true
            }
            val b = bounds
            val w = 32 * density
            val h = 4 * density
            val top = b.top + 6 * density
            rect.set(b.exactCenterX() - w / 2, top, b.exactCenterX() + w / 2, top + h)
            canvas.drawRoundRect(rect, h / 2, h / 2, paint)
        }

        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(colorFilter: ColorFilter?) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
}
