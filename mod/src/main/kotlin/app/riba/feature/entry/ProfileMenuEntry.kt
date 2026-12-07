package app.riba.feature.entry

import android.app.Activity
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.feature.Feature
import app.riba.feature.server.News
import app.riba.feature.server.ProfileBadge
import app.riba.hook.Hooks
import app.riba.ui.Glyph
import app.riba.ui.Kit
import app.riba.ui.Palette
import app.riba.ui.RibaScreen
import app.riba.ui.Strings
import app.riba.ui.page.AccountPage

/**
 * "Riba account" at the top of the menu of your own profile (the ☰ drawer:
 * ProfilePageMenuFragment or, in the card menu, ProfileSidebarPageFragment, real
 * names), as a section of its own above TikTok's.
 *
 * The drawer is a scrolling column of sections. TikTok has two of them, by
 * account (an experiment): sections with a grey caption, cells and a thin line
 * between them; or rounded cards of cells with no caption, in a scroll view of
 * its own. Its parts are filled in after the fragment's view is made, so each
 * layout of that view looks for the column and, once TikTok's first section is
 * there, puts ours above it, built after that section: its caption and line
 * when it has them, the card a cell sits on, the cell (sizes, fonts, colours,
 * backgrounds and ripples are copied, so the dark theme and the mod's shapes
 * come along).
 *
 * A cell's title in the card menu is not held back by its chevron: in a font
 * wider than TikTok's ("Settings and privacy" in Russian) it runs over it. Such
 * titles are cut with an ellipsis before the chevron.
 */
object ProfileMenuEntry : Feature {
    override val id = "profilemenu"

    private const val MENU = "com.ss.android.ugc.profile.business.profile.menu.ProfilePageMenuFragment"
    /** The card menu's fragment (the other variant of the drawer). */
    private const val SIDEBAR = "com.ss.android.ugc.aweme.sidebar.profile.ProfileSidebarPageFragment"
    private const val TAG = "riba_account_section"

    private lateinit var env: Env

    override fun wants(env: Env) = env.isMainProcess

    override fun install(env: Env): Boolean {
        this.env = env
        val hooked = listOf(MENU, SIDEBAR).count { name ->
            val cls = env.findClass(name) ?: return@count false
            val created = cls.declaredMethods.firstOrNull { it.name == "onViewCreated" && it.parameterTypes.size == 2 && it.parameterTypes[0] == View::class.java }
                ?: return@count false.also { Diary.w(id, "${name.substringAfterLast('.')} has no onViewCreated") }
            Hooks.after(created) { call -> (call.args[0] as? View)?.let(::watch) } != null
        }
        if (hooked == 0) Diary.w(id, "no profile menu in this TikTok")
        return hooked > 0
    }

