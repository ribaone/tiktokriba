package app.riba.ui.page

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.res.ColorStateList
import android.text.TextUtils
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import app.riba.BuildConfig
import app.riba.Riba
import app.riba.core.Prefs
import app.riba.feature.server.Updates
import app.riba.ui.Glyph
import app.riba.ui.Page
import app.riba.ui.Palette
import app.riba.ui.RibaScreen
import app.riba.ui.Strings
import app.riba.ui.Tux
import java.text.DateFormat
import java.util.Date

/**
 * "Updates": where this build stands, checked when the page opens. A newer
 * release is shown here with its changelog and the download (the post with
 * the APK in the channel); below, this build's details, the
 * automatic check, and "What's new": the channel's releases, each one shown
 * only when its manifest carries the release key's signature, like an update.
 */
class UpdatesPage : Page() {
    override fun title(strings: Strings) = strings.updatesTitle

    private var result: Updates.Result? = Updates.last
    private var checking = false
    private var history: List<Updates.Entry>? = null
    private var historyFailed = false
    private var asked = false
    private val expanded = mutableSetOf<String>()

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        if (!asked) {
            asked = true
            check(screen)
            Updates.history { list ->
                history = list
                historyFailed = list == null
                if (screen.isTop(this)) screen.refresh()
            }
        }
        val root = kit.vertical()
        root.addView(hero(screen))

        (result as? Updates.Result.Available)?.release?.let { release ->
            root.addView(kit.group(
                null,
                kit.vertical().apply {
                    setPadding(kit.dp(16), kit.dp(16), kit.dp(16), kit.dp(16))
                    addView(LinearLayout(screen.activity).apply {
                        gravity = Gravity.CENTER_VERTICAL
                        addView(kit.text(s.updateVersion(release.versionName), Tux.Font.BODY_SEMIBOLD),
                            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                        if (release.mandatory) addView(chip(screen, s.updateMandatory, Palette.PINK))
                    })
                    if (release.changelog.isNotBlank()) {
                        addView(kit.text(release.changelog.trim(), Tux.Font.P2, p.textSecondary).apply {
                            setLineSpacing(0f, 1.2f)
                            setPadding(0, kit.dp(10), 0, 0)
                        })
                    }
                    addView(kit.button(s.updateDownload) { Updates.open(screen.activity, release.postUrl) },
                        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = kit.dp(16) })
                },
                note = s.updateDownloadHint,
            ))
        }

        root.addView(kit.group(
            s.updatesThisBuild,
            kit.row(s.updatesModVersion, icon = Glyph.info(p.text), value = Riba.version, end = null),
            kit.row(s.updatesVersionCode, icon = Glyph.document(p.text), value = BuildConfig.RIBA_VERSION_CODE.toString(), end = null),
            kit.row(s.updatesTikTok, icon = Glyph.note(p.text), value = Riba.env.target.tiktokVersion, end = null),
            kit.row(s.updatesChannel, icon = Glyph.link(p.text), value = if (Updates.channel == "dev") s.channelDev else s.channelStable, end = null),
        ))

        if (Updates.enabled) {
            root.addView(kit.group(
                null,
                kit.toggle(s.updatesAuto, s.updatesAutoHint, Glyph.clock(p.text), Prefs.autoUpdates) { Prefs.autoUpdates = it },
            ))
        }

        root.addView(whatsNew(screen))

