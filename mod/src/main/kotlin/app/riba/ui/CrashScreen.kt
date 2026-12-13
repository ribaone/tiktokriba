package app.riba.ui

import android.app.Activity
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import app.riba.core.Diary

/**
 * "TikTok closed with an error": what happened in one line, the full report
 * below, and buttons to send it to the developers, copy or share it.
 */
class CrashScreen private constructor(
    private val activity: Activity,
    private val headline: String,
    private val report: String,
) : Dialog(activity) {

    private var sent = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        setCanceledOnTouchOutside(true)
        val palette = Palette.ofTheme(activity)
        val kit = Kit(activity, palette)
        val s = Strings.of(activity.resources)
        val radius = kit.dp(24).toFloat()
        val surface = Sheet.blend(palette.card, palette.text, if (palette.dark) 0.08f else 0.05f)
        val danger = Palette.PINK

        val text = TextView(activity).apply {
            this.text = report
            typeface = Typeface.MONOSPACE
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(palette.textSecondary)
            setTextIsSelectable(true)
            setPadding(kit.dp(14), kit.dp(12), kit.dp(14), kit.dp(12))
        }
        val reportBox = ScrollView(activity).apply {
            background = kit.rounded(surface, 16)
            clipToOutline = true
            addView(HorizontalScrollView(activity).apply { addView(text) })
        }

        // Title row: a tinted warning circle, the title, and a round close button.
        val close = android.widget.ImageView(activity).apply {
            setImageDrawable(Glyph.close(palette.text))
            setPadding(kit.dp(10), kit.dp(10), kit.dp(10), kit.dp(10))
            background = kit.ripple(kit.rounded(surface, 20), kit.rounded(0xFFFFFFFF.toInt(), 20))
            contentDescription = s.close
            isClickable = true
            setOnClickListener { dismiss() }
        }
        val head = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(android.widget.ImageView(activity).apply {
                setImageDrawable(Glyph.warning(danger))
                setPadding(kit.dp(10), kit.dp(10), kit.dp(10), kit.dp(10))
                background = kit.rounded(Sheet.withAlpha(danger, 0x29), 22)
            }, LinearLayout.LayoutParams(kit.dp(44), kit.dp(44)).apply { marginEnd = kit.dp(12) })
            addView(kit.text(s.crashTitle, Tux.Font.TITLE).apply { maxLines = 2 },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(close, LinearLayout.LayoutParams(kit.dp(40), kit.dp(40)).apply { marginStart = kit.dp(8) })
        }

        val headlineCard = kit.text(headline, Tux.Font.P1_SEMIBOLD, palette.text).apply {
            maxLines = 4
            setPadding(kit.dp(14), kit.dp(12), kit.dp(14), kit.dp(12))
            background = kit.rounded(Sheet.withAlpha(danger, if (palette.dark) 0x22 else 0x14), 16)
        }

        fun pill(label: String, primary: Boolean, onClick: (TextView) -> Unit) =
            kit.text(label, Tux.Font.P1_SEMIBOLD, if (primary) palette.onAccent else palette.text).apply {
                gravity = Gravity.CENTER
                setPadding(kit.dp(12), 0, kit.dp(12), 0)
                maxLines = 1
                background = kit.ripple(kit.rounded(if (primary) palette.accent else surface, 24), kit.rounded(0xFFFFFFFF.toInt(), 24))
                setOnClickListener { onClick(this) }
            }

        val send = pill(s.crashSend, primary = true) { button -> send(s, button) }
        val more = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(pill(s.copy, false) { copy(s) }, LinearLayout.LayoutParams(0, kit.dp(48), 1f).apply { marginEnd = kit.dp(8) })
            addView(pill(s.share, false) { share(s) }, LinearLayout.LayoutParams(0, kit.dp(48), 1f))
        }

        val root = kit.vertical().apply {
            background = GradientDrawable().apply {
                setColor(palette.card)
                cornerRadii = floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f)
            }
            addView(android.view.View(activity).apply { background = kit.rounded(palette.divider, 2) },
                LinearLayout.LayoutParams(kit.dp(36), kit.dp(4)).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    topMargin = kit.dp(10)
                    bottomMargin = kit.dp(12)
                })
            val wide = { top: Int -> LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(kit.dp(20), top, kit.dp(20), 0)
            } }
            addView(head, wide(0))
            addView(kit.text(s.crashText, Tux.Font.CAPTION, palette.textSecondary).apply { setLineSpacing(0f, 1.15f) }, wide(kit.dp(12)))
            addView(headlineCard, wide(kit.dp(14)))
            addView(reportBox, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                setMargins(kit.dp(20), kit.dp(10), kit.dp(20), 0)
            })
            addView(send, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, kit.dp(48)).apply {
                setMargins(kit.dp(20), kit.dp(14), kit.dp(20), 0)
            })
            addView(more, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, kit.dp(48)).apply {
                setMargins(kit.dp(20), kit.dp(8), kit.dp(20), 0)
            })
            setOnApplyWindowInsetsListener { v, insets ->
                @Suppress("DEPRECATION")
                v.setPadding(0, 0, 0, kit.dp(16) + insets.systemWindowInsetBottom)
                insets
            }
        }
        setContentView(root)
        window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, (activity.resources.displayMetrics.heightPixels * 0.8).toInt())
            setGravity(Gravity.BOTTOM)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.5f)
            setWindowAnimations(android.R.style.Animation_InputMethod)
        }
    }

    /** Sends the report as a bug to the developers (Feedback), with the mod's diary. */
    private fun send(s: Strings, button: TextView) {
        if (sent) return
        sent = true
        button.text = s.crashSending
        button.alpha = 0.6f
        val text = ("Crash: $headline\n\n$report").take(3900)
        app.riba.feature.server.Feedback.send(app.riba.feature.server.Feedback.Kind.BUG, text, null, withDiary = true, extra = report) { result ->
            val ok = result is app.riba.feature.server.Feedback.Sent.Done
            button.alpha = if (ok) 0.6f else 1f
            button.text = when (result) {
                app.riba.feature.server.Feedback.Sent.Done -> s.crashSent
                app.riba.feature.server.Feedback.Sent.SignedOut -> s.signInFirst
                app.riba.feature.server.Feedback.Sent.TooOften -> s.crashTooOften
                else -> s.crashSendFailed
            }
            if (!ok) sent = false
        }
    }

    private fun copy(s: Strings) {
        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("TikTok Riba crash", report))
        if (Build.VERSION.SDK_INT < 33) Toast.makeText(activity, s.copied, Toast.LENGTH_SHORT).show()
    }

    private fun share(s: Strings) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "TikTok Riba crash")
            putExtra(Intent.EXTRA_TEXT, report)
        }
        runCatching { activity.startActivity(Intent.createChooser(send, s.share)) }
            .onFailure { Diary.e("crash", "could not share", it) }
    }

    companion object {
        fun show(activity: Activity, headline: String, report: String) {
            activity.runOnUiThread {
                runCatching { CrashScreen(activity, headline, report).show() }.onFailure { Diary.e("crash", "could not show", it) }
            }
        }
    }
}
