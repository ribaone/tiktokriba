package app.riba.ui

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.graphics.Outline
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import app.riba.Riba
import app.riba.core.Diary
import app.riba.core.KillSwitch

/**
 * Shown instead of whatever TikTok screen was being opened, while the kill
 * switch holds TikTok stopped. It is never declared in the manifest: the
 * guarded AppComponentFactory hands it out in place of TikTok's activity.
 */
class KillSwitchActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        setTheme(
            if (night) android.R.style.Theme_DeviceDefault_NoActionBar
            else android.R.style.Theme_DeviceDefault_Light_NoActionBar,
        )
        super.onCreate(savedInstanceState)

        // TikTok is not running: nothing of it (TUX, its theme) is touched here.
        val palette = Palette.basic(this).let {
            Palette(it.dark, it.card, it.card, 0, it.text, it.textSecondary, it.divider, it.ripple)
        }
        val kit = Kit(this, palette, native = false)
        window.setBackgroundDrawable(ColorDrawable(palette.background))
        val s = Strings.of(resources)
        val reasons = KillSwitch.reasons.orEmpty()

        val logo = ImageView(this).apply {
            runCatching { assets.open("riba/logo.png").use { setImageBitmap(BitmapFactory.decodeStream(it)) } }
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) =
                    outline.setRoundRect(0, 0, view.width, view.height, kit.dp(20).toFloat())
            }
        }

        val content = kit.vertical().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(kit.dp(24), kit.dp(48), kit.dp(24), kit.dp(24))
            addView(logo, LinearLayout.LayoutParams(kit.dp(84), kit.dp(84)))
            addView(kit.text(s.killTitle, Tux.Font.LARGE).apply {
                gravity = Gravity.CENTER
                setPadding(0, kit.dp(20), 0, kit.dp(12))
            })
            addView(kit.text(s.killText, Tux.Font.P1, palette.textSecondary).apply {
                gravity = Gravity.CENTER
                setLineSpacing(0f, 1.2f)
            })
            if (reasons.isNotEmpty()) {
                addView(kit.text(s.killReasons, Tux.Font.CAPTION_SEMIBOLD, palette.textSecondary).apply {
                    setPadding(0, kit.dp(24), 0, kit.dp(6))
                })
                addView(kit.text(reasons.joinToString("\n"), Tux.Font.CAPTION, palette.text).apply {
                    typeface = android.graphics.Typeface.MONOSPACE
                    background = kit.rounded(Palette.withAlpha(palette.text, 0x0F), 8)
                    setPadding(kit.dp(12), kit.dp(10), kit.dp(12), kit.dp(10))
                }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            }
            val full = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            addView(kit.button(s.copyDiary) { copyDiary(s) },
                LinearLayout.LayoutParams(full).apply { topMargin = kit.dp(28) })
            addView(kit.button(s.runOnce, primary = false) {
                KillSwitch.bypassNextStart(this@KillSwitchActivity)
                RibaScreen.restartTikTok(this@KillSwitchActivity)
            }, LinearLayout.LayoutParams(full).apply { topMargin = kit.dp(10) })
            addView(kit.text(s.runOnceHint, Tux.Font.SMALL, palette.textSecondary).apply {
                gravity = Gravity.CENTER
                setPadding(0, kit.dp(6), 0, 0)
            })
            addView(kit.text(s.close, Tux.Font.P1_SEMIBOLD, palette.text).apply {
                gravity = Gravity.CENTER
                minHeight = kit.dp(44)
                background = kit.ripple()
                setOnClickListener { finishAndRemoveTask() }
            }, LinearLayout.LayoutParams(full).apply { topMargin = kit.dp(10) })
            addView(kit.text("TikTok Riba ${Riba.version}", Tux.Font.SMALL, palette.textSecondary).apply {
                setPadding(0, kit.dp(24), 0, 0)
            })
        }
        setContentView(ScrollView(this).apply {
            isFillViewport = true
            addView(content)
        })
    }

    private fun copyDiary(s: Strings) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("TikTok Riba diary", Diary.read().ifBlank { s.diaryEmpty }))
        Toast.makeText(this, s.copied, Toast.LENGTH_SHORT).show()
    }
}
