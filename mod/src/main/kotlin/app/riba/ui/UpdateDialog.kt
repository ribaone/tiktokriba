package app.riba.ui

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import app.riba.core.Diary
import app.riba.core.Prefs
import app.riba.feature.server.Updates
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.sin

/**
 * A new release, in the middle of the screen: the fish swimming over the new
 * version's number, what changed and the download. For the first five seconds
 * it can only be downloaded, not closed or skipped, so it is not swiped away
 * unread. A skipped release is not offered again; a required one has no skip.
 */
class UpdateDialog private constructor(private val activity: Activity, private val release: Updates.Release) : Dialog(activity) {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val palette = Palette.ofTheme(activity)
        val kit = Kit(activity, palette)
        val s = Strings.of(activity.resources)
        val screen = activity.resources.displayMetrics

        val close = Countdown(activity).apply {
            contentDescription = s.cancel
            isEnabled = false
            setOnClickListener { dismiss() }
        }
        val skip = if (release.mandatory) null else kit.text(s.updateSkip, Tux.Font.P1_SEMIBOLD, palette.textSecondary).apply {
            gravity = Gravity.CENTER
            minHeight = kit.dp(44)
            background = kit.ripple(mask = kit.rounded(Color.WHITE, 22))
            alpha = 0.4f
            setOnClickListener {
                Prefs.skippedRelease = release.id
                Diary.i("updates", "skipped ${release.versionName}")
                dismiss()
            }
            isEnabled = false
        }
        val download = kit.button(s.updateDownload) {
            dismiss()
            Updates.open(activity, release.postUrl)
        }

