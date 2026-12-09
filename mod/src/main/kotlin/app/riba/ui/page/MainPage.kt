package app.riba.ui.page

import android.graphics.BitmapFactory
import android.graphics.Outline
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.LinearLayout
import app.riba.Riba
import app.riba.core.Prefs
import app.riba.feature.chat.GameScore
import app.riba.feature.region.Countries
import app.riba.feature.theme.ThemeEngine
import app.riba.hook.Hooks
import app.riba.ui.Glyph
import app.riba.ui.InputSheet
import app.riba.ui.Page
import app.riba.ui.Palette
import app.riba.ui.RibaScreen
import app.riba.ui.Sheet
import app.riba.ui.Strings
import app.riba.ui.Tux

class MainPage : Page() {
    override fun title(strings: Strings) = strings.modName

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        val root = kit.vertical()

        root.addView(hero(screen))
        if (!Hooks.ready) root.addView(kit.note(s.hooksOff).apply { setTextColor(Palette.PINK) })

        val country = Countries.byIso(Prefs.region)
        root.addView(
            kit.group(
                s.sectionRegion,
                kit.row(
                    title = s.country,
                    subtitle = s.countryHint,
                    icon = Glyph.globe(p.text),
                    value = country?.let { "${it.flag} ${it.displayName(s.locale)}" } ?: s.countryOff,
                ) { screen.push(RegionPage()) },
                note = s.regionNote,
            ),
        )

        root.addView(
            kit.group(
                s.sectionFeed,
                kit.toggle(s.noAds, s.noAdsHint, Glyph.noAds(p.text), Prefs.noAds) { Prefs.noAds = it },
                kit.row(s.sponsorBlock, s.sponsorBlockHint, Glyph.seek(p.text)) { screen.push(AdWordsPage()) },
                kit.toggle(s.seekEverywhere, s.seekEverywhereHint, Glyph.seek(p.text), Prefs.seekEverywhere) { Prefs.seekEverywhere = it },
                kit.toggle(s.maxQuality, s.maxQualityHint, Glyph.quality(p.text), Prefs.maxQuality) { Prefs.maxQuality = it },
                kit.toggle(s.noDoubleTap, s.noDoubleTapHint, Glyph.heart(p.text), Prefs.noDoubleTap) { Prefs.noDoubleTap = it },
                kit.toggle(s.uploadQuality, s.uploadQualityHint, Glyph.quality(p.text), Prefs.uploadQuality) { Prefs.uploadQuality = it },
                kit.toggle(s.avatarProfile, s.avatarProfileHint, Glyph.person(p.text), Prefs.avatarProfile) { Prefs.avatarProfile = it },
                kit.toggle(s.soundSeek, s.soundSeekHint, Glyph.note(p.text), Prefs.soundSeek) { Prefs.soundSeek = it },
                kit.toggle(s.timecodes, s.timecodesHint, Glyph.seek(p.text), Prefs.timecodes) { Prefs.timecodes = it },
                kit.row(s.timeDisplay, s.timeDisplayHint, Glyph.clock(p.text), value = timeLabel(s)) { screen.push(TimePage()) },
                kit.row(s.filters, s.filtersHint, Glyph.filter(p.text)) { screen.push(FiltersPage()) },
            ),
        )

        root.addView(
            kit.group(
                s.sectionCustomize,
                kit.row(s.customize, s.customizeHint, Glyph.palette(p.text), value = if (Prefs.theme == ThemeEngine.MATERIAL) s.themeMaterial else s.themeTikTok) {
                    screen.push(ThemePage())
                },
                kit.row(s.ownProfile, s.ownProfileHint, Glyph.person(p.text), value = if (app.riba.feature.profile.OwnProfile.active) s.on else null) {
                    screen.push(OwnProfilePage())
                },
                kit.row(s.langs, s.langsHint, Glyph.text(p.text), value = app.riba.feature.lang.LangEngine.active?.name) { screen.push(LanguagesPage()) },
            ),
        )

        root.addView(
            kit.group(
                s.sectionInterface,
                kit.toggle(s.hideLiveButton, s.hideLiveButtonHint, Glyph.live(p.text), Prefs.hideLiveButton) { Prefs.hideLiveButton = it },
                kit.toggle(s.hideShop, s.hideShopHint, Glyph.bag(p.text), Prefs.hideShop) { Prefs.hideShop = it },
                kit.toggle(s.hideSurveys, s.hideSurveysHint, Glyph.check(p.text), Prefs.hideSurveys) { Prefs.hideSurveys = it },
                kit.toggle(s.hideHints, s.hideHintsHint, Glyph.bubble(p.text), Prefs.hideHints) { Prefs.hideHints = it },
                kit.toggle(s.noBreaks, s.noBreaksHint, Glyph.moon(p.text), Prefs.noBreaks) { Prefs.noBreaks = it },
                note = s.restartToApply,
            ),
        )

        root.addView(
            kit.group(
                s.sectionChats,
                kit.row(s.streaks, s.streaksHint, Glyph.flame(p.text), value = if (Prefs.autoStreak) s.on else null) { screen.push(StreaksPage()) },
                kit.row(s.deleted, s.deletedMenuHint, Glyph.trash(p.text), value = if (Prefs.keepDeleted) s.on else null) { screen.push(DeletedPage()) },
                kit.row(s.gameScore, s.gameScoreHint, Glyph.gamepad(p.text), value = Prefs.gameScore.takeIf { it > 0 }?.toString() ?: s.gameScoreReal) { askGameScore(screen) },
            ),
        )

