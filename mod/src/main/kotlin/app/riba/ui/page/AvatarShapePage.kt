package app.riba.ui.page

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import app.riba.Riba
import app.riba.core.Account
import app.riba.core.Prefs
import app.riba.core.Reflect
import app.riba.feature.server.ProfileBadge
import app.riba.feature.ui.AvatarShapes
import app.riba.ui.Page
import app.riba.ui.Palette
import app.riba.ui.RibaScreen
import app.riba.ui.Sheet
import app.riba.ui.Strings
import app.riba.ui.Tux

/** The shape of avatars: your own avatar large in the chosen shape, and every shape to pick from, four to a row. */
class AvatarShapePage : Page() {
    override fun title(strings: Strings) = strings.avatarShape

    private var avatar: Bitmap? = null
    private var asked = false

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        val root = kit.vertical()
        if (!asked) {
            asked = true
            ownAvatarUrl()?.let { url ->
                ProfileBadge.Icons.load(url) { bitmap ->
                    if (bitmap != null) {
                        avatar = bitmap
                        if (screen.isTop(this)) screen.refresh()
                    }
                }
            }
        }
        val chosen = AvatarShapes.shape()
        root.addView(kit.vertical().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, kit.dp(20), 0, kit.dp(8))
            addView(ShapeView(screen.activity, chosen, p, avatar), LinearLayout.LayoutParams(kit.dp(112), kit.dp(112)))
            addView(kit.text(s.avatarShapeName(chosen.key), Tux.Font.TITLE).apply {
                gravity = Gravity.CENTER
                setPadding(0, kit.dp(12), 0, 0)
            })
        })

        val grid = kit.vertical().apply { layoutParams = kit.fullWidth(top = kit.dp(12)) }
        AvatarShapes.Shape.entries.chunked(4).forEach { line ->
            grid.addView(LinearLayout(screen.activity).apply {
                orientation = LinearLayout.HORIZONTAL
                line.forEachIndexed { i, shape ->
                    addView(tile(screen, shape, shape == chosen), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (i > 0) marginStart = kit.dp(8)
                        bottomMargin = kit.dp(8)
                    })
                }
                repeat(4 - line.size) { addView(View(screen.activity), LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = kit.dp(8) }) }
            })
        }
        root.addView(grid)
        root.addView(kit.note(s.avatarShapeNote))
        return root
    }

    private fun tile(screen: RibaScreen, shape: AvatarShapes.Shape, on: Boolean): View {
        val kit = screen.kit
        val p = screen.palette
        return kit.vertical().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(kit.dp(6), kit.dp(12), kit.dp(6), kit.dp(10))
            background = kit.ripple(GradientDrawable().apply {
                setColor(if (on) Sheet.withAlpha(p.accent, 0x24) else p.card)
                cornerRadius = kit.dp(18).toFloat()
                if (on) setStroke(kit.dp(2), p.accent)
            }, kit.rounded(0xFFFFFFFF.toInt(), 18))
            isClickable = true
            setOnClickListener {
                Prefs.avatarShape = shape.key
                AvatarShapes.reload()
                screen.refresh()
            }
            addView(ShapeView(screen.activity, shape, p, avatar), LinearLayout.LayoutParams(kit.dp(48), kit.dp(48)))
            addView(kit.text(screen.strings.avatarShapeName(shape.key), Tux.Font.SMALL, if (on) p.accent else p.textSecondary).apply {
                gravity = Gravity.CENTER
                maxLines = 1
                setPadding(0, kit.dp(8), 0, 0)
            })
        }
    }

    private fun ownAvatarUrl(): String? = runCatching {
        val user = Account.user(Riba.env) ?: return null
        val model = Reflect.call(user, "getAvatarThumb") ?: Reflect.call(user, "getAvatarMedium")
        (Reflect.call(model!!, "getUrlList") as? List<*>)?.firstOrNull() as? String
    }.getOrNull()

    /** [shape] filled with [picture], or with the accent's gradient while there is none. */
    private class ShapeView(context: Context, private val shape: AvatarShapes.Shape, private val p: Palette, private val picture: Bitmap?) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        override fun onDraw(canvas: Canvas) {
            val side = minOf(width, height).toFloat()
            val r = side / 2f
            val cx = width / 2f
            val cy = height / 2f
            val path = AvatarShapes.path(shape, cx, cy, r)
            canvas.save()
            canvas.clipPath(path)
            val bitmap = picture
            if (bitmap != null) {
                val src = android.graphics.Rect(0, 0, bitmap.width, bitmap.height)
                canvas.drawBitmap(bitmap, src, android.graphics.RectF(cx - r, cy - r, cx + r, cy + r), paint)
            } else {
                paint.shader = LinearGradient(cx - r, cy - r, cx + r, cy + r, p.accent, Sheet.blend(p.accent, Palette.CYAN, 0.55f), Shader.TileMode.CLAMP)
                canvas.drawRect(cx - r, cy - r, cx + r, cy + r, paint)
                paint.shader = null
            }
            canvas.restore()
        }
    }
}