        val card = kit.vertical().apply {
            background = kit.rounded(palette.card, RADIUS)
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, kit.dp(RADIUS).toFloat())
            }
            addView(FrameLayout(activity).apply {
                addView(Sea(activity, release.versionName), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                addView(close, FrameLayout.LayoutParams(kit.dp(48), kit.dp(48), Gravity.TOP or Gravity.END).apply { setMargins(0, kit.dp(6), kit.dp(6), 0) })
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, kit.dp(208)))
            addView(kit.text(if (release.mandatory) s.updateRequired else s.updatesAvailable, Tux.Font.LARGE).apply {
                gravity = Gravity.CENTER
                setPadding(kit.dp(20), kit.dp(20), kit.dp(20), kit.dp(8))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            if (release.changelog.isNotBlank()) {
                // The buttons stay on screen however long the list is.
                val cap = screen.heightPixels / 4
                addView(object : ScrollView(activity) {
                    override fun onMeasure(widthSpec: Int, heightSpec: Int) =
                        super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(cap, MeasureSpec.AT_MOST))
                }.apply {
                    addView(kit.text(release.changelog.trim(), Tux.Font.P1, palette.textSecondary).apply {
                        setPadding(kit.dp(20), 0, kit.dp(20), 0)
                        setLineSpacing(0f, 1.2f)
                    })
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
            addView(download, kit.fullWidth(top = kit.dp(20)))
            if (skip != null) addView(skip, kit.fullWidth(top = kit.dp(4)))
            addView(View(activity), LinearLayout.LayoutParams(1, kit.dp(if (skip != null) 8 else 16)))
        }

        setContentView(card)
        setCancelable(false)
        card.postDelayed({
            setCancelable(true)
            // Back and the cross close it; a stray tap beside it does not.
            setCanceledOnTouchOutside(false)
            close.isEnabled = true
            skip?.isEnabled = true
            skip?.animate()?.alpha(1f)
        }, HOLD_MS)

        val pulse = ObjectAnimator.ofPropertyValuesHolder(
            download, PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.03f), PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.06f),
        ).apply {
            duration = 650
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            start()
        }
        setOnDismissListener { pulse.cancel() }

        window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(minOf(screen.widthPixels - kit.dp(40), kit.dp(400)), ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.CENTER)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.7f)
        }
        card.scaleX = 0.85f
        card.scaleY = 0.85f
        card.animate().scaleX(1f).scaleY(1f).setDuration(350).setInterpolator(android.view.animation.OvershootInterpolator(1.6f))
    }

    /** Seconds left in a closing ring, then a cross. */
    private class Countdown(context: Context) : View(context) {
        private val unit = resources.displayMetrics.density
        private val start = SystemClock.uptimeMillis()
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 2 * unit
            strokeCap = Paint.Cap.ROUND
        }
        private val digit = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 14 * unit
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }

        override fun onDraw(canvas: Canvas) {
            val x = width / 2f
            val y = height / 2f
            val left = HOLD_MS - (SystemClock.uptimeMillis() - start)
            if (left <= 0) {
                val r = 6 * unit
                canvas.drawLine(x - r, y - r, x + r, y + r, line)
                canvas.drawLine(x - r, y + r, x + r, y - r, line)
                return
            }
            val r = 13 * unit
            canvas.drawArc(RectF(x - r, y - r, x + r, y + r), -90f, 360f * left / HOLD_MS, false, line)
            canvas.drawText(ceil(left / 1000f).toInt().toString(), x, y - (digit.ascent() + digit.descent()) / 2, digit)
            postInvalidateOnAnimation()
        }
    }

    /** The fish swimming among bubbles over the version's number, which is printed out of register now and then. */
    private class Sea(context: Context, private val version: String) : View(context) {
        private val unit = resources.displayMetrics.density
        private val start = SystemClock.uptimeMillis()
        private val fish: Bitmap? = runCatching { context.assets.open("riba/logo.png").use { BitmapFactory.decodeStream(it) } }.getOrNull()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = android.graphics.Typeface.create("sans-serif-black", android.graphics.Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val t = (SystemClock.uptimeMillis() - start) / 1000f
            canvas.drawColor(Color.BLACK)

            paint.alpha = 255
            fish?.let {
                val size = 112 * unit
                canvas.save()
                canvas.translate(w / 2 + 14 * unit * sin(t * 1.3f), 70 * unit + 5 * unit * sin(t * 2.6f))
                canvas.rotate(5f * sin(t * 2.6f + 1f))
                canvas.drawBitmap(it, null, RectF(-size / 2, -size / 2, size / 2, size / 2), paint)
                canvas.restore()
            }

            // Over the fish: its picture is a black square.
            for (i in 0 until BUBBLES) {
                // Each has its own place, size and pace; all of it from its number.
                val rise = (t * (0.12f + i % 4 * 0.05f) + i * 0.37f) % 1f
                paint.color = if (i % 2 == 0) CYAN else PINK
                paint.alpha = (110 * sin(rise * PI)).toInt()
                canvas.drawCircle(w * (i * 0.618f % 1f) + 6 * unit * sin(t * 2 + i), h * (1.05f - rise * 1.1f), (2 + i % 5) * unit, paint)
            }

            text.textSize = 100f
            text.textSize = minOf(64 * unit, (w - 48 * unit) / text.measureText(version) * 100f)
            val y = h - 22 * unit
            // Two colours a little apart; for a moment every couple of seconds, far apart.
            val off = if (t % 2.4f < 0.14f) 7 * unit * sin(t * 90) else 2 * unit
            text.color = CYAN
            canvas.drawText(version, w / 2 - off, y - off / 2, text)
            text.color = PINK
            canvas.drawText(version, w / 2 + off, y + off / 2, text)
            text.color = Color.WHITE
            canvas.drawText(version, w / 2, y, text)
            postInvalidateOnAnimation()
        }
    }

    companion object {
        private const val HOLD_MS = 5_000L
        private const val RADIUS = 24
        private const val BUBBLES = 18
        private const val CYAN = 0xFF25F4EE.toInt()
        private const val PINK = 0xFFFE2C55.toInt()

        fun show(activity: Activity, release: Updates.Release) {
            activity.runOnUiThread {
                if (activity.isFinishing) return@runOnUiThread
                runCatching { UpdateDialog(activity, release).show() }.onFailure { Diary.e("ui", "could not show the update", it) }
            }
        }
    }
}
