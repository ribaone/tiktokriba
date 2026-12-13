package app.riba.ui.page

import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.view.ViewGroup
import app.riba.ui.RibaHero
import android.widget.LinearLayout
import app.riba.Riba
import app.riba.core.Prefs
import app.riba.feature.region.Countries
import app.riba.feature.theme.ThemeEngine
import app.riba.hook.Hooks
import app.riba.testtools.TestPrefs
import app.riba.testtools.TestTools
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

    /** The search text, kept while pages above are open. */
    private var query = ""

    /** One setting: its row, and the words it is found by. */
    class Entry(val title: String, val hint: String?, val keys: List<String>, val view: View) {
        fun matches(words: List<String>): Boolean {
            val text = (listOf(title, hint.orEmpty()) + keys).joinToString(" ").lowercase()
            return words.all { it in text }
        }
    }

    /** A category: a tile on the main page, a page of its own. */
    class Section(val title: String, val icon: Drawable, val note: String? = null, val entries: List<Entry>)

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        val root = kit.vertical()

        root.addView(hero(screen))
        if (!Hooks.ready) root.addView(kit.note(s.hooksOff).apply { setTextColor(Palette.PINK) })

        val body = kit.vertical()
        fun fill() {
            body.removeAllViews()
            val words = query.lowercase().split(' ').filter { it.isNotBlank() }
            if (words.isEmpty()) {
                body.addView(tiles(screen))
                return
            }
            var found = 0
            for (section in sections(screen)) {
                val hits = section.entries.filter { it.matches(words) }
                if (hits.isEmpty()) continue
                found += hits.size
                body.addView(kit.group(section.title, *hits.map { it.view }.toTypedArray()))
            }
            if (found == 0) body.addView(kit.note(s.searchNothing).apply { setPadding(kit.dp(16), kit.dp(20), kit.dp(16), kit.dp(4)) })
        }
        root.addView(kit.field(query, s.searchSettings, 60) { text ->
            if (text == query) return@field
            query = text
            fill()
        }.apply {
            setCompoundDrawablesRelativeWithIntrinsicBounds(Glyph.search(p.textSecondary).apply { setBounds(0, 0, kit.dp(20), kit.dp(20)) }, null, null, null)
            compoundDrawablePadding = kit.dp(10)
        }, kit.fullWidth(top = kit.dp(12)))
        root.addView(body)
        fill()

        // Languages are easy to miss inside Riba account: a way in from the bottom of the menu too.
        val lang = app.riba.feature.lang.LangEngine.active?.name
        root.addView(kit.button(if (lang != null) "${s.langs} · $lang" else s.langs, primary = false) { screen.push(LanguagesPage()) }.apply {
            setCompoundDrawablesRelativeWithIntrinsicBounds(Glyph.text(p.text).apply { setBounds(0, 0, kit.dp(18), kit.dp(18)) }, null, null, null)
            compoundDrawablePadding = kit.dp(8)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }, kit.fullWidth(top = kit.dp(24)))
        root.addView(kit.button(s.supportDev) { screen.push(SupporterPage(null)) }.apply {
            setCompoundDrawablesRelativeWithIntrinsicBounds(Glyph.heart(p.onAccent, fill = true).apply { setBounds(0, 0, kit.dp(18), kit.dp(18)) }, null, null, null)
            compoundDrawablePadding = kit.dp(8)
        }, kit.fullWidth(top = kit.dp(10)))
        root.addView(View(screen.activity), LinearLayout.LayoutParams(1, kit.dp(16)))
        return root
    }

    /** The categories as tiles, three to a line. */
    private fun tiles(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val grid = kit.vertical().apply { setPadding(kit.dp(12), kit.dp(8), kit.dp(12), 0) }
        var line: LinearLayout? = null
        val all = sections(screen)
        all.forEachIndexed { i, section ->
            if (i % 3 == 0) line = LinearLayout(screen.activity).also { grid.addView(it) }
            line!!.addView(kit.vertical().apply {
                gravity = Gravity.CENTER
                minimumHeight = kit.dp(88)
                setPadding(kit.dp(6), kit.dp(14), kit.dp(6), kit.dp(12))
                background = kit.ripple(kit.rounded(p.card, 14), kit.rounded(0xFFFFFFFF.toInt(), 14))
                isClickable = true
                setOnClickListener { screen.push(SectionPage(i, section.title)) }
                addView(kit.icon(section.icon, 26))
                addView(kit.text(section.title, Tux.Font.CAPTION_SEMIBOLD).apply {
                    gravity = Gravity.CENTER
                    maxLines = 2
                    setPadding(0, kit.dp(8), 0, 0)
                })
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(kit.dp(4), kit.dp(4), kit.dp(4), kit.dp(4))
            })
        }
        while ((line?.childCount ?: 3) % 3 != 0) line?.addView(View(screen.activity), LinearLayout.LayoutParams(0, 1, 1f).apply {
            setMargins(kit.dp(4), 0, kit.dp(4), 0)
        })
        return grid
    }

    /** One category's settings. */
    class SectionPage(private val index: Int, private val name: String) : Page() {
        override fun title(strings: Strings) = name

        override fun build(screen: RibaScreen): View {
            val section = sections(screen)[index]
            return screen.kit.vertical(screen.kit.group(null, *section.entries.map { it.view }.toTypedArray(), note = section.note))
        }
    }

    companion object {
        /** Every setting of the main menu, by category; rows are made fresh on each call. */
        fun sections(screen: RibaScreen): List<Section> {
            val kit = screen.kit
            val p = screen.palette
            val s = screen.strings
            fun row(title: String, hint: String?, icon: Drawable, value: String? = null, keys: List<String> = emptyList(), open: () -> Unit) =
                Entry(title, hint, keys, kit.row(title, hint, icon, value = value) { open() })
            fun toggle(title: String, hint: String?, icon: Drawable, on: Boolean, keys: List<String> = emptyList(), set: (Boolean) -> Unit) =
                Entry(title, hint, keys, kit.toggle(title, hint, icon, on, set))
            val country = Countries.byIso(Prefs.region)
            return listOf(
                Section(s.sectionFeed, Glyph.seek(p.text), entries = listOf(
                    toggle(s.noAds, s.noAdsHint, Glyph.noAds(p.text), Prefs.noAds) { Prefs.noAds = it },
                    row(s.sponsorBlock, s.sponsorBlockHint, Glyph.seek(p.text)) { screen.push(AdWordsPage()) },
                    toggle(s.seekEverywhere, s.seekEverywhereHint, Glyph.seek(p.text), Prefs.seekEverywhere) { Prefs.seekEverywhere = it },
                    toggle(s.maxQuality, s.maxQualityHint, Glyph.quality(p.text), Prefs.maxQuality) { Prefs.maxQuality = it },
                    toggle(s.noDoubleTap, s.noDoubleTapHint, Glyph.heart(p.text), Prefs.noDoubleTap) { Prefs.noDoubleTap = it },
                    row(s.edgeSeek, s.edgeSeekHint, Glyph.seek(p.text), value = if (Prefs.edgeSeek) s.seconds(Prefs.edgeSeekSeconds) else null) {
                        screen.push(EdgeSeekPage())
                    },
                    toggle(s.uploadQuality, s.uploadQualityHint, Glyph.quality(p.text), Prefs.uploadQuality) { Prefs.uploadQuality = it },
                    toggle(s.avatarProfile, s.avatarProfileHint, Glyph.person(p.text), Prefs.avatarProfile) { Prefs.avatarProfile = it },
                    toggle(s.soundSeek, s.soundSeekHint, Glyph.note(p.text), Prefs.soundSeek) { Prefs.soundSeek = it },
                    toggle(s.timecodes, s.timecodesHint, Glyph.seek(p.text), Prefs.timecodes) { Prefs.timecodes = it },
                    row(s.timeDisplay, s.timeDisplayHint, Glyph.clock(p.text), value = timeLabel(s)) { screen.push(TimePage()) },
                    row(s.filters, s.filtersHint, Glyph.filter(p.text)) { screen.push(FiltersPage()) },
                )),
                Section(s.sectionCustomize, Glyph.palette(p.text), entries = listOf(
                    row(s.customize, s.customizeHint, Glyph.palette(p.text), value = if (Prefs.theme == ThemeEngine.MATERIAL) s.themeMaterial else s.themeTikTok,
                        keys = listOf(s.themeMaterial, s.themeTikTok)) { screen.push(ThemePage()) },
                    row(s.ownProfile, s.ownProfileHint, Glyph.person(p.text), value = if (app.riba.feature.profile.OwnProfile.active) s.on else null) {
                        screen.push(OwnProfilePage())
                    },
                    row(s.profileLook, s.profileLookHint, Glyph.person(p.text),
                        value = if (Prefs.profileColumns != 3 || Prefs.hideCounts || Prefs.exactCounts) s.on else null,
                        keys = listOf(s.exactCounts, s.exactCountsHint, s.hideCounts, s.profileColumns)) { screen.push(ProfileLookPage()) },
                    row(s.avatarShape, s.avatarShapeHint, Glyph.person(p.text),
                        value = Prefs.avatarShape.takeIf { it != "circle" }?.let(s::avatarShapeName),
                        keys = listOf(s.avatarShapeName("hammer"), s.avatarShapeName("cookie4"))) { screen.push(AvatarShapePage()) },
                    row(s.loaders, s.loadersHint, Glyph.palette(p.text), value = if (Prefs.loaderStyle != "tiktok") s.on else null,
                        keys = listOf(s.loaderShapes, s.loaderDots, s.loaderImage)) { screen.push(LoaderPage()) },
                    row(s.splash, s.splashHint, Glyph.palette(p.text), value = if (Prefs.splash != "tiktok") s.on else null) { screen.push(SplashPage()) },
                    row(s.appIcon, s.appIconHint, Glyph.palette(p.text)) { screen.push(AppIconPage()) },
                    row(s.langs, s.langsHint, Glyph.text(p.text), value = app.riba.feature.lang.LangEngine.active?.name) { screen.push(LanguagesPage()) },
                )),
                Section(s.sectionInterface, Glyph.dock(p.text), note = s.restartToApply, entries = listOf(
                    toggle(s.hideLiveButton, s.hideLiveButtonHint, Glyph.live(p.text), Prefs.hideLiveButton) { Prefs.hideLiveButton = it },
                    toggle(s.hideShop, s.hideShopHint, Glyph.bag(p.text), Prefs.hideShop) { Prefs.hideShop = it },
                    toggle(s.hideSurveys, s.hideSurveysHint, Glyph.check(p.text), Prefs.hideSurveys) { Prefs.hideSurveys = it },
                    toggle(s.hideHints, s.hideHintsHint, Glyph.bubble(p.text), Prefs.hideHints) { Prefs.hideHints = it },
                    toggle(s.noBreaks, s.noBreaksHint, Glyph.moon(p.text), Prefs.noBreaks) { Prefs.noBreaks = it },
                )),
                Section(s.sectionChats, Glyph.bubble(p.text), entries = listOf(
                    row(s.streaks, s.streaksHint, Glyph.flame(p.text), value = if (Prefs.autoStreak) s.on else null) { screen.push(StreaksPage()) },
                    row(s.deleted, s.deletedMenuHint, Glyph.trash(p.text), value = if (Prefs.keepDeleted) s.on else null) { screen.push(DeletedPage()) },
                    row(s.gameScore, s.gameScoreHint, Glyph.gamepad(p.text), value = Prefs.gameScore.takeIf { it != 0L }?.toString() ?: s.gameScoreReal) {
                        askGameScore(screen)
                    },
                )),
                Section(s.sectionLinks, Glyph.link(p.text), entries = listOf(
                    toggle(s.cleanLinks, s.cleanLinksHint, Glyph.link(p.text), Prefs.cleanLinks) { Prefs.cleanLinks = it },
                    toggle(s.externalBrowser, s.externalBrowserHint, Glyph.browser(p.text), Prefs.externalBrowser) { Prefs.externalBrowser = it },
                )),
                Section(s.sectionPrivacy, Glyph.shield(p.text), entries = listOf(
                    row(s.ghost, s.ghostHint, Glyph.ghost(p.text), value = if (Prefs.ghost) s.on else null) { screen.push(GhostPage()) },
                    row(s.device, s.deviceHint, Glyph.shield(p.text), value = if (Prefs.spoofIds) s.on else null) { screen.push(DevicePage()) },
                    row(s.analytics, s.telemetryMenuHint, Glyph.shield(p.text),
                        value = if (Prefs.sendAppLog && Prefs.sendAppsFlyer && Prefs.sendFirebase) null else s.limited) { screen.push(TelemetryPage()) },
                )),
                Section(s.sectionRegion, Glyph.globe(p.text), note = s.regionNote, entries = listOf(
                    row(s.country, s.countryHint, Glyph.globe(p.text), value = country?.let { "${it.flag} ${it.displayName(s.locale)}" } ?: s.countryOff) {
                        screen.push(RegionPage())
                    },
                )),
                Section(s.sectionExperiments, Glyph.bolt(p.text), entries = listOf(
                    row(s.abFlags, s.abFlagsHint, Glyph.bolt(p.text), value = Prefs.flagOverrides.size.takeIf { it > 0 }?.let(s::flagsChanged)) { screen.push(AbPage()) },
                ) + testTools(screen)),
                Section(s.sectionAbout, Glyph.info(p.text), entries = listOf(
                    row(s.diary, s.diaryHint, Glyph.document(p.text)) { screen.push(DiaryPage()) },
                    row(s.updatesTitle, s.updatesMenuHint, Glyph.download(p.text), value = updatesLabel(s)) { screen.push(UpdatesPage()) },
                    row(s.feedback, s.feedbackHint, Glyph.bubble(p.text)) { screen.push(FeedbackPage()) },
                    Entry(s.setupAgain, s.setupAgainHint, emptyList(), kit.row(s.setupAgain, s.setupAgainHint, Glyph.info(p.text), end = null) {
                        Prefs.setSetupPending(true)
                        RibaScreen.restartTikTok(screen.activity)
                    }),
                    Entry(s.restart, null, emptyList(), kit.row(s.restart, icon = Glyph.restart(p.text), end = null) { RibaScreen.restartTikTok(screen.activity) }),
                )),
            )
        }

        /** The test tools: a switch (from the next start), and their page once they run. */
        private fun testTools(screen: RibaScreen): List<Entry> {
            val kit = screen.kit
            val p = screen.palette
            val s = screen.strings
            val on = TestPrefs.enabled(screen.activity)
            val toggle = Entry(s.testTools, s.testToolsHint, emptyList(), kit.toggle(s.testTools, s.testToolsHint, Glyph.chart(p.text), on) {
                TestPrefs.setEnabled(screen.activity, it)
                screen.refresh()
            })
            if (!on) return listOf(toggle)
            if (!TestTools.installed) {
                return listOf(toggle, Entry(s.testToolsRestart, null, emptyList(),
                    kit.row(s.testToolsRestart, icon = Glyph.restart(p.text), end = null) { RibaScreen.restartTikTok(screen.activity) }))
            }
            return listOf(toggle, Entry(s.testToolsOpen, s.testToolsOpenHint, emptyList(),
                kit.row(s.testToolsOpen, s.testToolsOpenHint, Glyph.bolt(p.text)) { screen.push(app.riba.testtools.page.ToolsPage()) }))
        }

        private fun askGameScore(screen: RibaScreen) {
            val s = screen.strings
            val now = Prefs.gameScore
            fun save(score: Long) {
                Prefs.gameScore = score
                screen.refresh()
            }
            InputSheet.show(
                screen.activity, s.gameScore, s.gameScoreField, s.saveTitle,
                extra = InputSheet.Extra(
                    value = if (now != 0L) now.toString() else "",
                    note = s.gameScoreNote,
                    number = true,
                    signed = true,
                    max = 20,
                    buttons = if (now != 0L) listOf(Sheet.Button(s.gameScoreOff) { save(0) }) else emptyList(),
                    refuse = { text -> s.gameScoreBad.takeIf { (text.toLongOrNull() ?: 0L) == 0L } },
                ),
            ) { save(it.toLong()) }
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
            val fishSize = kit.dp(84).toFloat()
            return RibaHero(screen.activity, screen.palette, kit.dp(16).toFloat(), fishSize).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, kit.dp(16), 0, kit.dp(12))
                // The fish: hold it or tap it three times for the update check.
                addView(View(screen.activity).apply {
                    val taps = LongArray(3)
                    var n = 0
                    val open = {
                        performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                        screen.push(UpdatesPage())
                    }
                    setOnLongClickListener { open(); true }
                    setOnClickListener {
                        val now = android.os.SystemClock.uptimeMillis()
                        taps[n % 3] = now
                        n++
                        if (n >= 3 && now - taps[n % 3] < 900) { n = 0; open() }
                    }
                    contentDescription = screen.strings.updatesTitle
                }, LinearLayout.LayoutParams((fishSize * 1.8f).toInt(), fishSize.toInt()))
                addView(kit.text("TikTok Riba", Tux.Font.LARGE).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, kit.dp(10), 0, 0)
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
}
