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
import app.riba.ui.InputSheet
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
        var everything: List<AbFlags.Flag> = emptyList()
        var allFlags = false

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
        val ownTexts = HashMap<String, String?>()
        fun ownText(flag: AbFlags.Flag) = ownTexts.getOrPut(flag.key) { AbFlags.ownText(env, flag) }
        lateinit var refilter: () -> Unit
        fun changed() {
            count.text = s.flagsCount(if (allFlags) everything.size else all.size, overrides.size)
            refilter()
        }

        class Holder(val title: TextView, val subtitle: TextView, val box: CheckBox, val value: TextView) {
            var flag: AbFlags.Flag? = null
        }

        /** A sheet with the flag's value: typed as TikTok wants it, or given back to TikTok. */
        fun edit(flag: AbFlags.Flag) {
            val set = overrides[flag.key]
            val mine = ownText(flag)
            val now = (set ?: preset[flag.key])?.toString() ?: mine.orEmpty()
            InputSheet.show(
                activity, flag.key, flag.type, s.saveTitle,
                minLength = 0,
                extra = InputSheet.Extra(
                    value = now,
                    note = s.flagEditNote(flag.type, mine),
                    number = flag.type in setOf("INT", "LONG"),
                    signed = true,
                    buttons = if (set != null) listOf(app.riba.ui.Sheet.Button(s.flagBack) {
                        overrides.remove(flag.key)
                        Prefs.setFlag(flag.key, null)
                        changed()
                    }) else emptyList(),
                    refuse = { text -> s.flagBad(flag.type).takeIf { parse(flag, text) == null } },
                ),
            ) { text ->
                val v = parse(flag, text) ?: return@show
                overrides[flag.key] = v
                Prefs.setFlag(flag.key, v)
                changed()
            }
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
                    h.box.visibility = View.VISIBLE
                    h.value.visibility = View.GONE
                } else {
                    // Numbers, text, lists and objects: the value, changed in a sheet.
                    val set = overrides[flag.key] ?: preset[flag.key]
                    h.subtitle.text = s.flagValue(flag.type, ownText(flag)?.let(::short), overrides[flag.key] != null, overrides[flag.key] == null && preset[flag.key] != null)
                    h.value.text = short(set?.toString() ?: ownText(flag) ?: "—")
                    h.value.setTextColor(if (set != null) p.accent else p.textSecondary)
                    h.box.visibility = View.GONE
                    h.value.visibility = View.VISIBLE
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
                    if (!flag.yesNo) return@row edit(flag)
                    // What applies without a hand-set value: the preset's, else TikTok's.
                    val base = AbFlags.asYesNo(preset[flag.key]) ?: ownOf(flag)
                    val next = !(AbFlags.asYesNo(overrides[flag.key]) ?: base)
                    if (next == base) overrides.remove(flag.key) else overrides[flag.key] = next
                    Prefs.setFlag(flag.key, overrides[flag.key])
                    count.text = s.flagsCount(if (allFlags) everything.size else all.size, overrides.size)
                    notifyDataSetChanged()
                }
                row.setOnLongClickListener { holder.flag?.let(::edit); true }
                val value = kit.text("", Tux.Font.P1, p.textSecondary).apply {
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    maxWidth = kit.dp(120)
                    typeface = android.graphics.Typeface.MONOSPACE
                }
                row.addView(value, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = kit.dp(8) })
                row.addView(box, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = kit.dp(8) })
                val labels = row.getChildAt(0) as LinearLayout
                holder = Holder(labels.getChildAt(0) as TextView, labels.getChildAt(1) as TextView, box, value)
                holder.title.setTextIsSelectable(false)
                row.tag = holder
                row.layoutParams = AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                return row
            }
        }
        refilter = {
            val words = query.lowercase().replace(' ', '_')
            val source = if (allFlags) everything else {
                // The yes/no A/B experiments, and whatever else is set (by hand or a preset).
                val listed = all.map { it.key }.toHashSet()
                val extra = (overrides.keys + preset.keys).filter { it !in listed }.distinct().mapNotNull { registry[it] }
                (all + extra).sortedBy { it.key }
            }
            shown = source.filter { (words.isEmpty() || words in it.key.lowercase()) && (!onlyChanged || it.key in overrides || it.key in preset) }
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
                    changed()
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
        // Which flags: the yes/no A/B experiments, or every flag of any type.
        val scope = LinearLayout(activity)
        fun drawScope() {
            scope.removeAllViews()
            scope.addView(kit.segments(listOf(false to s.flagsAb, true to s.flagsAll), allFlags) {
                allFlags = it
                drawScope()
                changed()
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        drawScope()
        head.addView(scope, kit.fullWidth(kit.dp(12)))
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
            val every = runCatching { AbFlags.everything(env) }.getOrDefault(emptyList())
            main.post {
                registry = known
                all = flags
                everything = every
                if (flags.isEmpty()) count.text = s.flagsNone else changed()
            }
        }, "riba-flags").start()

        count.gravity = Gravity.START
        return list
    }

    private fun short(v: String) = v.replace('\n', ' ').let { if (it.length > 60) it.take(60) + "…" else it }

    /** [text] as the value to keep for [flag], or null when it is not one. */
    private fun parse(flag: AbFlags.Flag, text: String): Any? {
        val t = text.trim()
        return when (flag.type) {
            "BOOLEAN" -> when (t.lowercase()) { "true", "1", "on", "да" -> true; "false", "0", "off", "нет" -> false; else -> null }
            "INT" -> t.toIntOrNull()
            "LONG" -> t.toLongOrNull()
            "DOUBLE", "FLOAT" -> t.toDoubleOrNull()?.let { t }
            "OBJECT" -> t.takeIf { runCatching { org.json.JSONObject(it) }.isSuccess }
            "STRING_ARRAY" -> t.takeIf { !it.startsWith("[") || runCatching { org.json.JSONArray(it) }.isSuccess }
            else -> text
        }
    }
}