        root.addView(kit.group(
            null,
            kit.row(s.feedback, s.feedbackHint, Glyph.bubble(p.text)) { screen.push(FeedbackPage()) },
            kit.row(s.updatesChannelLink, "t.me/tikriba", Glyph.browser(p.text)) { Updates.open(screen.activity, "https://t.me/tikriba") },
        ))
        return root
    }

    private fun check(screen: RibaScreen) {
        if (checking) return
        checking = true
        Updates.checkNow { answer ->
            checking = false
            result = answer
            if (screen.isTop(this)) screen.refresh()
        }
    }

    /** The state as a large mark in the accent colour, a line and when the server last answered. */
    private fun hero(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        val state = if (checking) null else result
        val tone = when (state) {
            is Updates.Result.Available -> p.accent
            Updates.Result.Failed -> Palette.PINK
            else -> p.accent
        }
        val badge = FrameLayout(screen.activity).apply {
            background = kit.rounded(Palette.withAlpha(tone, 0x26), 40)
            if (state == null) {
                addView(ProgressBar(screen.activity).apply {
                    isIndeterminate = true
                    indeterminateTintList = ColorStateList.valueOf(tone)
                }, FrameLayout.LayoutParams(kit.dp(40), kit.dp(40), Gravity.CENTER))
            } else {
                val glyph = when (state) {
                    Updates.Result.UpToDate -> Glyph.check(tone)
                    is Updates.Result.Available -> Glyph.download(tone)
                    Updates.Result.Failed -> Glyph.warning(tone)
                    Updates.Result.Off -> Glyph.info(tone)
                }
                addView(ImageView(screen.activity).apply { setImageDrawable(glyph) },
                    FrameLayout.LayoutParams(kit.dp(44), kit.dp(44), Gravity.CENTER))
            }
        }
        if (state is Updates.Result.Available) {
            // A slow breath on the mark: something is waiting.
            val breath = ObjectAnimator.ofFloat(badge, View.SCALE_X, 1f, 1.06f).apply {
                duration = 1100
                repeatMode = ValueAnimator.REVERSE
                repeatCount = ValueAnimator.INFINITE
                addUpdateListener { badge.scaleY = badge.scaleX }
            }
            badge.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) = breath.start()
                override fun onViewDetachedFromWindow(v: View) = breath.cancel()
            })
        }
        val title = when (state) {
            null -> s.checking
            Updates.Result.UpToDate -> s.updatesLatest
            is Updates.Result.Available -> if (state.release.mandatory) s.updateRequired else s.updatesAvailable
            Updates.Result.Failed -> s.updatesFailed
            Updates.Result.Off -> s.updatesOff
        }
        val checked = Prefs.updatesCheckedAt
        val sub = when {
            state == Updates.Result.Off -> s.updatesOffHint
            checked > 0 && System.currentTimeMillis() - checked < 60_000 -> s.updatesCheckedNow
            checked > 0 -> s.updatesChecked(
                DateUtils.getRelativeTimeSpanString(checked, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
            )
            else -> "TikTok Riba ${Riba.version}"
        }
        return kit.vertical().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(kit.dp(24), kit.dp(24), kit.dp(24), kit.dp(8))
            addView(badge, LinearLayout.LayoutParams(kit.dp(88), kit.dp(88)))
            addView(kit.text(title, Tux.Font.LARGE).apply {
                gravity = Gravity.CENTER
                setPadding(0, kit.dp(16), 0, kit.dp(6))
            })
            addView(kit.text(sub, Tux.Font.P2, p.textSecondary).apply { gravity = Gravity.CENTER })
            if (state != null && state != Updates.Result.Off) {
                addView(kit.text(s.updatesCheckAgain, Tux.Font.P1_SEMIBOLD, p.accent).apply {
                    gravity = Gravity.CENTER
                    minHeight = kit.dp(40)
                    setPadding(kit.dp(20), 0, kit.dp(20), 0)
                    background = kit.ripple(mask = kit.rounded(0xFFFFFFFF.toInt(), 20))
                    setOnClickListener {
                        check(screen)
                        screen.refresh()
                    }
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = kit.dp(10) })
            }
        }
    }

    /** The channel's releases with their changelogs; this build's marked, long ones folded. */
    private fun whatsNew(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        val list = history
        val dates = DateFormat.getDateInstance(DateFormat.MEDIUM, s.locale)
        val rows: List<View> = when {
            !Updates.enabled -> listOf(kit.row(s.updatesOff, end = null))
            list == null && historyFailed -> listOf(kit.row(s.updatesHistoryFailed, end = null))
            list == null -> listOf(kit.row(s.checking, end = null))
            list.isEmpty() -> listOf(kit.row(s.updatesHistoryEmpty, end = null))
            else -> list.map { entry ->
                val r = entry.release
                val mine = r.versionCode == BuildConfig.RIBA_VERSION_CODE
                val long = r.changelog.lines().size > 4 || r.changelog.length > 240
                val open = r.id in expanded
                kit.vertical().apply {
                    setPadding(kit.dp(16), kit.dp(14), kit.dp(16), kit.dp(14))
                    addView(LinearLayout(screen.activity).apply {
                        gravity = Gravity.CENTER_VERTICAL
                        addView(kit.text(r.versionName, Tux.Font.BODY_SEMIBOLD))
                        if (mine) addView(chip(screen, s.updatesYours, p.accent), LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = kit.dp(8) })
                        if (r.mandatory) addView(chip(screen, s.updateMandatory, Palette.PINK), LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = kit.dp(8) })
                        addView(View(screen.activity), LinearLayout.LayoutParams(0, 1, 1f))
                        entry.publishedAt?.let { addView(kit.text(dates.format(Date(it)), Tux.Font.CAPTION, p.textSecondary)) }
                    })
                    if (r.changelog.isNotBlank()) {
                        addView(kit.text(r.changelog.trim(), Tux.Font.P2, p.textSecondary).apply {
                            setLineSpacing(0f, 1.2f)
                            setPadding(0, kit.dp(8), 0, 0)
                            if (long && !open) {
                                maxLines = 4
                                ellipsize = TextUtils.TruncateAt.END
                            }
                        })
                    }
                    if (long) {
                        addView(kit.text(if (open) s.updatesLess else s.updatesMore, Tux.Font.CAPTION_SEMIBOLD, p.accent).apply {
                            setPadding(0, kit.dp(8), 0, 0)
                        })
                        background = kit.ripple()
                        setOnClickListener {
                            if (!expanded.remove(r.id)) expanded += r.id
                            screen.refresh()
                        }
                    }
                }
            }
        }
        return kit.group(s.updatesWhatsNew, *rows.toTypedArray())
    }

    private fun chip(screen: RibaScreen, label: String, color: Int) = screen.kit.text(label, Tux.Font.SMALL, color).apply {
        val kit = screen.kit
        background = kit.rounded(Palette.withAlpha(color, 0x26), 10)
        setPadding(kit.dp(8), kit.dp(3), kit.dp(8), kit.dp(3))
    }
}
