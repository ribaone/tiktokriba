package app.riba.ui.page

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.SeekBar
import app.riba.core.Prefs
import app.riba.ui.InputSheet
import app.riba.ui.Page
import app.riba.ui.RibaScreen
import app.riba.ui.Strings
import app.riba.ui.Tux

/**
 * One colour of a theme ([role] of [theme]): ready colours, hue, saturation
 * and brightness, or a code. Each change is saved at once; [unset] is what the
 * theme uses when the user has not chosen (shown, and what "Default" goes back to).
 */
class ColorPage(
    private val name: String,
    private val theme: String,
    private val role: String,
    private val unset: Int,
    private val unsetLabel: String? = null,
) : Page() {
    override fun title(strings: Strings) = name

    private fun current(): Int? = Prefs.themeColors(theme)[role]

    private fun save(rgb: Int?) {
        val colors = Prefs.themeColors(theme).toMutableMap()
        if (rgb == null) colors.remove(role) else colors[role] = rgb and 0xFFFFFF
        Prefs.setThemeColors(theme, colors)
    }

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        val root = kit.vertical()
        val shown = (current() ?: unset) or (0xFF shl 24)
        val hsv = FloatArray(3).also { Color.colorToHSV(shown, it) }

        // The colour, big, with its code.
        val swatch = View(screen.activity).apply { background = kit.rounded(shown, 16) }
        val code = kit.text(label(shown, s), Tux.Font.P1_SEMIBOLD, p.textSecondary).apply { gravity = Gravity.CENTER }
        root.addView(kit.vertical().apply {
            setPadding(kit.dp(16), kit.dp(16), kit.dp(16), kit.dp(4))
            addView(swatch, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, kit.dp(96)))
            addView(code, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = kit.dp(8) })
        })

        val bars = ArrayList<SeekBar>()
        fun paint(color: Int) {
            (swatch.background as? GradientDrawable)?.setColor(color)
            code.text = label(color, s)
            val tint = ColorStateList.valueOf(color)
            bars.forEach {
                it.progressTintList = tint
                it.thumbTintList = tint
            }
        }
        fun fromSliders() {
            val color = Color.HSVToColor(hsv)
            save(color)
            paint(color)
        }

        // Ready colours.
        val strip = LinearLayout(screen.activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(kit.dp(12), kit.dp(12), kit.dp(12), kit.dp(12))
        }
        for (rgb in READY) {
            strip.addView(View(screen.activity).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(rgb or (0xFF shl 24))
                    if (rgb == current()) setStroke(kit.dp(3), p.text)
                }
                setOnClickListener {
                    save(rgb)
                    screen.refresh()
                }
            }, LinearLayout.LayoutParams(kit.dp(36), kit.dp(36)).apply { marginEnd = kit.dp(10) })
        }
        val scroll = HorizontalScrollView(screen.activity).apply {
            isHorizontalScrollBarEnabled = false
            addView(strip)
        }
        root.addView(kit.group(s.colourReady, scroll))

        fun slider(title: String, max: Int, value: Int, set: (Int) -> Unit): View {
            val bar = SeekBar(screen.activity).apply {
                this.max = max
                progress = value
                progressTintList = ColorStateList.valueOf(shown)
                thumbTintList = ColorStateList.valueOf(shown)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                        if (fromUser) set(progress)
                    }
                    override fun onStartTrackingTouch(bar: SeekBar) {}
                    override fun onStopTrackingTouch(bar: SeekBar) {}
                })
            }
            bars += bar
            return kit.vertical().apply {
                setPadding(kit.dp(16), kit.dp(12), kit.dp(16), kit.dp(6))
                addView(kit.text(title, Tux.Font.BODY))
                addView(bar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = kit.dp(6) })
            }
        }
        root.addView(
            kit.group(
                null,
                slider(s.colourHue, 359, hsv[0].toInt()) { hsv[0] = it.toFloat(); fromSliders() },
                slider(s.colourSaturation, 100, (hsv[1] * 100).toInt()) { hsv[1] = it / 100f; fromSliders() },
                slider(s.colourBrightness, 100, (hsv[2] * 100).toInt()) { hsv[2] = it / 100f; fromSliders() },
                kit.row(s.colourHex, value = "#%06X".format(shown and 0xFFFFFF)) {
                    InputSheet.show(screen.activity, s.colourHex, s.colourHexHint, s.saveTitle, minLength = 3) { text ->
                        parse(text)?.let {
                            save(it)
                            screen.activity.runOnUiThread { screen.refresh() }
                        }
                    }
                },
                kit.row(unsetLabel ?: s.colourDefault, end = null) {
                    save(null)
                    screen.refresh()
                },
            ),
        )
        return root
    }

    private fun label(color: Int, s: Strings) =
        if (current() == null) "${unsetLabel ?: s.colourDefault} · #%06X".format(color and 0xFFFFFF) else "#%06X".format(color and 0xFFFFFF)

    private companion object {
        val READY = intArrayOf(
            0xFE2C55, 0xE53935, 0xF4511E, 0xFB8C00, 0xFDD835, 0x7CB342, 0x43A047, 0x00897B,
            0x25F4EE, 0x039BE5, 0x1E88E5, 0x3949AB, 0x6750A4, 0x8E24AA, 0xD81B60, 0x6D4C41, 0x546E7A,
        )

        fun parse(text: String): Int? {
            val h = text.trim().removePrefix("#")
            val v = h.toLongOrNull(16) ?: return null
            return when (h.length) {
                6 -> v.toInt()
                3 -> h.map { "$it$it" }.joinToString("").toInt(16)
                else -> null
            }
        }
    }
}
