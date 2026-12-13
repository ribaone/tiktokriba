package app.riba.ui.page

import android.content.Context
import android.graphics.Canvas
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.Toast
import app.riba.core.Prefs
import app.riba.feature.ui.LoaderArt
import app.riba.feature.ui.Loaders
import app.riba.ui.Kit
import app.riba.ui.Page
import app.riba.ui.Pick
import app.riba.ui.RibaScreen
import app.riba.ui.Strings
import app.riba.ui.Tux

/** The loading animation: four styles side by side, live, then the chosen one's settings. */
class LoaderPage : Page() {
    override fun title(strings: Strings) = strings.loaders

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        val root = kit.vertical()
        val chosen = Loaders.style()

        fun reload() {
            Loaders.reload()
            screen.refresh()
        }

        // The styles, each drawn live; the chosen one outlined.
        val tiles = LinearLayout(screen.activity).apply { setPadding(kit.dp(12), kit.dp(16), kit.dp(12), 0) }
        val names = mapOf(
            LoaderArt.Style.TIKTOK to s.loaderTikTok,
            LoaderArt.Style.SHAPES to s.loaderShapes,
            LoaderArt.Style.DOTS to s.loaderDots,
            LoaderArt.Style.IMAGE to s.loaderImage,
        )
        for ((style, name) in names) {
            val on = style == chosen
            tiles.addView(kit.vertical().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, kit.dp(10), 0, kit.dp(10))
                background = kit.ripple(
                    if (on) kit.rounded(p.card, 14).apply { setStroke(kit.dp(2), p.accent) } else kit.rounded(p.card, 14),
                    kit.rounded(0xFFFFFFFF.toInt(), 14),
                )
                isClickable = true
                setOnClickListener {
                    if (on) return@setOnClickListener
                    Prefs.loaderStyle = style.key
                    reload()
                }
                addView(Preview(screen.activity, style, null), LinearLayout.LayoutParams(kit.dp(56), kit.dp(56)))
                addView(kit.text(name, Tux.Font.CAPTION_SEMIBOLD, if (on) p.text else p.textSecondary).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, kit.dp(6), 0, 0)
                })
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = kit.dp(4)
                marginEnd = kit.dp(4)
            })
        }
        root.addView(tiles)

        // The chosen one big: loading, and being pulled down.
        root.addView(LinearLayout(screen.activity).apply {
            setPadding(kit.dp(16), kit.dp(16), kit.dp(16), 0)
            for (pull in listOf(false, true)) {
                addView(kit.vertical().apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    background = kit.rounded(p.card, 14)
                    setPadding(0, kit.dp(14), 0, kit.dp(10))
                    addView(Preview(screen.activity, chosen, pull), LinearLayout.LayoutParams(kit.dp(84), kit.dp(84)))
                    addView(kit.text(if (pull) s.loaderPull else s.loaders, Tux.Font.CAPTION, p.textSecondary).apply {
                        gravity = Gravity.CENTER
                        setPadding(0, kit.dp(6), 0, 0)
                    })
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = kit.dp(4)
                    marginEnd = kit.dp(4)
                })
            }
        })

        if (chosen == LoaderArt.Style.IMAGE) {
            root.addView(kit.group(
                null,
                kit.row(s.loaderPick, value = if (Loaders.file(screen.activity).isFile) "✓" else null) {
                    Pick.image(screen.activity) { uri ->
                        if (uri == null) return@image
                        if (Pick.keep(screen.activity, uri, Loaders.file(screen.activity))) reload()
                        else Toast.makeText(screen.activity, s.loaderPickBad, Toast.LENGTH_SHORT).show()
                    }
                },
            ))
            caption(kit, root, s.loaderMotion, p.textSecondary)
            val motions = listOf(
                LoaderArt.Motion.SPIN to s.motionSpin,
                LoaderArt.Motion.PULSE to s.motionPulse,
                LoaderArt.Motion.BOUNCE to s.motionBounce,
                LoaderArt.Motion.SWING to s.motionSwing,
                LoaderArt.Motion.FLIP to s.motionFlip,
                LoaderArt.Motion.BLINK to s.motionBlink,
                LoaderArt.Motion.STILL to s.motionStill,
            )
            root.addView(chips(kit, motions, Loaders.motion()) {
                Prefs.loaderMotion = it.key
                reload()
            })
        }
        if (chosen != LoaderArt.Style.TIKTOK) {
            caption(kit, root, s.loaderSize, p.textSecondary)
            root.addView(kit.segments(listOf(60 to "S", 80 to "M", 100 to "L", 130 to "XL"), Prefs.loaderSize) {
                Prefs.loaderSize = it
                reload()
            }, kit.fullWidth())
            caption(kit, root, s.loaderSpeed, p.textSecondary)
            root.addView(kit.segments(listOf(60 to s.slow, 100 to s.normal, 160 to s.fast), Prefs.loaderSpeed) {
                Prefs.loaderSpeed = it
                reload()
            }, kit.fullWidth())
            root.addView(kit.note(s.loaderNote))
        }
        return root
    }

    private fun caption(kit: Kit, root: LinearLayout, text: String, color: Int) {
        root.addView(kit.text(text, Tux.Font.CAPTION_SEMIBOLD, color).apply {
            setPadding(kit.dp(16), kit.dp(16), kit.dp(16), kit.dp(8))
        })
    }

    private fun <T> chips(kit: Kit, options: List<Pair<T, String>>, chosen: T, pick: (T) -> Unit) =
        HorizontalScrollView(kit.context).apply {
            isHorizontalScrollBarEnabled = false
            addView(LinearLayout(kit.context).apply {
                setPadding(kit.dp(12), 0, kit.dp(12), 0)
                for ((option, label) in options) {
                    addView(kit.chip(label, option == chosen) { if (option != chosen) pick(option) }, LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { marginStart = kit.dp(4) })
                }
            })
        }

    /** One style drawn as in TikTok; [pull]: null cycles loading and pulling, true pulls, false loads. */
    private class Preview(context: Context, private val style: LoaderArt.Style, private val pull: Boolean?) : View(context) {
        private val look = Loaders.look(context, style)
        private val start = SystemClock.uptimeMillis()

        override fun onDraw(canvas: Canvas) {
            val t = SystemClock.uptimeMillis() - start
            val progress = if (pull == true) ((t % 1600) / 1200f).coerceAtMost(1f) else null
            val box = minOf(width, height) * 0.62f
            LoaderArt.draw(canvas, width / 2f, height / 2f, box, t, progress, look)
            if (isAttachedToWindow) postInvalidateOnAnimation()
        }
    }
}
