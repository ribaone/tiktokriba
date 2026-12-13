package app.riba.testtools.page

import android.view.View
import app.riba.testtools.Apis
import app.riba.testtools.Bubble
import app.riba.testtools.Draft
import app.riba.testtools.NetLog
import app.riba.testtools.Saved
import app.riba.testtools.TestPrefs
import app.riba.ui.Glyph
import app.riba.ui.Page
import app.riba.ui.Palette
import app.riba.ui.RibaScreen
import app.riba.ui.Strings

/** The test tools' own page in the mod's settings. */
class ToolsPage : Page() {
    override fun title(strings: Strings) = "Тест-инструменты"

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val root = kit.vertical()
        if (!NetLog.installed) root.addView(kit.note("Монитор не запустился: хуков сети нет, подробности в дневнике (testtools).").apply { setTextColor(Palette.PINK) })

        root.addView(kit.group(
            "Монитор",
            kit.row("Запросы", "${NetLog.snapshot().size} в памяти, последние ${NetLog.MAX_ENTRIES}", Glyph.chart(p.text)) { screen.push(LogPage()) },
            kit.toggle("Записывать", "Всё, что шлёт TikTok", Glyph.eye(p.text), TestPrefs.capture) { TestPrefs.capture = it },
            kit.toggle("Тела ответов", "Медленнее, может ломать поиск", Glyph.document(p.text), TestPrefs.bodies) { TestPrefs.bodies = it },
            kit.toggle("Плавающая кнопка", "Счётчик и меню поверх TikTok", Glyph.bubble(p.text), TestPrefs.bubble) {
                TestPrefs.bubble = it
                Bubble.refresh(screen.activity)
            },
        ))
        root.addView(kit.group(
            "Запросы",
            kit.row("Новый запрос", "Через стек TikTok, с подписью", Glyph.send(p.text)) {
                screen.push(BuilderPage(Draft(url = Apis.preferredHost() + "/")))
            },
            kit.row("Реалтайм", "Пакеты чатов и вебсокетов", Glyph.bolt(p.text)) { screen.push(RealtimePage()) },
            kit.row("Сохранённые", "${Saved.all().size} для реплея", Glyph.document(p.text)) { screen.push(SavedPage()) },
            kit.row("API TikTok", "${Apis.all().size.takeIf { it > 0 } ?: "нет"} методов", Glyph.document(p.text)) { screen.push(ApisPage()) },
        ))
        root.addView(kit.group(
            "Экраны",
            kit.row("Роутер TikTok", "Все экраны, и скрытые", Glyph.link(p.text)) { screen.push(RoutesPage()) },
        ))
        return root
    }
}
