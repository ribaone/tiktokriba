package app.riba.ui.page

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.SpannableString
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import app.riba.Riba
import app.riba.core.Account
import app.riba.core.Reflect
import app.riba.feature.server.NameStyles
import app.riba.feature.server.Profiles
import app.riba.feature.server.RibaAccount
import app.riba.ui.Glyph
import app.riba.ui.InputSheet
import app.riba.ui.Page
import app.riba.ui.RibaScreen
import app.riba.ui.Strings
import app.riba.ui.Tux

/**
 * How your name is drawn for everyone with the mod: colours (one, or a
 * gradient of up to four), a glow and an animation, seen live on your own name
 * over the app's background and over a dark video before it is saved.
 *
 * Anything can be tried here; what is saved is checked against what the
 * account may use (RibaAccount.styleRights): a gradient is for supporters, each
 * animation comes with an effect item. [start]: the animation to open with.
 */
class NameStylePage(start: String? = null) : Page() {
    private var colors: MutableList<Int>
    private var glow: Boolean
    private var animation: String
    /** The colour slot a tap on the palette changes; -1: the palette adds one. */
    private var slot = -1

    init {
        val saved = RibaAccount.nameStyle()
        colors = saved?.colors?.toMutableList() ?: DEFAULT.colors.take(if (RibaAccount.styleRights().gradient) 2 else 1).toMutableList()
        glow = saved?.glow ?: false
        animation = start ?: saved?.animation ?: "none"
    }

    override fun title(strings: Strings) = strings.nameStyle

    private fun style() = Profiles.NameStyle(colors.toList(), glow, animation)

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        val root = kit.vertical()
        val saved = RibaAccount.nameStyle()

        // The preview: your name as others see it, over the app's background and over a dark video.
        val user = Account.user(Riba.env)
        val name = (Reflect.call(user, "getNickname") as? String)?.takeIf { it.isNotBlank() }
            ?: (Reflect.call(user, "getUniqueId") as? String)?.takeIf { it.isNotBlank() } ?: "TikTok Riba"
        root.addView(kit.text(s.nameStylePreview, Tux.Font.CAPTION_SEMIBOLD, p.textSecondary).apply {
            setPadding(kit.dp(16), kit.dp(20), kit.dp(16), kit.dp(8))
        })
        val previews = LinearLayout(screen.activity).apply { orientation = LinearLayout.HORIZONTAL }
        for ((back, ink) in listOf(p.card to p.text, 0xFF161823.toInt() to Color.WHITE)) {
            previews.addView(kit.vertical().apply {
                gravity = Gravity.CENTER
                background = kit.rounded(back, 14)
                setPadding(kit.dp(12), kit.dp(22), kit.dp(12), kit.dp(22))
                addView(preview(screen, name, ink, Tux.Font.LARGE))
                addView(preview(screen, name, ink, Tux.Font.P1_SEMIBOLD).apply { setPadding(0, kit.dp(8), 0, 0) })
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (back != p.card) marginStart = kit.dp(10)
            })
        }
        root.addView(previews, kit.fullWidth())

        // Ready-made styles.
        root.addView(kit.text(s.nameStylePresets, Tux.Font.CAPTION_SEMIBOLD, p.textSecondary).apply {
            setPadding(kit.dp(16), kit.dp(20), kit.dp(16), kit.dp(8))
        })
        val presets = LinearLayout(screen.activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(kit.dp(12), 0, kit.dp(12), 0)
        }
        for (preset in PRESETS) {
            val on = preset == colors
            presets.addView(swatch(screen, preset, on, kit.dp(44)).apply {
                setOnClickListener {
                    colors = preset.toMutableList()
                    slot = -1
                    screen.refresh()
                }
            }, LinearLayout.LayoutParams(kit.dp(44), kit.dp(44)).apply { setMargins(kit.dp(4), 0, kit.dp(4), 0) })
        }
        root.addView(HorizontalScrollView(screen.activity).apply {
            isHorizontalScrollBarEnabled = false
            addView(presets)
        })

