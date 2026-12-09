package app.riba.ui

import android.app.Activity
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout

/** "Ad skipped: promo code · Go back" over the video for a few seconds. */
object SkippedChip {
    private const val TAG = "riba-skipped"
    private const val STAYS_MS = 4_000L

    fun show(activity: Activity, word: String, back: () -> Unit) {
        val root = activity.window.decorView as? FrameLayout ?: return
        root.findViewWithTag<View>(TAG)?.let(root::removeView)
        val kit = Kit(activity, Palette.ofTheme(activity))
        val s = Strings.of(activity.resources)
        val chip = LinearLayout(activity)
        chip.apply {
            tag = TAG
            gravity = Gravity.CENTER_VERTICAL
            background = kit.rounded(0xCC161823.toInt(), 20)
            addView(kit.text("${s.adSkipped}: $word", Tux.Font.CAPTION, 0xFFFFFFFF.toInt()).apply {
                setPadding(kit.dp(16), kit.dp(10), kit.dp(4), kit.dp(10))
                // A long phrase must not push the button off the screen.
                isSingleLine = true
                ellipsize = android.text.TextUtils.TruncateAt.END
                maxWidth = kit.dp(240)
            })
            addView(kit.text(s.adGoBack, Tux.Font.P1_SEMIBOLD, 0xFFFFC300.toInt()).apply {
                setPadding(kit.dp(8), kit.dp(10), kit.dp(16), kit.dp(10))
                setOnClickListener {
                    root.removeView(chip)
                    back()
                }
            })
            alpha = 0f
        }
        root.addView(chip, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = kit.dp(112)
        })
        chip.animate().alpha(1f).setDuration(150)
        chip.postDelayed({ chip.animate().alpha(0f).setDuration(200).withEndAction { root.removeView(chip) } }, STAYS_MS)
    }
}
