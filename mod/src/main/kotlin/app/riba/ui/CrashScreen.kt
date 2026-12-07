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
 * below, and buttons to copy or share it.
 */
class CrashScreen private constructor(
    private val activity: Activity,
    private val headline: String,
    private val report: String,
) : Dialog(activity) {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val palette = Palette.ofTheme(activity)
        val kit = Kit(activity, palette)
        val s = Strings.of(activity.resources)
        val radius = kit.dp(12).toFloat()

        val text = TextView(activity).apply {
            this.text = report
            typeface = Typeface.MONOSPACE
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(palette.text)
            setTextIsSelectable(true)
            setPadding(kit.dp(12), kit.dp(10), kit.dp(12), kit.dp(10))
        }
        val reportBox = ScrollView(activity).apply {
            background = kit.rounded(palette.card, 8)
            addView(HorizontalScrollView(activity).apply { addView(text) })
        }
        val buttons = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(kit.button(s.copy) { copy(s) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = kit.dp(8) })
            addView(kit.button(s.share, primary = false) { share(s) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        val root = kit.vertical().apply {
            background = GradientDrawable().apply {
                setColor(palette.background)
                cornerRadii = floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f)
            }
            setPadding(kit.dp(16), kit.dp(16), kit.dp(16), kit.dp(12))
            addView(kit.text(s.crashTitle, Tux.Font.TITLE))
            addView(kit.text(s.crashText, Tux.Font.CAPTION, palette.textSecondary).apply { setPadding(0, kit.dp(6), 0, 0) })
            addView(kit.text(headline, Tux.Font.P1_SEMIBOLD).apply {
                setPadding(0, kit.dp(12), 0, kit.dp(8))
                maxLines = 3
            })
            addView(reportBox, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(buttons, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = kit.dp(12) })
            addView(kit.text(s.close, Tux.Font.P1_SEMIBOLD, palette.textSecondary).apply {
                gravity = Gravity.CENTER
                setPadding(0, kit.dp(12), 0, kit.dp(4))
                setOnClickListener { dismiss() }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            setOnApplyWindowInsetsListener { v, insets ->
                @Suppress("DEPRECATION")
                v.setPadding(kit.dp(16), kit.dp(16), kit.dp(16), kit.dp(12) + insets.systemWindowInsetBottom)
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
