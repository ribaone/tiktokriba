package app.riba.testtools.page

import android.net.Uri
import android.view.View
import app.riba.testtools.Routes
import app.riba.ui.Page
import app.riba.ui.Palette
import app.riba.ui.RibaScreen
import app.riba.ui.Strings

/**
 * One router address: what it leads to, query parameters to add, and the
 * button that opens it through TikTok's router.
 */
class RoutePage(private val route: Routes.Route) : Page() {
    private val params = mutableListOf<Pair<String, String>>()
    private var result: String? = null

    override fun title(strings: Strings) = route.url

    private fun url(): String {
        val filled = params.filter { it.first.isNotBlank() }
        if (filled.isEmpty()) return route.url
        val b = Uri.parse(route.url).buildUpon()
        for ((k, v) in filled) b.appendQueryParameter(k.trim(), v)
        return b.build().toString()
    }

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val root = kit.vertical()
        root.addView(TestUi.pairs(kit, buildList {
            add("ведёт в" to route.target)
            add("вид" to route.kind.label)
            if (route.external) add("таблица" to "внешних ссылок")
            if (route.interceptors.isNotEmpty()) add("перехватчики" to route.interceptors.joinToString(", "))
            Routes.canOpen(route.url)?.let { add("роутер знает" to if (it) "да" else "нет") }
        }))
        if (route.risky) root.addView(kit.note("Похоже на действие с аккаунтом, оплату или отправку.").apply { setTextColor(Palette.PINK) })

        root.addView(TestUi.caption(kit, "Параметры адреса (query)"))
        root.addView(TestUi.pairEditor(kit, params, "имя", "значение"))
        root.addView(TestUi.buttons(kit,
            (if (route.risky) "Открыть всё равно" else "Открыть") to {
                val url = url()
                result = Routes.open(screen.activity, url)?.let { "Не открылось: $it" }
                    ?: "Передано роутеру. Ничего не открылось — экран отказал."
                screen.refresh()
            },
            "Адрес" to { TestUi.copy(screen.activity, "адрес", url()) },
            "Класс" to { TestUi.copy(screen.activity, "класс", route.target) },
        ))
        result?.let { root.addView(kit.note(it)) }
        return root
    }
}
