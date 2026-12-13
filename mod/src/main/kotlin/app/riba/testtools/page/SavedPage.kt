package app.riba.testtools.page

import android.view.View
import android.widget.PopupMenu
import app.riba.testtools.Saved
import app.riba.ui.Glyph
import app.riba.ui.Page
import app.riba.ui.RibaScreen
import app.riba.ui.Strings
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Saved requests: tap to replay (and edit), long press to delete. */
class SavedPage : Page() {
    override fun title(strings: Strings) = "Сохранённые"

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val root = kit.vertical()
        val items = Saved.all()
        if (items.isEmpty()) return root.apply { addView(kit.note("Пусто. «Сохранить» есть у запроса в мониторе и в редакторе.")) }
        val time = SimpleDateFormat("dd.MM HH:mm", Locale.getDefault())
        root.addView(kit.group("Запросы (${items.size})", *items.map { item ->
            val host = android.net.Uri.parse(item.draft.url).host.orEmpty()
            kit.row(item.name, "$host · ${time.format(Date(item.time))}", Glyph.send(p.text)) {
                screen.push(BuilderPage(Saved.copy(item.draft), savedId = item.id))
            }.apply {
                setOnLongClickListener { v ->
                    PopupMenu(screen.activity, v).apply {
                        menu.add(0, 1, 0, "Удалить")
                        setOnMenuItemClickListener { Saved.remove(item.id); screen.refresh(); true }
                    }.show()
                    true
                }
            }
        }.toTypedArray(), note = "Долгое нажатие — удалить"))
        return root
    }
}
