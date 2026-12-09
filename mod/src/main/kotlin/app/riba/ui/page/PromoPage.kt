package app.riba.ui.page

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import app.riba.feature.server.ProfileBadge
import app.riba.feature.server.Profiles
import app.riba.feature.server.RibaAccount
import app.riba.ui.Glyph
import app.riba.ui.Page
import app.riba.ui.Palette
import app.riba.ui.RibaScreen
import app.riba.ui.Strings
import app.riba.ui.Tux

/**
 * Activating a promo code, opened from "Riba account": a field for the code, a
 * button, and the answer under it. A code gives a badge: on success the badge
 * is shown here, with a button to show it next to the name. Tries are
 * limited to five a minute (the server counts them as well); the page does
 * not show the count, only says to wait once the limit is reached.
 */
class PromoPage : Page() {
    override fun title(strings: Strings) = strings.promoTitle

    /** Kept across rebuilds of the page. */
    private var typed = ""
    private var got: Profiles.Badge? = null
    private var message: String? = null
    private var sending = false

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        val root = kit.vertical()
        screen.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)

        root.addView(kit.vertical().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(kit.dp(24), kit.dp(20), kit.dp(24), kit.dp(4))
            addView(ImageView(screen.activity).apply {
                setImageDrawable(Glyph.ticket(p.accent))
                background = kit.rounded((p.accent and 0x00FFFFFF) or 0x1F000000, 28)
                val pad = kit.dp(14)
                setPadding(pad, pad, pad, pad)
            }, LinearLayout.LayoutParams(kit.dp(56), kit.dp(56)))
            addView(kit.text(s.promoActivate, Tux.Font.LARGE).apply {
                gravity = Gravity.CENTER
                setPadding(0, kit.dp(12), 0, 0)
            })
            addView(kit.text(s.promoIntro, Tux.Font.P1, p.textSecondary).apply {
                gravity = Gravity.CENTER
                setLineSpacing(0f, 1.15f)
                setPadding(0, kit.dp(8), 0, 0)
            })
        })

        val field = EditText(screen.activity).apply {
            hint = s.promoPlaceholder
            setText(typed)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            filters = arrayOf(InputFilter.AllCaps(), InputFilter.LengthFilter(64))
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_DONE
            typeface = Typeface.MONOSPACE
            letterSpacing = 0.08f
            textSize = 20f
            gravity = Gravity.CENTER
            setTextColor(p.text)
            setHintTextColor(p.textSecondary)
            background = kit.rounded(p.card, 12)
            minHeight = kit.dp(56)
            setPadding(kit.dp(12), kit.dp(12), kit.dp(12), kit.dp(12))
        }
        val status = kit.text("", Tux.Font.P2, Palette.PINK).apply {
            gravity = Gravity.CENTER
            setPadding(kit.dp(16), kit.dp(12), kit.dp(16), 0)
        }
        val button = kit.button(s.promoSend) {}
        val result = kit.vertical()

        fun ready() = field.text.toString().replace(Regex("[\\s-]"), "").length >= 4
        fun paint() {
            status.text = message.orEmpty()
            status.visibility = if (message == null) View.GONE else View.VISIBLE
            val on = ready() && !sending
            button.isEnabled = on
            button.alpha = if (on) 1f else 0.45f
            (button as TextView).text = if (sending) s.checking else s.promoSend
            result.removeAllViews()
            got?.let { result.addView(success(screen, it)) }
        }
        fun send() {
            if (!ready() || sending) return
            sending = true
            message = null
            got = null
            paint()
            RibaAccount.redeemPromo(field.text.toString().trim()) { answer ->
                sending = false
                when (answer) {
                    is RibaAccount.Promo.Done -> {
                        got = answer.badge
                        typed = ""
                        field.setText("")
                        // The keyboard would cover the badge just received.
                        field.clearFocus()
                        (screen.activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                            .hideSoftInputFromWindow(field.windowToken, 0)
                    }
                    else -> message = text(s, answer)
                }
                if (screen.isShowing) paint()
            }
        }
        button.setOnClickListener { send() }
        field.setOnEditorActionListener { _, action, _ ->
            (action == EditorInfo.IME_ACTION_DONE).also { if (it) send() }
        }
        field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(text: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(text: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(text: Editable?) {
                typed = text?.toString().orEmpty()
                paint()
            }
        })

        root.addView(field, kit.fullWidth(top = kit.dp(20)))
        root.addView(button, kit.fullWidth(top = kit.dp(12)))
        root.addView(status, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        root.addView(result, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        root.addView(kit.note(s.promoNote).apply { gravity = Gravity.CENTER }, kit.fullWidth(top = kit.dp(16)))
        paint()

        if (got == null) field.post {
            field.requestFocus()
            field.setSelection(field.text.length)
            (screen.activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(field, 0)
        }
        return root
    }

    /** The frame the code gave, around your own avatar, and trying it on in the inventory. */
    private fun frameSuccess(screen: RibaScreen, frame: Profiles.Badge): View {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        val side = (kit.dp(72) * app.riba.feature.server.AvatarFrames.SCALE).toInt()
        return kit.vertical().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            background = kit.rounded(p.card, 12)
            setPadding(kit.dp(16), kit.dp(20), kit.dp(16), kit.dp(16))
            layoutParams = kit.fullWidth(top = kit.dp(20))
            addView(app.riba.ui.FramePreview(screen.activity, kit.dp(72), p.divider).apply { show(frame) }, LinearLayout.LayoutParams(side, side))
            addView(kit.text(s.promoFrameDone(frame.name), Tux.Font.BODY_SEMIBOLD).apply {
                gravity = Gravity.CENTER
                setPadding(0, kit.dp(12), 0, 0)
            })
            frame.description.takeIf { it.isNotBlank() }?.let {
                addView(kit.text(it, Tux.Font.P2, p.textSecondary).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, kit.dp(4), 0, 0)
                })
            }
            addView(kit.text(s.promoFrameInInventory, Tux.Font.CAPTION, p.textSecondary).apply {
                gravity = Gravity.CENTER
                setPadding(0, kit.dp(8), 0, 0)
            })
            addView(kit.button(s.promoFrameTry, primary = false) { screen.push(BadgePage(BadgePage.FRAMES, trying = frame.id)) }.apply {
                background = kit.rounded(p.background, 8)
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = kit.dp(16)
            })
        }
    }

    /** The effect the code gave: your name moving that way, and putting it on in Name style. */
    private fun effectSuccess(screen: RibaScreen, effect: Profiles.Badge): View {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        val animation = effect.effect ?: "none"
        val user = app.riba.core.Account.user(app.riba.Riba.env)
        val name = (app.riba.core.Reflect.call(user, "getNickname") as? String)?.takeIf { it.isNotBlank() } ?: "TikTok Riba"
        val style = (RibaAccount.nameStyle() ?: NameStylePage.DEFAULT).copy(animation = animation)
        return kit.vertical().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            background = kit.rounded(p.card, 12)
            setPadding(kit.dp(16), kit.dp(20), kit.dp(16), kit.dp(16))
            layoutParams = kit.fullWidth(top = kit.dp(20))
            addView(NameStylePage.sample(screen, name, style, Tux.Font.LARGE, p.text))
            addView(kit.text(s.promoEffectDone(effect.name), Tux.Font.BODY_SEMIBOLD).apply {
                gravity = Gravity.CENTER
                setPadding(0, kit.dp(12), 0, 0)
            })
            addView(kit.text(s.motionName(animation), Tux.Font.P2, p.textSecondary).apply {
                gravity = Gravity.CENTER
                setPadding(0, kit.dp(4), 0, 0)
            })
            addView(kit.button(s.promoEffectUse, primary = false) { screen.push(NameStylePage(animation)) }.apply {
                background = kit.rounded(p.background, 8)
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = kit.dp(16)
            })
        }
    }

    /** The badge the code gave: its picture, name and what it is for, and showing it next to the name. */
    private fun success(screen: RibaScreen, badge: Profiles.Badge): View {
        if (badge.isFrame) return frameSuccess(screen, badge)
        if (badge.isEffect) return effectSuccess(screen, badge)
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        val shown = RibaAccount.shownBadge() == badge.id
        val size = kit.dp(64)
        val icon = ImageView(screen.activity).apply { setImageDrawable(ProfileBadge.fallback(badge, size)) }
        ProfileBadge.Icons.load(badge.iconUrl) { bitmap ->
            if (bitmap != null) icon.setImageDrawable(BitmapDrawable(screen.activity.resources, bitmap))
        }
        return kit.vertical().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            background = kit.rounded(p.card, 12)
            setPadding(kit.dp(16), kit.dp(20), kit.dp(16), kit.dp(16))
            layoutParams = kit.fullWidth(top = kit.dp(20))
            addView(icon, LinearLayout.LayoutParams(size, size))
            addView(kit.text(s.promoDone(badge.name), Tux.Font.BODY_SEMIBOLD).apply {
                gravity = Gravity.CENTER
                setPadding(0, kit.dp(12), 0, 0)
            })
            badge.description.takeIf { it.isNotBlank() }?.let {
                addView(kit.text(it, Tux.Font.P2, p.textSecondary).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, kit.dp(4), 0, 0)
                })
            }
            addView(kit.text(if (shown) s.promoShown else s.promoInInventory, Tux.Font.CAPTION, p.textSecondary).apply {
                gravity = Gravity.CENTER
                setPadding(0, kit.dp(8), 0, 0)
            })
            if (!shown) {
                lateinit var show: TextView
                show = kit.button(s.promoShowIt, primary = false) {
                    show.isEnabled = false
                    RibaAccount.chooseBadge(badge.id) { ok -> if (screen.isShowing) { if (ok) screen.refresh() else show.isEnabled = true } }
                }.apply { background = kit.rounded(p.background, 8) }
                addView(show, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = kit.dp(16)
                })
            }
        }
    }

    private fun text(s: Strings, answer: RibaAccount.Promo) = when (answer) {
        is RibaAccount.Promo.Done -> when {
            answer.badge.isFrame -> s.promoFrameDone(answer.badge.name)
            answer.badge.isEffect -> s.promoEffectDone(answer.badge.name)
            else -> s.promoDone(answer.badge.name)
        }
        RibaAccount.Promo.NotFound -> s.promoNotFound
        RibaAccount.Promo.Redeemed -> s.promoRedeemed
        RibaAccount.Promo.Used -> s.promoUsed
        RibaAccount.Promo.Owned -> s.promoOwned
        RibaAccount.Promo.Limited -> s.promoLimit
        RibaAccount.Promo.Offline -> s.promoOffline
    }
}
