package app.riba.ui.page

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.util.TypedValue
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import app.riba.core.Diary
import app.riba.ui.Page
import app.riba.ui.RibaScreen
import app.riba.ui.Strings

class DiaryPage : Page() {
    override fun title(strings: Strings) = strings.diary

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        val log = Diary.read().ifBlank { s.diaryEmpty }

        val buttons = LinearLayout(screen.activity).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(kit.button(s.copy) {
                val clipboard = screen.activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("TikTok Riba diary", log))
                Toast.makeText(screen.activity, s.copied, Toast.LENGTH_SHORT).show()
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = kit.dp(8) })
            addView(kit.button(s.clear, primary = false) {
                Diary.clear()
                screen.refresh()
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }

        // Monospace on purpose: this is a log, not prose.
        val text = TextView(screen.activity).apply {
            this.text = log
            setTextColor(p.textSecondary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
            background = kit.rounded(p.card, 8)
            setPadding(kit.dp(12), kit.dp(10), kit.dp(12), kit.dp(10))
        }
        return kit.vertical().apply {
            addView(buttons, kit.fullWidth(top = kit.dp(12)))
            addView(text, kit.fullWidth(top = kit.dp(12)))
        }
    }
}