        // Your own colours: up to four slots, and a palette that fills the chosen one.
        val slots = LinearLayout(screen.activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(kit.dp(16), kit.dp(12), kit.dp(16), kit.dp(4))
        }
        colors.forEachIndexed { i, color ->
            slots.addView(swatch(screen, listOf(color), i == slot, kit.dp(40)).apply {
                setOnClickListener {
                    slot = if (slot == i) -1 else i
                    screen.refresh()
                }
                setOnLongClickListener {
                    if (colors.size > 1) {
                        colors.removeAt(i)
                        slot = -1
                        screen.refresh()
                    }
                    true
                }
            }, LinearLayout.LayoutParams(kit.dp(40), kit.dp(40)).apply { marginEnd = kit.dp(10) })
        }
        if (colors.size < 4) {
            slots.addView(kit.text("+", Tux.Font.TITLE, p.text).apply {
                gravity = Gravity.CENTER
                background = kit.ripple(kit.rounded(p.card, 20), kit.rounded(0xFFFFFFFF.toInt(), 20))
                setOnClickListener {
                    colors.add(colors.last())
                    slot = colors.size - 1
                    screen.refresh()
                }
            }, LinearLayout.LayoutParams(kit.dp(40), kit.dp(40)))
        }
        val palette = LinearLayout(screen.activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(kit.dp(12), kit.dp(8), kit.dp(12), kit.dp(4))
        }
        for (color in PALETTE) {
            palette.addView(swatch(screen, listOf(color), false, kit.dp(34)).apply {
                setOnClickListener {
                    if (slot in colors.indices) colors[slot] = color else if (colors.size < 4) colors.add(color) else colors[colors.size - 1] = color
                    screen.refresh()
                }
            }, LinearLayout.LayoutParams(kit.dp(34), kit.dp(34)).apply { setMargins(kit.dp(4), 0, kit.dp(4), 0) })
        }
        palette.addView(kit.text("#", Tux.Font.P1_SEMIBOLD, p.text).apply {
            gravity = Gravity.CENTER
            background = kit.ripple(kit.rounded(p.card, 17), kit.rounded(0xFFFFFFFF.toInt(), 17))
            setOnClickListener {
                InputSheet.show(screen.activity, s.nameStyleHex, s.nameStyleHexHint, s.nameStyleSave) { typed ->
                    val hex = typed.trim().removePrefix("#")
                    if (!Regex("[0-9a-fA-F]{6}").matches(hex)) return@show
                    val color = 0xFF000000.toInt() or hex.toInt(16)
                    screen.activity.runOnUiThread {
                        if (slot in colors.indices) colors[slot] = color else if (colors.size < 4) colors.add(color) else colors[colors.size - 1] = color
                        screen.refresh()
                    }
                }
            }
        }, LinearLayout.LayoutParams(kit.dp(34), kit.dp(34)).apply { setMargins(kit.dp(4), 0, kit.dp(4), 0) })
        root.addView(kit.vertical().apply {
            addView(kit.text(s.nameStyleColors, Tux.Font.CAPTION_SEMIBOLD, p.textSecondary).apply {
                setPadding(kit.dp(16), kit.dp(16), kit.dp(16), 0)
            })
            addView(slots)
            addView(HorizontalScrollView(screen.activity).apply {
                isHorizontalScrollBarEnabled = false
                addView(palette)
            })
            addView(kit.note(s.nameStyleColorsHint))
        })

        root.addView(kit.group(
            null,
            kit.toggle(s.nameStyleGlow, s.nameStyleGlowHint, Glyph.bolt(p.text), glow) {
                glow = it
                screen.refresh()
            },
        ))
        root.addView(kit.text(s.nameStyleMotion, Tux.Font.CAPTION_SEMIBOLD, p.textSecondary).apply {
            setPadding(kit.dp(16), kit.dp(16), kit.dp(16), kit.dp(8))
        })
        root.addView(kit.segments(Profiles.NameStyle.ANIMATIONS.map { it to s.motionName(it) }, animation) {
            animation = it
            screen.refresh()
        }, kit.fullWidth())

        fun save(style: Profiles.NameStyle?, button: View) {
            button.isEnabled = false
            RibaAccount.saveNameStyle(style) { ok ->
                if (!screen.isShowing) return@saveNameStyle
                button.isEnabled = true
                Toast.makeText(screen.activity, if (ok) s.nameStyleSaved else s.badgeNotSaved, Toast.LENGTH_SHORT).show()
                if (ok) screen.refresh()
            }
        }

