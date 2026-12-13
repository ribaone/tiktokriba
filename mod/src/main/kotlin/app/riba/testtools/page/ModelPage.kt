package app.riba.testtools.page

import android.view.View
import app.riba.testtools.Apis
import app.riba.ui.Glyph
import app.riba.ui.Page
import app.riba.ui.RibaScreen
import app.riba.ui.Strings

/** A model class as JSON sees it: each field's JSON name and type; nested models open further. */
class ModelPage(private val className: String) : Page() {
    override fun title(strings: Strings) = className.substringAfterLast('.')

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val root = kit.vertical()
        root.addView(TestUi.code(kit, className))
        val fields = Apis.model(className) ?: return root.apply { addView(kit.note("Класса нет в этой сборке TikTok.")) }
        if (fields.isEmpty()) return root.apply { addView(kit.note("Полей нет (интерфейс, protobuf-обёртка или всё в суперклассе JDK).")) }

        val plain = fields.filter { it.nested == null }
        root.addView(TestUi.caption(kit, "Поля (${fields.size}), JSON-имя: тип"))
        root.addView(TestUi.pairs(kit, plain.map { it.json to it.type + if (it.json != it.field) "   (${it.field})" else "" }))
        val nested = fields.filter { it.nested != null }
        if (nested.isNotEmpty()) {
            root.addView(kit.group("Вложенные модели", *nested.map { f ->
                kit.row(f.json, f.type.replace(Regex("[\\w.$]+\\.([\\w$]+)"), "$1"), Glyph.document(p.text)) { screen.push(ModelPage(f.nested!!)) }
            }.toTypedArray()))
        }
        root.addView(TestUi.buttons(kit, "Копировать" to {
            TestUi.copy(screen.activity, "модель", fields.joinToString("\n") { "${it.json}: ${it.type}" })
        }, primaryFirst = false))
        root.addView(kit.note("Имена полей — как в JSON. Нет имён — ответ, возможно, protobuf."))
        return root
    }
}
