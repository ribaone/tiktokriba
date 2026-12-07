package app.riba.ui.page

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import app.riba.Riba
import app.riba.core.Account
import app.riba.core.Reflect
import app.riba.feature.server.Feedback
import app.riba.feature.server.RibaAccount
import app.riba.ui.Glyph
import app.riba.ui.Page
import app.riba.ui.Palette
import app.riba.ui.RibaScreen
import app.riba.ui.Strings
import app.riba.ui.Tux

/**
 * "Send feedback": what kind, the text, how to answer, and whether the diary
 * goes with it. It is sent as the Riba account; without one the page says to
 * sign in and sends nothing. Read by the team in the admin panel. What
 * was typed is kept while the page is open, through pages pushed over it.
 */
class FeedbackPage : Page() {
    override fun title(strings: Strings) = strings.feedback

    private var kind = Feedback.Kind.BUG
    private var text = ""
    private var contact = ""
    private var withDiary = true
    private var sending = false
    private var sent = false
    private var message: String? = null

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        screen.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        if (sent) return thanks(screen)
        val root = kit.vertical()

        root.addView(kit.vertical().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(kit.dp(24), kit.dp(20), kit.dp(24), kit.dp(4))
            addView(ImageView(screen.activity).apply {
                setImageDrawable(Glyph.bubble(p.accent))
                background = kit.rounded(Palette.withAlpha(p.accent, 0x1F), 28)
                val pad = kit.dp(14)
                setPadding(pad, pad, pad, pad)
            }, LinearLayout.LayoutParams(kit.dp(56), kit.dp(56)))
            addView(kit.text(s.feedbackHeadline, Tux.Font.LARGE).apply {
                gravity = Gravity.CENTER
                setPadding(0, kit.dp(12), 0, 0)
            })
            addView(kit.text(s.feedbackIntro, Tux.Font.P1, p.textSecondary).apply {
                gravity = Gravity.CENTER
                setLineSpacing(0f, 1.15f)
                setPadding(0, kit.dp(8), 0, 0)
            })
        })

        // The kind: three segments, one chosen.
        val kinds = kit.segments(
            listOf(Feedback.Kind.BUG to s.feedbackBug, Feedback.Kind.IDEA to s.feedbackIdea, Feedback.Kind.OTHER to s.feedbackOther), kind,
        ) {
            kind = it
            withDiary = it == Feedback.Kind.BUG
            screen.refresh()
        }
        root.addView(kinds, kit.fullWidth(top = kit.dp(20)))

        val counter = kit.text("", Tux.Font.SMALL, p.textSecondary).apply { gravity = Gravity.END }
        val button = kit.button(s.feedbackSend) {}
        val status = kit.text("", Tux.Font.P2, Palette.PINK).apply {
            gravity = Gravity.CENTER
            setPadding(kit.dp(16), kit.dp(10), kit.dp(16), 0)
        }
        fun paint() {
            counter.text = "${text.length} / $MAX"
            val ready = text.trim().length >= 3 && !sending && RibaAccount.token() != null
            button.isEnabled = ready
            button.alpha = if (ready) 1f else 0.45f
            (button as TextView).text = if (sending) s.feedbackSending else s.feedbackSend
            status.text = message.orEmpty()
            status.visibility = if (message == null) View.GONE else View.VISIBLE
        }

        val body = kit.field(text, when (kind) {
            Feedback.Kind.BUG -> s.feedbackBugHint
            Feedback.Kind.IDEA -> s.feedbackIdeaHint
            Feedback.Kind.OTHER -> s.feedbackOtherHint
        }, MAX, multiLine = true) {
            text = it
            message = null
            paint()
        }
        root.addView(body, kit.fullWidth(top = kit.dp(12)))
        root.addView(counter, kit.fullWidth(top = kit.dp(4)).apply { marginEnd = kit.dp(20) })
        root.addView(kit.field(contact, s.feedbackContactHint, 200) { contact = it },
            kit.fullWidth(top = kit.dp(8)))

        val signedIn = RibaAccount.token() != null
        val handle = (Reflect.call(Account.user(Riba.env), "getUniqueId") as? String)?.takeIf { it.isNotBlank() }
        root.addView(kit.group(
            null,
            kit.toggle(s.feedbackDiary, s.feedbackDiaryHint, Glyph.document(p.text), withDiary) { withDiary = it },
            note = if (signedIn) s.feedbackAsAccount(handle) else s.feedbackNoAccount,
        ))

        button.setOnClickListener {
            if (sending || text.trim().length < 3) return@setOnClickListener
            sending = true
            message = null
            paint()
            (screen.activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                .hideSoftInputFromWindow(button.windowToken, 0)
            Feedback.send(kind, text, contact, withDiary) { result ->
                sending = false
                when (result) {
                    Feedback.Sent.Done -> {
                        sent = true
                        text = ""
                    }
                    Feedback.Sent.TooOften -> message = s.feedbackTooOften
                    Feedback.Sent.Offline -> message = s.promoOffline
                    Feedback.Sent.SignedOut -> message = s.feedbackNoAccount
                    is Feedback.Sent.Refused -> message = s.feedbackRefused
                }
                if (screen.isTop(this)) screen.refresh()
            }
        }
        root.addView(button, kit.fullWidth(top = kit.dp(20)))
        root.addView(status, kit.fullWidth())
        root.addView(kit.note(s.feedbackNote).apply { gravity = Gravity.CENTER }, kit.fullWidth(top = kit.dp(4)))
        paint()
        return root
    }

    private fun thanks(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        return kit.vertical().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(kit.dp(24), kit.dp(56), kit.dp(24), kit.dp(24))
            addView(ImageView(screen.activity).apply {
                setImageDrawable(Glyph.check(p.accent))
                background = kit.rounded(Palette.withAlpha(p.accent, 0x26), 40)
                val pad = kit.dp(22)
                setPadding(pad, pad, pad, pad)
                scaleX = 0.6f
                scaleY = 0.6f
                alpha = 0f
                animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(320)
                    .setInterpolator(android.view.animation.OvershootInterpolator(2f)).start()
            }, LinearLayout.LayoutParams(kit.dp(88), kit.dp(88)))
            addView(kit.text(s.feedbackThanks, Tux.Font.LARGE).apply {
                gravity = Gravity.CENTER
                setPadding(0, kit.dp(18), 0, kit.dp(8))
            })
            addView(kit.text(s.feedbackThanksText, Tux.Font.P1, p.textSecondary).apply {
                gravity = Gravity.CENTER
                setLineSpacing(0f, 1.15f)
            })
            addView(kit.button(s.feedbackMore, primary = false) {
                sent = false
                screen.refresh()
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = kit.dp(28) })
        }
    }

    private companion object {
        const val MAX = 4000
    }
}
