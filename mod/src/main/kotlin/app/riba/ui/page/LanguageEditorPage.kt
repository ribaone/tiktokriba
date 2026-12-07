package app.riba.ui.page

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import app.riba.Riba
import app.riba.feature.lang.Lang
import app.riba.feature.lang.LangEngine
import app.riba.feature.lang.Langs
import app.riba.feature.lang.NxTexts
import app.riba.ui.Glyph
import app.riba.ui.InputSheet
import app.riba.ui.LangCover
import app.riba.ui.Page
import app.riba.ui.RibaScreen
import app.riba.ui.Sheet
import app.riba.ui.Strings
import app.riba.ui.Tux

/** A draft: its name, description, base and texts. Saved at every change; installed and published from here. */
class LanguageEditorPage(private val draft: Lang) : Page() {
    override fun title(strings: Strings) = draft.name

    private var busy = false
    private var asked = false

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        val root = kit.vertical()
        @Suppress("DEPRECATION")
        screen.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)

        cover(screen, root)
        root.addView(kit.field(draft.name, s.langName, 60) {
            draft.name = it
            save()
        }, kit.fullWidth(top = kit.dp(16)))
        root.addView(kit.field(draft.description, "${s.langDescription}. ${s.langDescriptionHint}", 500, multiLine = true, minLines = 2) {
            draft.description = it
            save()
        }, kit.fullWidth(top = kit.dp(8)))

        root.addView(kit.group(
            null,
            kit.row(s.langBase, icon = Glyph.globe(p.text), value = NxTexts.name(draft.base, s.locale)) {
                if (draft.strings.isEmpty()) screen.push(LangBasePage(draft)) else LangParts.toast(screen, s.langBaseLocked)
            },
            kit.row(s.langEditTexts, s.langEditTextsHint, Glyph.search(p.text), value = draft.strings.size.takeIf { it > 0 }?.let(s::flagsChanged)) {
                screen.push(LangTextsPage(draft))
            },
        ))
        root.addView(LangParts.preview(screen, draft.base, draft.strings.toMap()))

        root.addView(kit.button(s.langTry) { install(screen) }, kit.fullWidth(top = kit.dp(20)))
        LangParts.restart(screen, root)
        if (!asked) {
            asked = true
            val could = Langs.rules.canPublish
            // Only when the answer changes something: a refresh would take the keyboard away.
            Langs.loadRules { if (Langs.rules.canPublish != could && screen.isTop(this)) screen.refresh() }
        }
        val refusal = LangParts.banned(s, Langs.rules.publishBan) ?: if (Langs.rules.publish) null else s.langPublishingOff
        if (refusal == null) root.addView(kit.button(if (busy) s.langPublishing else if (draft.remote == null) s.langPublish else s.langPublishUpdate, primary = false) { publish(screen) },
            kit.fullWidth(top = kit.dp(8)))
        root.addView(kit.note(refusal ?: s.langPublishNote))

        val rows = mutableListOf<View>()
        draft.remote?.let { remote ->
            rows += kit.row(s.langOpen, icon = Glyph.globe(p.text)) {
                Langs.open(remote) { answer ->
                    answer.value?.let { screen.push(LanguagePage(it)) } ?: LangParts.toast(screen, LangParts.why(s, answer))
                }
            }
        }
        rows += kit.row(s.langDeleteDraft, icon = Glyph.trash(p.text), end = null) {
            Sheet.show(screen.activity, s.langDeleteDraft, emptyList(), s.langDeleteDraftText, listOf(
                Sheet.Button(s.langDelete, primary = true) {
                    Langs.delete(draft)
                    screen.close(this)
                },
                Sheet.Button(s.cancel),
            ))
        }
        root.addView(kit.group(null, *rows.toTypedArray()))
        return root
    }

    private fun save() = Langs.save(draft)

    /** The cover as the catalog will show it, and its colours to pick from. */
    private fun cover(screen: RibaScreen, root: LinearLayout) {
        val kit = screen.kit
        val card = kit.vertical()
        val colours = LinearLayout(screen.activity)
        fun draw() {
            card.removeAllViews()
            card.background = LangCover.paper(draft.cover, kit.dp(20))
            card.addView(LangCover(screen.activity, draft.cover, Lang.samples(draft.strings).mapNotNull(draft.strings::get), draft.name),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, kit.dp(104)))
            colours.removeAllViews()
            LangCover.COLOURS.forEachIndexed { i, colour ->
                colours.addView(FrameLayout(screen.activity).apply {
                    contentDescription = "${screen.strings.langCover} ${i + 1}"
                    setOnClickListener {
                        draft.cover = i
                        save()
                        draw()
                    }
                    addView(kit.text(if (i == draft.cover) "✓" else "", Tux.Font.P1_SEMIBOLD, colour.ink).apply {
                        gravity = Gravity.CENTER
                        background = LangCover.paper(i, kit.dp(16))
                    }, FrameLayout.LayoutParams(kit.dp(32), kit.dp(32), Gravity.CENTER))
                }, LinearLayout.LayoutParams(0, kit.dp(44), 1f))
            }
        }
        card.setPadding(kit.dp(16), kit.dp(16), kit.dp(16), kit.dp(12))
        root.addView(card, kit.fullWidth(top = kit.dp(12)))
        root.addView(colours, kit.fullWidth(top = kit.dp(6)))
        draw()
    }

    private fun install(screen: RibaScreen) {
        if (draft.strings.isEmpty()) return LangParts.toast(screen, screen.strings.langNoChanges)
        LangParts.install(screen, draft.name, draft.base, draft.strings.toMap(), draft.remote, draft.version, draft.id, draft.cover) {
            if (screen.isTop(this)) screen.refresh()
        }
    }

    private fun publish(screen: RibaScreen) {
        val s = screen.strings
        if (busy) return
        if (draft.strings.isEmpty()) return LangParts.toast(screen, s.langNoChanges)
        if (draft.name.trim().length < 2) return LangParts.toast(screen, s.langName)
        if (draft.remote == null) return upload(screen, "")
        InputSheet.show(screen.activity, s.langPublishUpdate, s.langNoteHint, s.langPublishUpdate, minLength = 0, InputSheet.Extra(note = s.langNoteNote, max = 300)) {
            upload(screen, it)
        }
    }

    private fun upload(screen: RibaScreen, note: String) {
        val s = screen.strings
        if (busy) return
        busy = true
        screen.refresh()
        Langs.upload(draft, note) { answer ->
            busy = false
            val sent = answer.value
            if (sent != null) {
                draft.remote = sent.id
                draft.version = sent.version
                save()
                LangParts.toast(screen, s.langPublishedNow)
            } else {
                // Deleted from the catalog meanwhile: the next try publishes it anew.
                if (answer.failure == Langs.Failure.GONE) {
                    draft.remote = null
                    save()
                }
                LangParts.toast(screen, LangParts.why(s, answer))
            }
            if (screen.isTop(this)) screen.refresh()
        }
    }

    companion object {
        /** Takes a language out of the catalog; its draft here stays, as a draft only. */
        fun withdraw(screen: RibaScreen, remote: String, done: () -> Unit) = Langs.withdraw(remote) { answer ->
            if (answer.failure != null) return@withdraw LangParts.toast(screen, LangParts.why(screen.strings, answer))
            Langs.drafts { drafts ->
                drafts.filter { it.remote == remote }.forEach {
                    it.remote = null
                    Langs.save(it)
                }
                done()
            }
        }
    }
}

/** Picks the base language: the ones this TikTok has in full. */
class LangBasePage(private val draft: Lang) : Page() {
    override fun title(strings: Strings) = strings.langBase

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val s = screen.strings
        val root = kit.vertical(kit.note(s.langLoading))
        Langs.background({ NxTexts.bases(Riba.env.base.assets).sortedBy { NxTexts.name(it, s.locale) } }) { bases ->
            root.removeAllViews()
            // Russian and English on top, the rest by name.
            val first = listOf(NxTexts.RUSSIAN, NxTexts.ENGLISH)
            for (tags in listOf(first, bases.orEmpty() - first.toSet())) {
                if (tags.isNotEmpty()) root.addView(kit.group(null, *tags.map { tag ->
                    kit.row(NxTexts.name(tag, s.locale), tag, end = if (tag == draft.base) Glyph.check(screen.palette.accent) else null) {
                        draft.base = tag
                        Langs.save(draft)
                        screen.close(this)
                    }
                }.toTypedArray()))
            }
        }
        return root
    }
}
