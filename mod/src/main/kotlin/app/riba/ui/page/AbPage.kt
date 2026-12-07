package app.riba.ui.page

import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import app.riba.Riba
import app.riba.core.Prefs
import app.riba.feature.flags.AbFlags
import app.riba.feature.flags.Presets
import app.riba.ui.Glyph
import app.riba.ui.Page
import app.riba.ui.RibaScreen
import app.riba.ui.Strings
import app.riba.ui.Tux

/** Every yes/no A/B experiment of TikTok, with a tick each and search. */
class AbPage : Page() {
    override fun title(strings: Strings) = strings.abFlags

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        val env = Riba.env
        val activity = screen.activity

        val overrides = HashMap(Prefs.flagOverrides)
        var preset: Map<String, Any> = if (Prefs.recommendedPreset) Presets.RECOMMENDED else emptyMap()
        val own = HashMap<String, Boolean>()
        var all: List<AbFlags.Flag> = emptyList()
        var registry: Map<String, AbFlags.Flag> = emptyMap()
        var shown: List<AbFlags.Flag> = emptyList()
        var query = ""
        var onlyChanged = false

        val list = ListView(activity).apply {
            divider = null
            selector = android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
            isVerticalScrollBarEnabled = true
            isFastScrollEnabled = true
            clipToPadding = false
            setPadding(0, 0, 0, kit.dp(24))
        }

        val count = kit.note(s.flagsLoading)
        fun ownOf(flag: AbFlags.Flag) = own.getOrPut(flag.key) { AbFlags.own(env, flag) }

        class Holder(val title: TextView, val subtitle: TextView, val box: CheckBox) {
            var flag: AbFlags.Flag? = null
        }

        val adapter = object : BaseAdapter() {
            override fun getCount() = shown.size
            override fun getItem(position: Int) = shown[position]
            override fun getItemId(position: Int) = position.toLong()

            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val row = convertView ?: newRow()
                val h = row.tag as Holder
                val flag = shown[position]
                h.flag = flag
                h.title.text = flag.key
                if (flag.yesNo) {
                    val mine = ownOf(flag)
                    val set = AbFlags.asYesNo(overrides[flag.key])
                    val fromPreset = AbFlags.asYesNo(preset[flag.key])
                    h.subtitle.text = s.flagOwn(mine, set != null, set == null && fromPreset != null)
                    h.box.isChecked = set ?: fromPreset ?: mine
                } else {
                    // Numbers and text, from the preset: shown, not changed here.
                    h.subtitle.text = s.flagSet(preset[flag.key].toString())
                    h.box.isChecked = true
                }
                return row
            }

            private fun newRow(): View {
                lateinit var holder: Holder
                val box = CheckBox(activity).apply {
                    isClickable = false
                    isFocusable = false
                    buttonTintList = ColorStateList.valueOf(p.accent)
                }
                val row = kit.row(" ", " ", end = null) {
                    val flag = holder.flag ?: return@row
                    if (!flag.yesNo) return@row
                    // What applies without a hand-set value: the preset's, else TikTok's.
                    val base = AbFlags.asYesNo(preset[flag.key]) ?: ownOf(flag)
                    val next = !(AbFlags.asYesNo(overrides[flag.key]) ?: base)
                    if (next == base) overrides.remove(flag.key) else overrides[flag.key] = next
                    Prefs.setFlag(flag.key, overrides[flag.key])
                    count.text = s.flagsCount(all.size, overrides.size)
                    notifyDataSetChanged()
                }
                row.addView(box, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = kit.dp(8) })
                val labels = row.getChildAt(0) as LinearLayout
                holder = Holder(labels.getChildAt(0) as TextView, labels.getChildAt(1) as TextView, box)
                holder.title.setTextIsSelectable(false)
                row.tag = holder
                row.layoutParams = AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                return row
            }
        }
        fun refilter() {
            val words = query.lowercase().replace(' ', '_')
            // The yes/no A/B experiments, and whatever else is set (from a preset).
            val listed = all.map { it.key }.toHashSet()
            val extra = (overrides.keys + preset.keys).filter { it !in listed }.distinct().mapNotNull { registry[it] }
                .filter { it.type in setOf("BOOLEAN", "INT", "LONG", "STRING") }
            shown = (all + extra).sortedBy { it.key }
                .filter { (words.isEmpty() || words in it.key.lowercase()) && (!onlyChanged || it.key in overrides || it.key in preset) }
            adapter.notifyDataSetChanged()
        }

        // The head: what this is, the switches, search.
        val head = kit.vertical()
        head.addView(
            kit.group(
                null,
                kit.toggle(s.flagsApply, s.flagsApplyHint, null, Prefs.flagsOn) { Prefs.flagsOn = it },
                kit.toggle(s.presetRecommended, s.presetRecommendedHint, Glyph.bolt(p.text), Prefs.recommendedPreset) {
                    Prefs.recommendedPreset = it
                    preset = if (it) Presets.RECOMMENDED else emptyMap()
                    refilter()
                },
                kit.row(s.flagsReset, icon = Glyph.trash(p.text), end = null) {
                    Prefs.clearFlags()
                    overrides.clear()
                    refilter()
                    count.text = s.flagsCount(all.size, 0)
                },
                kit.row(s.restart, icon = Glyph.restart(p.text), end = null) { RibaScreen.restartTikTok(activity) },
                note = s.flagsNote,
            ),
        )
        val search = EditText(activity).apply {
            hint = s.search
            setHintTextColor(p.textSecondary)
            setTextColor(p.text)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            background = kit.rounded(p.card, 8)
            setCompoundDrawablesRelativeWithIntrinsicBounds(
                Glyph.search(p.textSecondary).apply { setBounds(0, 0, kit.dp(18), kit.dp(18)) }, null, null, null,
            )
            compoundDrawablePadding = kit.dp(8)
            setPadding(kit.dp(12), kit.dp(10), kit.dp(12), kit.dp(10))
        }
        head.addView(search, kit.fullWidth(top = kit.dp(16)).apply {
            marginStart = maxOf(p.inset, kit.dp(16))
            marginEnd = maxOf(p.inset, kit.dp(16))
        })
        val changedOnly = kit.toggle(s.flagsOnlyChanged, null, null, false) {
            onlyChanged = it
            refilter()
        }
        head.addView(changedOnly)
        head.addView(count)
        head.layoutParams = AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        list.addHeaderView(head, null, false)

        list.adapter = adapter

        search.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(e: Editable?) {
                query = e?.toString()?.trim().orEmpty()
                refilter()
            }

            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        })

        // TikTok's list is ~20 000 entries: read it off the main thread.
        val main = Handler(Looper.getMainLooper())
        Thread({
            val known = runCatching { AbFlags.registry(env) }.getOrDefault(emptyMap())
            val flags = runCatching { AbFlags.catalogue(env) }.getOrDefault(emptyList())
            main.post {
                registry = known
                all = flags
                count.text = if (flags.isEmpty()) s.flagsNone else s.flagsCount(flags.size, overrides.size)
                refilter()
            }
        }, "riba-flags").start()

        count.gravity = Gravity.START
        return list
    }
}
