package app.riba.feature.theme

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Prefs
import app.riba.feature.Feature
import app.riba.hook.Hooks
import java.lang.reflect.Field
import java.lang.reflect.Method

/**
 * The inbox's filter chips ("Main", "Requests", "Unread", "Important") as
 * Material 3 filter chips.
 *
 * Each chip is a LinearLayout of TikTok's (the patcher's "inbox.chip" anchor)
 * whose (boolean selected) method colours its labels and puts a new rounded
 * background behind them. After it, the chip gets Material's look: 8dp corners,
 * a secondary container fill and on-secondary-container labels when selected,
 * no fill, a 1dp outline-variant border and on-surface-variant labels when not.
 * The background is the mod's own drawable, so the shapes feature does not
 * round it into a pill. "Requests" opens a page of its own and, as in TikTok,
 * never looks selected.
 */
object InboxChips : Feature {
    override val id = "chips"

    override fun wants(env: Env) = env.isMainProcess && Prefs.theme == ThemeEngine.MATERIAL

    override fun install(env: Env): Boolean {
        val (clsName, name) = env.target.anchor("inbox.chip")?.split('#', limit = 2)?.takeIf { it.size == 2 }
            ?: return false.also { Diary.w(id, "no inbox.chip anchor") }
        val cls = env.findClass(clsName) ?: return false.also { Diary.w(id, "$clsName not found") }
        val select = cls.declaredMethods.firstOrNull { it.name == name && it.parameterTypes.contentEquals(arrayOf(Boolean::class.javaPrimitiveType)) }
            ?: return false.also { Diary.w(id, "$clsName#$name not found") }
        val tab = cls.declaredMethods.firstOrNull { it.name == "getTab\$awemenotice_release" && it.parameterTypes.isEmpty() }?.apply { isAccessible = true }
        return Hooks.after(select) { call ->
            val chip = call.thisObject as? ViewGroup ?: return@after
            val selected = call.args[0] as Boolean && !isRequests(chip, tab)
            runCatching { restyle(chip, selected) }.onFailure { Diary.w(id, "could not restyle a chip", it) }
        } != null
    }

    private var typeField: Field? = null

    /** Whether the chip is the "Requests" one: its tab's FilterTabType (a real enum) is REQUEST. */
    private fun isRequests(chip: ViewGroup, tab: Method?): Boolean {
        val t = runCatching { tab?.invoke(chip) }.getOrNull() ?: return false
        val f = typeField?.takeIf { it.declaringClass == t.javaClass }
            ?: t.javaClass.declaredFields.firstOrNull { it.type.name == "com.ss.android.ugc.aweme.inbox.filter.FilterTabType" }?.apply { isAccessible = true }?.also { typeField = it }
            ?: return false
        return (runCatching { f.get(t) }.getOrNull() as? Enum<*>)?.name == "REQUEST"
    }

    private fun restyle(chip: ViewGroup, selected: Boolean) {
        val s = ThemeEngine.schemeFor(chip.context) ?: return
        val dp = chip.resources.displayMetrics.density
        val label = ThemeEngine.fixed(if (selected) s.onSecondaryContainer else s.onSurfaceVariant)
        for (i in 0 until chip.childCount) {
            when (val v = chip.getChildAt(i)) {
                is TextView -> v.setTextColor(label)
                is ImageView -> v.setColorFilter(label)
            }
        }
        chip.background = if (selected) Shape(s.secondaryContainer, 0, 0f, 8 * dp) else Shape(0, s.outlineVariant, 1 * dp, 8 * dp)
    }

    /** A rounded rectangle, filled and/or outlined, drawn with a Paint so the theme's hooks on GradientDrawable leave it alone. */
    private class Shape(private val fill: Int, private val stroke: Int, private val strokeWidth: Float, private val radius: Float) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rect = RectF()

        override fun draw(canvas: Canvas) {
            rect.set(bounds)
            if (fill ushr 24 != 0) {
                paint.style = Paint.Style.FILL
                paint.color = fill
                canvas.drawRoundRect(rect, radius, radius, paint)
            }
            if (strokeWidth > 0f && stroke ushr 24 != 0) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = strokeWidth
                paint.color = stroke
                rect.inset(strokeWidth / 2, strokeWidth / 2)
                canvas.drawRoundRect(rect, radius - strokeWidth / 2, radius - strokeWidth / 2, paint)
            }
        }

        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(colorFilter: ColorFilter?) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
}
