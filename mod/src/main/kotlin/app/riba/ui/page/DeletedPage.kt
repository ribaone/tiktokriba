package app.riba.ui.page

import android.graphics.BitmapFactory
import android.graphics.Outline
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import app.riba.Riba
import app.riba.core.Account
import app.riba.core.Prefs
import app.riba.ui.Glyph
import app.riba.ui.Page
import app.riba.ui.RibaScreen
import app.riba.ui.Strings
import app.riba.ui.Tux
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.roundToInt

/**
 * Unsent messages: the switch, how visible they stay, and a preview of a chat
 * with one unsent message and one ordinary one (with your own avatar).
 */
class DeletedPage : Page() {
    override fun title(strings: Strings) = strings.deleted

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        val root = kit.vertical()

        root.addView(
            kit.group(
                null,
                kit.toggle(s.keepDeleted, s.keepDeletedHint, Glyph.trash(p.text), Prefs.keepDeleted) { Prefs.keepDeleted = it },
            ),
        )

        // The preview: a strip of chat.
        val bubbleColor = if (p.dark) 0xFF2F2F2F.toInt() else 0xFFF1F1F2.toInt()
        fun bubble(text: String) = kit.text(text, Tux.Font.BODY).apply {
            background = kit.rounded(bubbleColor, 18)
            setPadding(kit.dp(14), kit.dp(9), kit.dp(14), kit.dp(9))
        }
        val avatarSize = kit.dp(32)
        fun line(vararg views: View) = LinearLayout(screen.activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(kit.dp(12), kit.dp(4), kit.dp(12), kit.dp(4))
            views.forEach { addView(it) }
        }
        val deleted = bubble(s.previewDeleted)
        val trash = kit.icon(Glyph.trash(p.textSecondary), 20)
        val unsent = LinearLayout(screen.activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(deleted)
            addView(trash, LinearLayout.LayoutParams(kit.dp(20), kit.dp(20)).apply { marginStart = kit.dp(8) })
            alpha = Prefs.deletedAlpha
        }
        val avatar = ImageView(screen.activity).apply {
            background = kit.rounded(p.divider, 16)
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) = outline.setOval(0, 0, view.width, view.height)
            }
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        loadAvatar(screen, avatar)
        val preview = kit.vertical().apply {
            setPadding(0, kit.dp(10), 0, kit.dp(10))
            // Unsent, above, without an avatar: the next message from the same person carries it.
            addView(line(Spacer(screen, avatarSize + kit.dp(8)), unsent))
            addView(line(avatar.apply { layoutParams = LinearLayout.LayoutParams(avatarSize, avatarSize).apply { marginEnd = kit.dp(8) } }, bubble(s.previewHello)))
        }

        // How visible: 10..100 %.
        val percent = kit.text("", Tux.Font.P1, p.textSecondary)
        fun showPercent(alpha: Float) {
            percent.text = "${(alpha * 100).roundToInt()}%"
        }
        showPercent(Prefs.deletedAlpha)
        val slider = SeekBar(screen.activity).apply {
            max = 90
            progress = (Prefs.deletedAlpha * 100).roundToInt() - 10
            progressTintList = android.content.res.ColorStateList.valueOf(p.accent)
            thumbTintList = android.content.res.ColorStateList.valueOf(p.accent)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                    val alpha = (value + 10) / 100f
                    unsent.alpha = alpha
                    showPercent(alpha)
                    if (fromUser) Prefs.deletedAlpha = alpha
                }

                override fun onStartTrackingTouch(bar: SeekBar) {}
                override fun onStopTrackingTouch(bar: SeekBar) {}
            })
        }
        val alphaRow = kit.vertical().apply {
            setPadding(kit.dp(16), kit.dp(12), kit.dp(16), kit.dp(12))
            addView(LinearLayout(screen.activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(kit.icon(Glyph.opacity(p.text)), LinearLayout.LayoutParams(kit.dp(24), kit.dp(24)).apply { marginEnd = kit.dp(12) })
                addView(kit.text(s.deletedAlpha, Tux.Font.BODY), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(percent)
            })
            addView(slider, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = kit.dp(8) })
        }
        root.addView(kit.group(s.preview, preview, alphaRow, note = s.deletedNote))
        return root
    }

    private class Spacer(screen: RibaScreen, width: Int) : View(screen.activity) {
        init {
            layoutParams = LinearLayout.LayoutParams(width, 1)
        }
    }

    /** Your avatar, fetched in the background; the grey circle stays if it can't be. */
    private fun loadAvatar(screen: RibaScreen, into: ImageView) {
        Thread({
            val bitmap = Account.avatarUrls(Riba.env).firstNotNullOfOrNull { url ->
                runCatching {
                    val conn = URL(url).openConnection() as HttpURLConnection
                    conn.connectTimeout = 10_000
                    conn.readTimeout = 10_000
                    try {
                        conn.inputStream.use(BitmapFactory::decodeStream)
                    } finally {
                        conn.disconnect()
                    }
                }.getOrNull()
            } ?: return@Thread
            screen.activity.runOnUiThread { into.setImageBitmap(bitmap) }
        }, "riba-avatar").start()
    }
}