        // What this account may not save yet, and where to get it.
        val rights = RibaAccount.styleRights()
        val needsGradient = colors.size > 1 && !rights.gradient
        val needsEffect = animation !in rights.animations
        if (needsGradient || needsEffect) {
            val why = if (needsGradient) s.needSupporter else s.needEffect(animation)
            root.addView(kit.vertical().apply {
                background = kit.rounded(p.card, 12)
                setPadding(kit.dp(14), kit.dp(12), kit.dp(14), kit.dp(12))
                addView(kit.text(why, Tux.Font.P2, p.text))
                addView(kit.button(s.howToGet, primary = false) {
                    screen.push(if (needsGradient) SupporterPage(null) else BadgePage(BadgePage.EFFECTS))
                }.apply { background = kit.rounded(p.background, 8) },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = kit.dp(10) })
            }, kit.fullWidth(top = kit.dp(20)))
        }
        val changed = saved != style()
        val allowed = !needsGradient && !needsEffect
        lateinit var saveButton: View
        saveButton = kit.button(s.nameStyleSave, primary = changed && allowed) { save(style(), saveButton) }
        saveButton.isEnabled = allowed
        saveButton.alpha = if (allowed) 1f else 0.5f
        root.addView(saveButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, kit.dp(48)).apply {
            setMargins(kit.dp(16), kit.dp(20), kit.dp(16), 0)
        })
        if (saved != null) {
            lateinit var reset: View
            reset = kit.button(s.nameStyleReset, primary = false) { save(null, reset) }
            root.addView(reset, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, kit.dp(48)).apply {
                setMargins(kit.dp(16), kit.dp(8), kit.dp(16), 0)
            })
        }
        root.addView(kit.note(s.nameStyleNote).apply { setPadding(kit.dp(16), kit.dp(12), kit.dp(16), kit.dp(24)) })
        return root
    }

    /** [name] in this page's style, as a TikTok name in [font]. */
    private fun preview(screen: RibaScreen, name: String, ink: Int, font: Int): TextView = sample(screen, name, style(), font, ink)

    /** A round sample of [colors] (a gradient when more than one), ringed when [on]. */
    private fun swatch(screen: RibaScreen, colors: List<Int>, on: Boolean, size: Int): View = View(screen.activity).apply {
        val fill = GradientDrawable(GradientDrawable.Orientation.TL_BR, (if (colors.size == 1) listOf(colors[0], colors[0]) else colors).toIntArray()).apply {
            shape = GradientDrawable.OVAL
            if (on) setStroke(screen.kit.dp(3), screen.palette.text)
            else setStroke(maxOf(1, screen.kit.dp(1)), screen.palette.divider)
        }
        background = fill
        isClickable = true
        contentDescription = colors.joinToString { String.format("#%06X", it and 0xFFFFFF) }
        layoutParams = ViewGroup.LayoutParams(size, size)
    }

    companion object {
        private fun c(vararg hex: Long) = hex.map { it.toInt() }

        /** The style a page starts from with none saved: TikTok's pink (and its cyan, for a gradient). */
        val DEFAULT = Profiles.NameStyle(c(0xFFFE2C55, 0xFF25F4EE), glow = false, animation = "none")

        /** [name] drawn in [style] as a TikTok name in [font] and [ink], always moving (to show how it moves). */
        fun sample(screen: RibaScreen, name: String, style: Profiles.NameStyle, font: Int, ink: Int): TextView =
            screen.kit.text(name, font, ink).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER
                // The glow reaches past the letters: room for it.
                setPadding(paddingLeft + screen.kit.dp(4), paddingTop, paddingRight + screen.kit.dp(4), paddingBottom)
                val text = SpannableString(name)
                post {
                    NameStyles.paint(text, text.length, style, this, motion = true)
                    setText(text)
                }
            }

        /** Ready-made colours: TikTok's own two, then gradients. */
        private val PRESETS = listOf(
            c(0xFFFE2C55), c(0xFF25F4EE), c(0xFFFFC93C), c(0xFF8B5CF6),
            c(0xFFFE2C55, 0xFF25F4EE), c(0xFFFF512F, 0xFFF09819), c(0xFF2193B0, 0xFF6DD5ED), c(0xFF00F5A0, 0xFF00D9F5, 0xFF8B5CF6),
            c(0xFFF00000, 0xFFFFB000), c(0xFFFF61D2, 0xFFFE9090), c(0xFFFFD700, 0xFFFFF4B0, 0xFFC9A227),
            c(0xFFFF0000, 0xFFFFA500, 0xFF00C853, 0xFF2979FF),
        )

        /** Colours to fill a slot with. */
        private val PALETTE = c(
            0xFFFE2C55, 0xFFFF6B6B, 0xFFFF9F1C, 0xFFFFC93C, 0xFFFFF176, 0xFF7CFC00, 0xFF00C853, 0xFF25F4EE,
            0xFF00B0FF, 0xFF2979FF, 0xFF8B5CF6, 0xFFD946EF, 0xFFFF61D2, 0xFFFFFFFF, 0xFF9AA4B2, 0xFF161823,
        )
    }
}
