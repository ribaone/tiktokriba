package app.riba.ui.page

import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import app.riba.core.Prefs
import app.riba.feature.region.Countries
import app.riba.ui.Glyph
import app.riba.ui.Page
import app.riba.ui.Palette
import app.riba.ui.RibaScreen
import app.riba.ui.Strings
import app.riba.ui.Tux
import java.text.Collator

/** The list of countries, with search. Picking one saves it and offers a restart. */
class RegionPage : Page() {
    override fun title(strings: Strings) = strings.country

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        val selected = Prefs.region
        val root = kit.vertical()

        val search = EditText(screen.activity).apply {
            hint = s.search
            setHintTextColor(p.textSecondary)
            setTextColor(p.text)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            Tux.text(screen.activity, Tux.Font.P1, native = true).typeface?.let { typeface = it }
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            background = kit.rounded(p.card, 8)
            setCompoundDrawablesRelativeWithIntrinsicBounds(
                Glyph.search(p.textSecondary).apply { setBounds(0, 0, kit.dp(18), kit.dp(18)) },
                null, null, null,
            )
            compoundDrawablePadding = kit.dp(8)
            setPadding(kit.dp(12), kit.dp(10), kit.dp(12), kit.dp(10))
        }
        root.addView(search, kit.fullWidth(top = kit.dp(8)).apply {
            marginStart = maxOf(p.inset, kit.dp(16))
            marginEnd = maxOf(p.inset, kit.dp(16))
        })

        fun pick(iso: String) {
            if (iso == Prefs.region) return
            Prefs.region = iso
            screen.refresh()
            screen.offerRestart()
        }

        fun mark(on: Boolean) = if (on) Glyph.check(p.accent) else null


        val collator = Collator.getInstance(s.locale)
        val entries = Countries.all
            .map { it to it.displayName(s.locale) }
            .sortedWith { a, b -> collator.compare(a.second, b.second) }
            .map { (country, name) ->
                val row = kit.row(
                    title = "${country.flag}  $name",
                    subtitle = "${country.carrier} · ${country.mcc} ${country.mnc}",
                    end = mark(country.iso == selected),
                ) { pick(country.iso) }
                Triple(row, name, country)
            }
        // One card for the whole list, with dividers kept in step with what is shown.
        val list = kit.group(null, *entries.map { it.first }.toTypedArray())
        root.addView(list)

        // Last: no spoofing at all, with what that may cost.
        val warning = LinearLayout(screen.activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = kit.rounded(Palette.withAlpha(p.accent, 0x1A), 8)
            setPadding(kit.dp(12), kit.dp(10), kit.dp(12), kit.dp(10))
            addView(kit.icon(Glyph.warning(p.accent), 20), LinearLayout.LayoutParams(kit.dp(20), kit.dp(20)).apply { marginEnd = kit.dp(10) })
            addView(kit.text(s.regionWarning, Tux.Font.CAPTION, p.text).apply { setLineSpacing(0f, 1.15f) },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        val off = kit.row(s.countryOff, s.countryOffHint, Glyph.globe(p.text), end = mark(selected.isEmpty())) { pick("") }
        val offGroup = kit.vertical().apply {
            addView(warning, kit.fullWidth(top = kit.dp(20)).apply {
                marginStart = maxOf(p.inset, kit.dp(16))
                marginEnd = maxOf(p.inset, kit.dp(16))
            })
            addView(kit.group(null, off))
        }
        root.addView(offGroup)

        val empty = kit.text(s.nothingFound, Tux.Font.P1, p.textSecondary).apply {
            gravity = Gravity.CENTER
            setPadding(0, kit.dp(32), 0, kit.dp(32))
            visibility = View.GONE
        }
        root.addView(empty, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        search.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(e: Editable?) {
                val q = e?.toString()?.trim().orEmpty()
                var shown = 0
                for ((row, name, country) in entries) {
                    val hit = q.isEmpty() || name.contains(q, ignoreCase = true) ||
                        country.iso.equals(q, ignoreCase = true) || country.carrier.contains(q, ignoreCase = true)
                    row.visibility = if (hit) View.VISIBLE else View.GONE
                    if (hit) shown++
                }
                syncDividers(list)
                offGroup.visibility = if (q.isEmpty()) View.VISIBLE else View.GONE
                list.visibility = if (shown == 0) View.GONE else View.VISIBLE
                empty.visibility = if (shown == 0) View.VISIBLE else View.GONE
            }

            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        })
        return root
    }

    /** In a filtered card, show a divider only between two visible rows. */
    private fun syncDividers(group: View) {
        val card = ((group as LinearLayout).getChildAt(1) as? LinearLayout) ?: return
        var seenRow = false
        for (i in 0 until card.childCount) {
            val child = card.getChildAt(i)
            val isDivider = child !is LinearLayout
            if (isDivider) {
                val next = (i + 1 until card.childCount).map(card::getChildAt).firstOrNull { it is LinearLayout && it.visibility == View.VISIBLE }
                child.visibility = if (seenRow && next != null && card.getChildAt(i + 1).visibility == View.VISIBLE) View.VISIBLE else View.GONE
            } else if (child.visibility == View.VISIBLE) {
                seenRow = true
            }
        }
    }
}