        root.addView(
            kit.group(
                s.sectionLinks,
                kit.toggle(s.cleanLinks, s.cleanLinksHint, Glyph.link(p.text), Prefs.cleanLinks) { Prefs.cleanLinks = it },
                kit.toggle(s.externalBrowser, s.externalBrowserHint, Glyph.browser(p.text), Prefs.externalBrowser) { Prefs.externalBrowser = it },
            ),
        )

        root.addView(
            kit.group(
                s.sectionPrivacy,
                kit.row(s.ghost, s.ghostHint, Glyph.ghost(p.text), value = if (Prefs.ghost) s.on else null) { screen.push(GhostPage()) },
                kit.row(s.device, s.deviceHint, Glyph.shield(p.text), value = if (Prefs.spoofIds) s.on else null) { screen.push(DevicePage()) },
                kit.row(
                    s.analytics,
                    s.telemetryMenuHint,
                    Glyph.shield(p.text),
                    value = if (Prefs.sendAppLog && Prefs.sendAppsFlyer && Prefs.sendFirebase) null else s.limited,
                ) { screen.push(TelemetryPage()) },
            ),
        )

        root.addView(
            kit.group(
                s.sectionExperiments,
                kit.row(s.abFlags, s.abFlagsHint, Glyph.bolt(p.text), value = Prefs.flagOverrides.size.takeIf { it > 0 }?.let(s::flagsChanged)) { screen.push(AbPage()) },
            ),
        )

        root.addView(
            kit.group(
                s.sectionAbout,
                kit.row(s.diary, s.diaryHint, Glyph.document(p.text)) { screen.push(DiaryPage()) },
                kit.row(s.updatesTitle, s.updatesMenuHint, Glyph.download(p.text), value = updatesLabel(s)) { screen.push(UpdatesPage()) },
                kit.row(s.feedback, s.feedbackHint, Glyph.bubble(p.text)) { screen.push(FeedbackPage()) },
                kit.row(s.setupAgain, s.setupAgainHint, Glyph.info(p.text), end = null) {
                    Prefs.setSetupPending(true)
                    RibaScreen.restartTikTok(screen.activity)
                },
                kit.row(s.restart, icon = Glyph.restart(p.text), end = null) { RibaScreen.restartTikTok(screen.activity) },
            ),
        )
        return root
    }

    private fun askGameScore(screen: RibaScreen) {
        val s = screen.strings
        val now = Prefs.gameScore
        fun save(score: Int) {
            Prefs.gameScore = score
            screen.refresh()
        }
        InputSheet.show(
            screen.activity, s.gameScore, s.gameScoreField, s.saveTitle,
            extra = InputSheet.Extra(
                value = if (now > 0) now.toString() else "",
                note = s.gameScoreNote,
                number = true,
                max = GameScore.MAX.toString().length,
                buttons = if (now > 0) listOf(Sheet.Button(s.gameScoreOff) { save(0) }) else emptyList(),
                refuse = { text -> s.gameScoreBad.takeIf { (text.toIntOrNull() ?: 0) !in 1..GameScore.MAX } },
            ),
        ) { save(it.toInt()) }
    }

    /** The version, or "update" when the last check found one. */
    private fun updatesLabel(s: Strings) =
        if (app.riba.feature.server.Updates.last is app.riba.feature.server.Updates.Result.Available) s.updatesAvailable else Riba.version

    private fun timeLabel(s: Strings) = when (app.riba.feature.text.TimeStyle.current()) {
        app.riba.feature.text.TimeStyle.TIKTOK -> s.timeTikTok
        app.riba.feature.text.TimeStyle.EXACT -> s.timeExact
        app.riba.feature.text.TimeStyle.DATE -> s.timeDate
        app.riba.feature.text.TimeStyle.NUMERIC -> s.timeNumeric
        app.riba.feature.text.TimeStyle.BOTH -> s.timeBoth
    }

    private fun hero(screen: RibaScreen): View {
        val kit = screen.kit
        val logo = ImageView(screen.activity).apply {
            runCatching {
                screen.activity.assets.open("riba/logo.png").use { setImageBitmap(BitmapFactory.decodeStream(it)) }
            }
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) = outline.setOval(0, 0, view.width, view.height)
            }
        }
        return kit.vertical().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, kit.dp(16), 0, kit.dp(4))
            addView(logo, LinearLayout.LayoutParams(kit.dp(72), kit.dp(72)))
            addView(kit.text("TikTok Riba", Tux.Font.LARGE).apply {
                gravity = Gravity.CENTER
                setPadding(0, kit.dp(12), 0, 0)
            })
            addView(
                kit.text("${Riba.version} · TikTok ${Riba.env.target.tiktokVersion}", Tux.Font.CAPTION, screen.palette.textSecondary)
                    .apply {
                        gravity = Gravity.CENTER
                        setPadding(0, kit.dp(4), 0, 0)
                    },
            )
        }
    }
}
