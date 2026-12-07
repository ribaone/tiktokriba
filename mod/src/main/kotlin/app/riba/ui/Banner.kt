package app.riba.ui

import android.app.Activity
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import app.riba.core.Diary

/** A card that slides in at the top of TikTok for a few seconds. A tap opens what it is about, the cross puts it away. */
object Banner {
    private const val STAYS_MS = 6_000L
    private const val TAG = "riba-banner"

    fun show(activity: Activity, title: String, text: String?, name: String, avatars: List<String>, open: () -> Unit) {
        runCatching { add(activity, title, text, name, avatars, open) }.onFailure { Diary.e("ui", "could not show a banner", it) }
    }

    private fun add(activity: Activity, title: String, text: String?, name: String, avatars: List<String>, open: () -> Unit) {
        if (activity.isFinishing) return
        val root = activity.window.decorView as? FrameLayout ?: return
        root.findViewWithTag<View>(TAG)?.let(root::removeView)
        val kit = Kit(activity, Palette.ofTheme(activity))
        val card = LinearLayout(activity)
        fun close() {
            card.animate().translationY(-card.bottom.toFloat()).setDuration(200).withEndAction { root.removeView(card) }
        }
        card.apply {
            tag = TAG
            gravity = Gravity.CENTER_VERTICAL
            background = kit.ripple(kit.rounded(kit.palette.card, 16), kit.rounded(0xFFFFFFFF.toInt(), 16))
            elevation = kit.dp(8).toFloat()
            setPadding(kit.dp(14), kit.dp(12), kit.dp(6), kit.dp(12))
            setOnClickListener {
                close()
                open()
            }
            addView(Avatars.view(kit, name, avatars), LinearLayout.LayoutParams(kit.dp(40), kit.dp(40)).apply { marginEnd = kit.dp(12) })
            addView(kit.vertical(
                kit.text(title, Tux.Font.P1_SEMIBOLD).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END },
            ).apply {
                if (!text.isNullOrBlank()) addView(kit.text(text, Tux.Font.CAPTION, kit.palette.textSecondary).apply {
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, kit.dp(2), 0, 0)
                })
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(kit.icon(Glyph.close(kit.palette.textSecondary)).apply {
                setPadding(kit.dp(12), kit.dp(12), kit.dp(12), kit.dp(12))
                contentDescription = Strings.of(activity.resources).cancel
                setOnClickListener { close() }
            }, LinearLayout.LayoutParams(kit.dp(40), kit.dp(40)))
        }
        @Suppress("DEPRECATION")
        val top = root.rootWindowInsets?.systemWindowInsetTop ?: kit.dp(24)
        root.addView(card, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP).apply {
            setMargins(kit.dp(12), top + kit.dp(8), kit.dp(12), 0)
        })
        card.translationY = -kit.dp(160).toFloat()
        card.animate().translationY(0f).setDuration(250)
        card.postDelayed(::close, STAYS_MS)
    }
}
