package app.riba.ui.page

import android.content.Context
import android.graphics.Canvas
import android.graphics.Outline
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.Toast
import app.riba.core.Prefs
import app.riba.feature.ui.LoaderArt
import app.riba.feature.ui.Splash
import app.riba.ui.Page
import app.riba.ui.Pick
import app.riba.ui.RibaScreen
import app.riba.ui.Strings
import app.riba.ui.Tux

/** The start screen: what it shows, on what, how it moves and for how long; a small live phone as preview. */
class SplashPage : Page() {
    override fun title(strings: Strings) = strings.splash

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        val activity = screen.activity
        val root = kit.vertical()
        val kind = Splash.kind()

        fun caption(text: String) = root.addView(kit.text(text, Tux.Font.CAPTION_SEMIBOLD, p.textSecondary).apply {
            setPadding(kit.dp(16), kit.dp(16), kit.dp(16), kit.dp(8))
        })

        if (kind != Splash.Kind.TIKTOK) {
            root.addView(LinearLayout(activity).apply {
                gravity = Gravity.CENTER
                setPadding(0, kit.dp(16), 0, 0)
                addView(Phone(activity), LinearLayout.LayoutParams(kit.dp(120), kit.dp(220)))
            })
        }

        caption(s.splash)
        root.addView(kit.segments(
            listOf(Splash.Kind.TIKTOK to s.splashTikTok, Splash.Kind.RIBA to s.splashRiba, Splash.Kind.IMAGE to s.splashImage), kind,
        ) {
            Prefs.splash = it.key
            screen.refresh()
        }, kit.fullWidth())
        if (kind == Splash.Kind.TIKTOK) return root

        if (kind == Splash.Kind.IMAGE) {
            root.addView(kit.group(null, kit.row(s.loaderPick, value = if (Splash.file(activity).isFile) "✓" else null) {
                Pick.image(activity) { uri ->
                    if (uri == null) return@image
                    if (Pick.keep(activity, uri, Splash.file(activity))) screen.refresh()
                    else Toast.makeText(activity, s.loaderPickBad, Toast.LENGTH_SHORT).show()
                }
            }))
        }

        caption(s.splashBack)
        root.addView(kit.segments(
            listOf(Splash.Back.THEME to s.splashTheme, Splash.Back.BLACK to s.splashBlack, Splash.Back.WHITE to s.splashWhite, Splash.Back.ACCENT to s.splashAccent),
            Splash.back(),
        ) {
            Prefs.splashBack = it.key
            screen.refresh()
        }, kit.fullWidth())

        caption(s.loaderMotion)
        val motions = listOf(
            LoaderArt.Motion.PULSE to s.motionPulse,
            LoaderArt.Motion.SPIN to s.motionSpin,
            LoaderArt.Motion.BOUNCE to s.motionBounce,
            LoaderArt.Motion.SWING to s.motionSwing,
            LoaderArt.Motion.FLIP to s.motionFlip,
            LoaderArt.Motion.BLINK to s.motionBlink,
            LoaderArt.Motion.STILL to s.motionStill,
        )
        root.addView(HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false
            addView(LinearLayout(activity).apply {
                setPadding(kit.dp(12), 0, kit.dp(12), 0)
                val chosen = Splash.motion()
                for ((m, label) in motions) addView(kit.chip(label, m == chosen) {
                    Prefs.splashMotion = m.key
                    screen.refresh()
                }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = kit.dp(4) })
            })
        })

        caption(s.loaderSize)
        root.addView(kit.segments(listOf(25 to "S", 40 to "M", 55 to "L", 75 to "XL"), Prefs.splashSize) {
            Prefs.splashSize = it
            screen.refresh()
        }, kit.fullWidth())

        caption(s.splashTime)
        root.addView(kit.segments(listOf(500, 900, 1500, 2500).map { it to s.secondsOf(it) }, Prefs.splashMillis) {
            Prefs.splashMillis = it
            screen.refresh()
        }, kit.fullWidth())

        root.addView(kit.button(s.splashPreview) { Splash.show(activity) }, kit.fullWidth(top = kit.dp(20)))
        root.addView(kit.note(s.splashNote))
        return root
    }

    /** The start screen as it will look, in a phone-shaped box. */
    private class Phone(context: Context) : View(context) {
        private val back = Splash.background(context)
        private val picture = Splash.picture(context)
        private val look = LoaderArt.Look(LoaderArt.Style.IMAGE, 0xFFFE2C55.toInt(), 0xFF25F4EE.toInt(), picture, Splash.motion(), 1f, 1f)
        private val size = Prefs.splashSize / 100f
        private val start = SystemClock.uptimeMillis()

        init {
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) =
                    outline.setRoundRect(0, 0, view.width, view.height, 16 * view.resources.displayMetrics.density)
            }
            elevation = 4 * context.resources.displayMetrics.density
        }

        override fun onDraw(canvas: Canvas) {
            canvas.drawColor(back)
            LoaderArt.draw(canvas, width / 2f, height / 2f, minOf(width, height) * size, SystemClock.uptimeMillis() - start, null, look)
            if (isAttachedToWindow) postInvalidateOnAnimation()
        }
    }
}