    /** Puts our section in [root]'s column whenever it is laid out without it on top. */
    private fun watch(root: View) {
        val listener = ViewTreeObserver.OnGlobalLayoutListener {
            runCatching { columnOf(root)?.let(::place) }.onFailure { Diary.e(id, "could not add the section", it) }
        }
        root.viewTreeObserver.addOnGlobalLayoutListener(listener)
        root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {}
            override fun onViewDetachedFromWindow(v: View) {
                v.viewTreeObserver.removeOnGlobalLayoutListener(listener)
                v.removeOnAttachStateChangeListener(this)
            }
        })
    }

    /**
     * The drawer's column of sections: the vertical LinearLayout inside its
     * ScrollView, or, in the card menu (whose scroll view is not one), the first
     * vertical LinearLayout with at least two sections that hold a cell.
     */
    private fun columnOf(view: View): LinearLayout? {
        if (view is ScrollView) (view.getChildAt(0) as? LinearLayout)?.takeIf { it.orientation == LinearLayout.VERTICAL }?.let { return it }
        if (view is LinearLayout && view.orientation == LinearLayout.VERTICAL &&
            (0 until view.childCount).count { cellOf(view.getChildAt(it)) != null } >= 2) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) columnOf(view.getChildAt(i))?.let { return it }
        return null
    }

    /** A cell in [view]: something tappable inside it, with a title. */
    private fun cellOf(view: View): ViewGroup? = find(view) {
        it !== view && it is ViewGroup && it.isClickable && find(it) { t -> t is TextView && !t.text.isNullOrBlank() } != null
    } as? ViewGroup

    private fun place(column: LinearLayout) {
        fitTitles(column)
        val at = (0 until column.childCount).firstOrNull { column.getChildAt(it).tag == TAG }
        if (at == 0) return space(column)
        // TikTok's first section, laid out: the model for ours.
        val model = (0 until column.childCount).map(column::getChildAt)
            .firstOrNull { it.tag != TAG && it is ViewGroup && it.width > 0 && cellOf(it)?.width?.let { w -> w > 0 } == true } as? ViewGroup
            ?: return
        if (at != null) {
            // Ours is there but TikTok put something above it: back to the top.
            val section = column.getChildAt(at)
            val line = column.getChildAt(at + 1)?.takeIf { it.tag == "$TAG/line" }
            column.removeView(section)
            line?.let(column::removeView)
            column.addView(section, 0)
            line?.let { column.addView(it, 1) }
            return
        }
        val line = (0 until column.childCount).map(column::getChildAt).firstOrNull { it !is ViewGroup && it.height in 1..8 }
        column.addView(section(column, model), 0, (model.layoutParams as? LinearLayout.LayoutParams)?.let { LinearLayout.LayoutParams(it) })
        line?.let { column.addView(copyLine(it), 1) }
        Diary.i(id, "added")
    }

    /**
     * Keeps the gap TikTok leaves between its own sections under ours. In the card
     * menu sections are spaced by margins, and TikTok gives its first section none:
     * when it rebuilds the menu that section ends up flush with ours. The gap is
     * the one most common between TikTok's sections; ours gets the bottom margin
     * that makes it. The menu with lines between sections is left as it is.
     */
    private fun space(column: LinearLayout) {
        val ours = column.getChildAt(0)?.takeIf { it.tag == TAG } ?: return
        val next = column.getChildAt(1)?.takeIf { it.tag != "$TAG/line" && it.height > 0 } ?: return
        val theirs = (1 until column.childCount).map(column::getChildAt).filter { it.tag != "$TAG/line" && it.visibility == View.VISIBLE && it.height > 0 }
        val gap = theirs.zipWithNext { a, b -> b.top - a.bottom }.filter { it > 0 }
            .groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: return
        val lp = ours.layoutParams as? LinearLayout.LayoutParams ?: return
        val want = (gap - ((next.layoutParams as? ViewGroup.MarginLayoutParams)?.topMargin ?: 0)).coerceAtLeast(0)
        if (lp.bottomMargin == want) return
        lp.bottomMargin = want
        ours.layoutParams = lp
    }

    private fun section(column: LinearLayout, model: ViewGroup): View {
        val context = column.context
        val s = Strings.of(context.resources)
        val activity = ProfileBadge.activityOf(context)
        val open = { activity?.let { RibaScreen.open(it, AccountPage()) } ?: Unit }
        // The grey caption, in the menu that has them.
        val header = model.getChildAt(0) as? TextView
        val cell = cellOf(model) ?: return fallback(activity, s, open)
        val title = find(cell) { it is TextView && !it.text.isNullOrBlank() } as? TextView ?: return fallback(activity, s, open)
        val images = mutableListOf<ImageView>().also { all(cell, it) }
        val icon = images.firstOrNull()
        val chevron = images.lastOrNull()?.takeIf { it !== icon }

        val section = LinearLayout(context).apply {
            tag = TAG
            orientation = LinearLayout.VERTICAL
            setPadding(model.paddingLeft, model.paddingTop, model.paddingRight, model.paddingBottom)
        }
        if (header != null) section.addView(copyText(header, s.modName), LinearLayout.LayoutParams(header.layoutParams as ViewGroup.MarginLayoutParams))

        val cellAt = IntArray(2).also(cell::getLocationInWindow)
        val modelAt = IntArray(2).also(model::getLocationInWindow)
        // The card the cell sits on, in the card menu: the nearest view between them with a background.
        var card: View? = null
        var up = cell.parent as? View
        while (up != null && up !== model) {
            if (up.background != null && up.width > 0) card = up
            if (card != null) break
            up = up.parent as? View
        }
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = cell.height
            background = cell.background?.constantState?.newDrawable(context.resources)?.mutate()
            isClickable = true
            isFocusable = true
            contentDescription = s.ribaAccount
            setOnClickListener { open() }
        }
        val titleAt = IntArray(2).also(title::getLocationInWindow)
        if (icon != null) {
            val iconAt = IntArray(2).also(icon::getLocationInWindow)
            row.setPadding(iconAt[0] - cellAt[0], 0, 0, 0)
            row.addView(ImageView(context).apply { setImageDrawable(glyph(context, title.currentTextColor)) },
                LinearLayout.LayoutParams(icon.width, icon.height).apply { marginEnd = titleAt[0] - iconAt[0] - icon.width })
        } else {
            row.setPadding(titleAt[0] - cellAt[0], 0, 0, 0)
        }
        row.addView(copyText(title, s.ribaAccount).apply { maxLines = 1 }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(unread(context), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginEnd = if (chevron == null) row.paddingLeft else dp(context, 4)
        })
        if (chevron != null) {
            val chevronAt = IntArray(2).also(chevron::getLocationInWindow)
            row.addView(ImageView(context).apply {
                // TUX's icon drawable cannot be copied: the chevron is copied as it is drawn.
                setImageDrawable(snapshot(chevron))
            }, LinearLayout.LayoutParams(chevron.width, chevron.height).apply {
                marginEnd = cellAt[0] + cell.width - chevronAt[0] - chevron.width
            })
        }
        if (card == null) {
            val left = cellAt[0] - modelAt[0] - model.paddingLeft
            section.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, cell.height).apply {
                marginStart = left
                marginEnd = model.width - model.paddingLeft - model.paddingRight - left - cell.width
            })
            return section
        }
        val cardAt = IntArray(2).also(card::getLocationInWindow)
        val sheet = android.widget.FrameLayout(context).apply {
            background = card.background?.constantState?.newDrawable(context.resources)?.mutate()
            clipToOutline = card.clipToOutline
            outlineProvider = card.outlineProvider
        }
        val cardLeft = cardAt[0] - modelAt[0] - model.paddingLeft
        sheet.addView(row, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, cell.height).apply {
            leftMargin = cellAt[0] - cardAt[0]
            rightMargin = cardAt[0] + card.width - cellAt[0] - cell.width
            topMargin = cellAt[1] - cardAt[1]
            bottomMargin = cardAt[1] + card.height - cellAt[1] - cell.height
        })
        section.addView(sheet, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginStart = cardLeft
            marginEnd = model.width - model.paddingLeft - model.paddingRight - cardLeft - card.width
            topMargin = cardAt[1] - modelAt[1] - model.paddingTop
            bottomMargin = modelAt[1] + model.height - model.paddingBottom - cardAt[1] - card.height
        })
        return section
    }

    private fun dp(context: android.content.Context, value: Int) = (value * context.resources.displayMetrics.density).toInt()

    /** The count of unread Riba notifications, while there are any; follows it as long as the menu is there. */
    private fun unread(context: android.content.Context) = TextView(context).apply {
        setTextColor(0xFFFFFFFF.toInt())
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12f)
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        includeFontPadding = false
        minWidth = dp(context, 20)
        minHeight = dp(context, 20)
        setPadding(dp(context, 6), 0, dp(context, 6), 0)
        background = android.graphics.drawable.GradientDrawable().apply {
            setColor(Palette.PINK)
            cornerRadius = dp(context, 10).toFloat()
        }
        val show = {
            val n = News.unread
            text = if (n > 99) "99+" else n.toString()
            visibility = if (n > 0) View.VISIBLE else View.GONE
        }
        show()
        addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                News.watchers += show
                show()
            }

            override fun onViewDetachedFromWindow(v: View) {
                News.watchers -= show
            }
        })
    }

    /** Cuts titles that run over their cell's chevron (the rightmost picture) with an ellipsis just before it. */
    private fun fitTitles(column: LinearLayout) {
        for (i in 0 until column.childCount) {
            val sectionView = column.getChildAt(i)
            if (sectionView.tag == TAG) continue
            val cells = mutableListOf<View>()
            fun collect(v: View) {
                if (v is ViewGroup && v.isClickable && v !== sectionView) cells += v
                else if (v is ViewGroup) for (j in 0 until v.childCount) collect(v.getChildAt(j))
            }
            collect(sectionView)
            for (cell in cells) {
                if (cell !is ViewGroup) continue
                val chevron = (0 until cell.childCount).map(cell::getChildAt)
                    .filter { it is ImageView && it.visibility == View.VISIBLE && it.width > 0 }.maxByOrNull { it.left } ?: continue
                for (j in 0 until cell.childCount) {
                    val t = cell.getChildAt(j) as? TextView ?: continue
                    if (t.visibility != View.VISIBLE || t.left >= chevron.left || t.right <= chevron.left) continue
                    val room = chevron.left - t.left - chevron.width / 2
                    if (room <= 0 || t.maxWidth == room) continue
                    t.maxWidth = room
                    t.maxLines = 1
                    t.ellipsize = android.text.TextUtils.TruncateAt.END
                }
            }
        }
    }

    /** When TikTok's cells are not what was expected: our own row, in the menu's colours. */
    private fun fallback(activity: Activity?, s: Strings, open: () -> Unit): View {
        activity ?: return View(env.app).apply { tag = TAG }
        val palette = Palette.ofTheme(activity)
        val kit = Kit(activity, palette)
        return kit.row(s.ribaAccount, null, Glyph.person(palette.text)) { open() }.apply { tag = TAG }
    }

    private fun copyText(model: TextView, value: String) = TextView(model.context).apply {
        text = value
        setTextSize(TypedValue.COMPLEX_UNIT_PX, model.textSize)
        typeface = model.typeface
        setTextColor(model.textColors)
        includeFontPadding = model.includeFontPadding
        letterSpacing = model.letterSpacing
        gravity = model.gravity
        setPadding(model.paddingLeft, model.paddingTop, model.paddingRight, model.paddingBottom)
        ellipsize = android.text.TextUtils.TruncateAt.END
    }

    private fun copyLine(model: View) = View(model.context).apply {
        tag = "$TAG/line"
        background = model.background?.constantState?.newDrawable(model.resources)?.mutate() ?: ColorDrawable(0x1F000000)
        layoutParams = LinearLayout.LayoutParams(model.layoutParams as ViewGroup.MarginLayoutParams)
    }

    /** The mod's fish (the patcher puts it in the apk as a plain vector), in [color]; a person glyph without it. */
    private fun glyph(context: android.content.Context, color: Int): Drawable {
        val file = env.target.glyphFile
        val drawn = file?.let {
            runCatching {
                context.resources.assets.openXmlResourceParser(it).use { parser -> Drawable.createFromXml(context.resources, parser, context.theme) }
            }.getOrNull()
        }
        return drawn?.mutate()?.apply { setTint(color) } ?: Glyph.person(color)
    }

    private fun snapshot(view: View): Drawable {
        val bitmap = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
        view.draw(android.graphics.Canvas(bitmap))
        return android.graphics.drawable.BitmapDrawable(view.resources, bitmap)
    }

    private fun find(view: View, match: (View) -> Boolean): View? {
        if (match(view)) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) find(view.getChildAt(i), match)?.let { return it }
        return null
    }

    private fun all(view: View, into: MutableList<ImageView>) {
        if (view is ImageView && view.width > 0) into += view
        if (view is ViewGroup) for (i in 0 until view.childCount) all(view.getChildAt(i), into)
    }
}
