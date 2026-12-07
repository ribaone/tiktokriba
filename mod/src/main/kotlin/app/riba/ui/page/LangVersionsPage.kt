package app.riba.ui.page

import android.graphics.Paint
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import app.riba.core.Prefs
import app.riba.feature.lang.LangEngine
import app.riba.feature.lang.Langs
import app.riba.ui.Page
import app.riba.ui.RibaScreen
import app.riba.ui.Sheet
import app.riba.ui.Strings
import app.riba.ui.Tux

/** The versions of a language, newest first. [changed] runs when the author went back to one. */
class LangVersionsPage(private val language: Langs.Remote, private val changed: () -> Unit) : Page() {
    override fun title(strings: Strings) = strings.langVersions

    private var versions: List<Langs.Version>? = null
    private var failure: String? = null

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val s = screen.strings
        val list = versions
        if (list == null) {
            if (failure == null) load(screen)
            return kit.vertical(kit.note(failure ?: s.langLoading).apply { gravity = Gravity.CENTER; setPadding(kit.dp(32), kit.dp(40), kit.dp(32), 0) })
        }
        val installed = LangEngine.active?.takeIf { it.remote == language.id }?.version
        return kit.vertical(kit.group(null, *list.map { v ->
            val about = v.restoredFrom?.let(s::langWentBack) ?: v.note
            kit.row(
                listOfNotNull("v${v.version}", s.ago(v.createdAt), s.langInstalledHere.takeIf { v.version == installed }).joinToString(" · "),
                listOf(about, s.langDelta(v)).filter { it.isNotEmpty() }.joinToString("\n"),
            ) {
                screen.push(LangVersionPage(language, v, null, list[0].version) {
                    versions = null
                    changed()
                })
            }
        }.toTypedArray(), note = s.langVersionsNote))
    }

    private fun load(screen: RibaScreen) = Langs.versions(language.id) { answer ->
        versions = answer.value
        failure = if (answer.value == null) LangParts.why(screen.strings, answer) else null
        if (screen.isTop(this)) screen.refresh()
    }
}

/** What changed in [version], since [from] or the version before it. It can be installed, and its author can go back to it. */
class LangVersionPage(
    private val language: Langs.Remote, private val version: Langs.Version, private val from: Int?,
    private val newest: Int, private val changed: () -> Unit,
) : Page() {
    override fun title(strings: Strings) = "${language.name} v${version.version}"

    private var diff: List<Langs.Difference>? = null
    private var failure: String? = null
    private var shown = STEP
    private var busy = false

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val s = screen.strings
        val root = kit.vertical()
        val about = version.restoredFrom?.let(s::langWentBack) ?: version.note
        if (about.isNotEmpty()) root.addView(kit.text(about, Tux.Font.BODY).apply { setPadding(kit.dp(16), kit.dp(16), kit.dp(16), 0) })
        if (LangEngine.active?.let { it.remote == language.id && it.version == version.version } != true) {
            root.addView(kit.button(if (version.version == newest) s.langInstall else s.langInstallOld) { install(screen) }, kit.fullWidth(top = kit.dp(16)))
        }
        LangParts.restart(screen, root)
        if (language.mine && version.version != newest && Langs.rules.canPublish) {
            root.addView(kit.button(s.langGoBack, primary = false) { goBack(screen) }, kit.fullWidth(top = kit.dp(8)))
        }
        root.addView(LangParts.caption(screen, if (from == null) s.langWhatChanged else s.langChangedSince(from)))
        val list = diff
        if (list == null) {
            if (failure == null) load(screen)
            root.addView(kit.note(failure ?: s.langLoading))
            return root
        }
        if (list.isEmpty()) root.addView(kit.note(s.langSameTexts))
        for (d in list.take(shown)) root.addView(line(screen, d))
        if (list.size > shown) root.addView(kit.button(s.langMore, primary = false) {
            shown += STEP * 2
            screen.refresh()
        }, kit.fullWidth(top = kit.dp(8)))
        return root
    }

    /** TikTok's text, then what it was and what it is now. */
    private fun line(screen: RibaScreen, d: Langs.Difference) = screen.kit.run {
        val s = screen.strings
        vertical().apply {
            setPadding(dp(16), dp(10), dp(16), dp(10))
            addView(text(d.text, Tux.Font.CAPTION, palette.textSecondary).apply { maxLines = 3; ellipsize = TextUtils.TruncateAt.END })
            d.before?.let { addView(text(it, Tux.Font.P1, palette.textSecondary).apply { setPadding(0, dp(3), 0, 0); paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG }) }
            addView(text(d.after ?: s.langAsTikTok, Tux.Font.P1_SEMIBOLD, if (d.after == null) palette.textSecondary else palette.text).apply { setPadding(0, dp(3), 0, 0) })
        }
    }

    private fun load(screen: RibaScreen) = Langs.diff(language.id, from, version.version) { answer ->
        diff = answer.value
        failure = when {
            answer.value != null -> null
            answer.failure == Langs.Failure.GONE -> screen.strings.langVersionGone
            else -> LangParts.why(screen.strings, answer)
        }
        if (screen.isTop(this)) screen.refresh()
    }

    private fun install(screen: RibaScreen) {
        if (busy) return
        busy = true
        Langs.version(language.id, version.version) { answer ->
            val old = answer.value
            if (old == null) {
                busy = false
                return@version LangParts.toast(screen, LangParts.why(screen.strings, answer))
            }
            LangParts.install(screen, old.name, old.base, old.strings, language.id, version.version, null, old.cover) { ok ->
                busy = false
                if (ok) {
                    // Chosen by hand: only something newer than what is out now is an update to it.
                    Prefs.setLangOffered(language.id, newest)
                    Langs.installed(language.id) { }
                    changed()
                }
                if (screen.isTop(this)) screen.refresh()
            }
        }
    }

    private fun goBack(screen: RibaScreen) {
        val s = screen.strings
        Sheet.show(screen.activity, s.langGoBack, emptyList(), s.langGoBackText(version.version), listOf(
            Sheet.Button(s.langGoBack, primary = true) {
                if (busy) return@Button
                busy = true
                Langs.restore(language.id, version.version) { answer ->
                    busy = false
                    if (answer.value == null) return@restore LangParts.toast(screen, LangParts.why(s, answer))
                    LangParts.toast(screen, s.langPublishedNow)
                    changed()
                    screen.close(this)
                }
            },
            Sheet.Button(s.cancel),
        ))
    }

    private companion object {
        const val STEP = 60
    }
}
