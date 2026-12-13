package app.riba.ui

import android.app.Activity
import android.app.Dialog
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import app.riba.core.Diary
import app.riba.ui.page.MainPage

/** One screen of the mod: a title and the content under it. */
abstract class Page {
    abstract fun title(strings: Strings): String
    abstract fun build(screen: RibaScreen): View

    /** Whether the screen scrolls the page; false for one with a list of its own. */
    open val scrolls get() = true

    /** Where the page was scrolled to, kept while a page above it is open. */
    internal var scrollY = 0
    /** The same for a list of its own: first visible row and how far it is pushed up. */
    internal var listRow = -1
    internal var listTop = 0
    /** The first visible row's id, when the list's rows have stable ids (new rows may come above it meanwhile). */
    internal var listId: Long? = null
}

/**
 * The mod's own screen. It is a full-window dialog over the activity it was
 * opened from (TikTok's settings), so the mod needs no activity of its own in
 * TikTok's manifest, and Back returns to exactly where the user was.
 */
class RibaScreen private constructor(
    val activity: Activity,
    private val first: Page,
    /** Shown while TikTok is held stopped (the first-run screen): nothing of TikTok's is touched, nothing restarts. */
    val standalone: Boolean = false,
) : Dialog(activity, android.R.style.Theme_DeviceDefault_NoActionBar) {

    // Its colours are measured from TikTok's settings, where the main page opens; elsewhere they follow the theme.
    val palette = when {
        standalone -> Palette.material(activity) ?: Palette.basic(activity)
        first is MainPage -> Palette.of(activity)
        else -> Palette.settingsLike(activity)
    }
    val kit = Kit(activity, palette, native = !standalone)
    val strings = Strings.of(activity.resources)

    private val stack = ArrayDeque<Page>()
    private val bar = FrameLayout(activity)
    private val body = FrameLayout(activity)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.background)
            addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, kit.dp(44)))
            addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            setOnApplyWindowInsetsListener { v, insets ->
                @Suppress("DEPRECATION")
                v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
                insets
            }
        }
        setContentView(root)
        window?.apply {
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setWindowAnimations(android.R.style.Animation_Activity)
            drawEdgeToEdge()
        }
        push(first)
    }

    fun push(page: Page) {
        stack.lastOrNull()?.let(::keepScroll)
        stack.addLast(page)
        show(page, forward = true)
    }

    /** Whether [page] is the one on screen (not under another, not closed). */
    fun isTop(page: Page) = isShowing && stack.lastOrNull() === page

    /** Leaves [page] if it is the one on screen. */
    fun close(page: Page) {
        if (isTop(page)) @Suppress("DEPRECATION") onBackPressed()
    }

    /** Rebuilds the page on top, e.g. after a setting changed. */
    fun refresh() {
        stack.lastOrNull()?.let {
            keepScroll(it)
            show(it, forward = null)
        }
    }

    /** The first view of [type] in the page, its own list or the scroll around it. */
    private fun <T : View> find(view: View?, type: Class<T>): T? {
        if (view == null) return null
        if (type.isInstance(view)) return type.cast(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) find(view.getChildAt(i), type)?.let { return it }
        return null
    }

    private fun keepScroll(page: Page) {
        val content = body.getChildAt(0)
        page.scrollY = find(content, ScrollView::class.java)?.scrollY ?: 0
        val list = find(content, android.widget.AbsListView::class.java)
        if (list != null && list.childCount > 0) {
            page.listRow = list.firstVisiblePosition
            page.listTop = list.getChildAt(0).top - list.paddingTop
            page.listId = list.adapter?.takeIf { it.hasStableIds() }?.getItemId(list.firstVisiblePosition)
        } else {
            page.listRow = -1
        }
    }

    private fun restoreScroll(page: Page, content: View) {
        find(content, ScrollView::class.java)?.let { sv -> val y = page.scrollY; sv.post { sv.scrollTo(0, y) } }
        val row = page.listRow
        if (row >= 0) find(content, android.widget.ListView::class.java)?.let { lv ->
            val top = page.listTop
            val id = page.listId
            lv.post {
                val adapter = lv.adapter ?: return@post
                val at = if (id != null) (0 until adapter.count).firstOrNull { adapter.getItemId(it) == id } ?: row else row
                if (at < adapter.count) lv.setSelectionFromTop(at, top)
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (stack.size > 1) {
            stack.removeLast()
            show(stack.last(), forward = false)
        } else {
            dismiss()
        }
    }

    private fun show(page: Page, forward: Boolean?) {
        val view = runCatching { page.build(this) }.getOrElse {
            Diary.e("ui", "page ${page.javaClass.simpleName} failed", it)
            kit.note(it.toString())
        }
        val content = if (!page.scrolls || view is ScrollView || view is android.widget.ListView) view else ScrollView(activity).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            addView(view)
            setPadding(0, 0, 0, kit.dp(24))
            clipToPadding = false
        }
        body.removeAllViews()
        body.addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        if (forward != true) restoreScroll(page, content)
        if (forward != null) {
            content.translationX = (if (forward) 1 else -1) * kit.dp(48).toFloat()
            content.alpha = 0f
            content.animate().translationX(0f).alpha(1f).setDuration(180).start()
        }
        buildBar(page)
    }

    private fun buildBar(page: Page) {
        bar.removeAllViews()
        // The first-run screen's own page has nowhere to go back to: TikTok starts from its button.
        if (!(standalone && stack.size == 1)) bar.addView(kit.icon(Glyph.back(palette.text)).apply {
            setPadding(kit.dp(10), kit.dp(10), kit.dp(10), kit.dp(10))
            background = kit.ripple(mask = kit.rounded(0xFFFFFFFF.toInt(), 22))
            contentDescription = "Back"
            setOnClickListener { @Suppress("DEPRECATION") onBackPressed() }
        }, FrameLayout.LayoutParams(kit.dp(44), kit.dp(44), Gravity.CENTER_VERTICAL or Gravity.START).apply {
            marginStart = kit.dp(4)
        })
        bar.addView(kit.text(page.title(strings), Tux.Font.TITLE).apply {
            gravity = Gravity.CENTER
            maxLines = 1
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
    }

    @Suppress("DEPRECATION")
    private fun android.view.Window.drawEdgeToEdge() {
        addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        statusBarColor = Color.TRANSPARENT
        navigationBarColor = Color.TRANSPARENT
        var flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        if (!palette.dark) {
            flags = flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            if (Build.VERSION.SDK_INT >= 26) flags = flags or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        }
        decorView.systemUiVisibility = flags
    }

    /** Asks whether to restart TikTok now, for settings that apply at start. */
    fun offerRestart() {
        if (standalone) return
        val theme = if (palette.dark) {
            android.R.style.Theme_DeviceDefault_Dialog_Alert
        } else {
            android.R.style.Theme_DeviceDefault_Light_Dialog_Alert
        }
        android.app.AlertDialog.Builder(activity, theme)
            .setTitle(strings.restartTitle)
            .setMessage(strings.restartText)
            .setNegativeButton(strings.later, null)
            .setPositiveButton(strings.restart) { _, _ -> restartTikTok(activity) }
            .show()
    }

    companion object {
        /** Opens the mod's screen at [first] (its main page unless told otherwise); Back from it closes the screen. */
        fun open(activity: Activity, first: Page = MainPage()) {
            if (activity.isFinishing) return
            activity.runOnUiThread {
                runCatching { RibaScreen(activity, first).show() }
                    .onFailure { Diary.e("ui", "could not open the screen", it) }
            }
        }

        /** The first-run screen over [activity], which TikTok's code never runs in; [closed] when it goes away. */
        fun openStandalone(activity: Activity, first: Page, closed: () -> Unit): Dialog =
            RibaScreen(activity, first, standalone = true).apply {
                setOnDismissListener { closed() }
                show()
            }

        fun restartTikTok(activity: Activity) {
            val launch = activity.packageManager.getLaunchIntentForPackage(activity.packageName) ?: return
            activity.startActivity(Intent.makeRestartActivityTask(launch.component))
            Runtime.getRuntime().exit(0)
        }
    }
}
