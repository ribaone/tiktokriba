package app.riba.feature.theme

import android.app.Activity
import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import app.riba.core.Account
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Prefs
import app.riba.feature.Feature
import app.riba.hook.Hooks
import java.net.HttpURLConnection
import java.net.URL
import java.util.Collections
import java.util.WeakHashMap

/**
 * A Material 3 navigation bar in place of TikTok's bottom tabs.
 *
 * TikTok's tab bar is a horizontal LinearLayout of five tabs (each with an
 * icon, a label and a content description), the middle one a Button that
 * opens the camera; it is found by that shape once laid out, not by its
 * obfuscated id. The mod draws its own bar there ([Bar]): Material's container
 * colour, Material Symbols style icons (outlined, filled when chosen), the
 * pill indicator behind the chosen one, labels, badges in the error colour,
 * and the camera as a small FAB. It is drawn as the row's foreground, over
 * TikTok's tabs: they stay in place under it and still take the taps, so TikTok's own navigation does everything, and the
 * bar follows which of them is selected and what badges they show.
 *
 * Tabs are told apart by place (home first, profile last, inbox before it, the
 * camera in the middle) and Friends by its label. A tab the mod has no icon for
 * (Shop, say) keeps TikTok's own, drawn in the bar's colours. The profile tab
 * shows the signed-in account's avatar once it has been fetched.
 */
object NavBar : Feature {
    override val id = "navbar"

    private val bars = Collections.synchronizedMap(WeakHashMap<View, Bar>())
    private val watched = WeakHashMap<Activity, Boolean>()
    private lateinit var env: Env

    /** Labels of the Friends tab (and Following, which has the same icon) in TikTok's languages. */
    private val FRIENDS = listOf("друзья", "friends", "друзі", "подписки", "following")

    override fun wants(env: Env) = env.isMainProcess && Prefs.theme == ThemeEngine.MATERIAL

    override fun install(env: Env): Boolean {
        this.env = env
        // The bar is the row's foreground, over TikTok's tabs whatever TikTok does to them
        // (it sets their alpha back on each tab change); TikTok may not put another there.
        val setForeground = View::class.java.getMethod("setForeground", Drawable::class.java)
        Hooks.before(setForeground) { call ->
            val bar = bars[call.thisObject as View] ?: return@before
            call.args[0] = bar
        } ?: return false
        if (Prefs.m3Floating) {
            // A floating bar leaves the row clear around it: TikTok's colour for the row is kept
            // (it tells light from dark) in a drawable that draws nothing.
            val setBackground = View::class.java.getMethod("setBackgroundDrawable", Drawable::class.java)
            Hooks.before(setBackground) { call ->
                val bar = bars[call.thisObject as View] ?: return@before
                val clear = bar.clear ?: return@before
                val d = call.args[0]
                if (d === clear) return@before
                (d as? ColorDrawable)?.let { clear.color = it.color }
                call.args[0] = clear
            } ?: return false
        }
        env.app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, state: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityResumed(activity: Activity) {
                // Not at creation: asking for the window's views then would build them too early.
                if (watched.put(activity, true) == null) watch(activity)
            }
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
        return true
    }

    /**
     * Looks for the bar after each layout of [activity], and again whenever the one
     * it found is gone: TikTok builds a new tab row when the account is switched
     * or the home screen is rebuilt (after a link opened over it, say). While the
     * bar is on screen a layout costs one check; the search itself runs at most
     * every 300 ms, with one more try after the last layout.
     */
    private fun watch(activity: Activity) {
        val decor = activity.window?.decorView ?: return
        decor.viewTreeObserver.addOnGlobalLayoutListener(object : ViewTreeObserver.OnGlobalLayoutListener {
            var row: java.lang.ref.WeakReference<LinearLayout>? = null
            var searchedAt = 0L
            var pending = false
            val retry = Runnable { pending = false; look() }

            override fun onGlobalLayout() = look()

            fun look() {
                val known = row?.get()
                if (known != null && known.isAttachedToWindow && bars[known] != null) return
                val now = SystemClock.uptimeMillis()
                if (now - searchedAt < 300) {
                    if (!pending) { pending = true; decor.postDelayed(retry, 300) }
                    return
                }
                searchedAt = now
                val found = find(decor) ?: return
                row = java.lang.ref.WeakReference(found)
                if (bars[found] == null) runCatching { replace(found) }.onFailure { Diary.w(id, "could not replace the bar", it) }
            }
        })
    }

    private fun find(v: View): LinearLayout? {
        if (v is LinearLayout && looksLikeBar(v)) return v
        if (v is ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i))?.let { return it }
        return null
    }

    private fun looksLikeBar(v: LinearLayout): Boolean {
        if (v.orientation != LinearLayout.HORIZONTAL || v.childCount !in 4..6 || !v.isShown) return false
        val root = v.rootView
        if (v.width < root.width * 0.9 || v.height <= 0 || v.height > v.resources.displayMetrics.density * 96) return false
        val loc = IntArray(2).also(v::getLocationOnScreen)
        if (loc[1] < root.height * 0.75) return false
        var tabs = 0
        var create = 0
        for (i in 0 until v.childCount) {
            val c = v.getChildAt(i)
            if (c !is ViewGroup || c.contentDescription == null) return false
            if (isCreate(c)) create++ else if (hasIconAndLabel(c)) tabs++
        }
        return create <= 1 && tabs >= 3 && tabs + create == v.childCount
    }

    /** A tab's label, not a badge's count ("3", "99+"). */
    private fun isLabel(text: CharSequence) = text.isNotBlank() && !text.all { it.isDigit() || it == '+' }

    /** The camera tab: a picture and no label (or a Button). */
    private fun isCreate(v: View): Boolean {
        if (v is Button) return true
        if (v !is ViewGroup) return false
        var image = false
        var label = false
        fun walk(g: ViewGroup, depth: Int) {
            for (i in 0 until g.childCount) {
                when (val c = g.getChildAt(i)) {
                    is TextView -> if (isLabel(c.text)) label = true
                    is ImageView -> image = true
                    is ViewGroup -> if (depth < 2) walk(c, depth + 1)
                }
            }
        }
        walk(v, 0)
        return image && !label
    }

    private fun hasIconAndLabel(g: ViewGroup): Boolean {
        var icon = false
        var label = false
        fun walk(v: ViewGroup, depth: Int) {
            for (i in 0 until v.childCount) {
                when (val c = v.getChildAt(i)) {
                    is ImageView -> icon = true
                    is TextView -> if (isLabel(c.text)) label = true
                    is ViewGroup -> if (depth < 2) walk(c, depth + 1)
                }
            }
        }
        walk(g, 0)
        return icon && label
    }

    /** The label a tab shows, or its content description. */
    private fun labelOf(tab: View): String {
        if (tab is ViewGroup) {
            fun walk(g: ViewGroup, depth: Int): String? {
                for (i in 0 until g.childCount) {
                    when (val c = g.getChildAt(i)) {
                        is TextView -> if (isLabel(c.text)) return c.text.toString()
                        is ViewGroup -> if (depth < 2) walk(c, depth + 1)?.let { return it }
                    }
                }
                return null
            }
            walk(tab, 0)?.let { return it }
        }
        return tab.contentDescription?.toString().orEmpty()
    }

    /** The picture of a tab: its largest image that is not a badge's dot. */
    private fun iconOf(tab: View): ImageView? {
        if (tab !is ViewGroup) return null
        val least = 14 * tab.resources.displayMetrics.density
        var best: ImageView? = null
        fun walk(g: ViewGroup, depth: Int) {
            for (i in 0 until g.childCount) {
                when (val c = g.getChildAt(i)) {
                    is ImageView -> if (c.visibility == View.VISIBLE && c.width >= least && c.height >= least &&
                        (best == null || c.width * c.height > best!!.width * best!!.height)) best = c
                    is ViewGroup -> if (depth < 2) walk(c, depth + 1)
                }
            }
        }
        walk(tab, 0)
        return best
    }

    /**
     * The colour painted under the middle of [row], for when the row itself is clear.
     * Found the way the screen is drawn: what its parents and their parents drew before
     * it, the last drawn first. A video, or a picture as wide as the bar, counts as
     * black, as it is what is seen there; null when nothing solid is found.
     */
    private fun under(row: View): Int? {
        val at = IntArray(2).also(row::getLocationOnScreen)
        val x = at[0] + row.width / 2
        val y = at[1] + row.height / 2
        val budget = intArrayOf(600)
        val wide = (row.width * 0.8f).toInt()
        var child: View = row
        var parent = row.parent
        var level = 0
        while (parent is ViewGroup && level++ < 30) {
            for (i in parent.indexOfChild(child) - 1 downTo 0) painted(parent.getChildAt(i), x, y, wide, budget, at, 0)?.let { return it }
            solid(parent.background)?.let { return it }
            child = parent
            parent = parent.parent
        }
        return null
    }

    private fun painted(v: View, x: Int, y: Int, wide: Int, budget: IntArray, at: IntArray, depth: Int): Int? {
        if (budget[0]-- <= 0 || depth > 25 || v.visibility != View.VISIBLE || v.alpha < 0.9f || v.width == 0 || v.height == 0) return null
        v.getLocationOnScreen(at)
        if (x < at[0] || y < at[1] || x >= at[0] + v.width || y >= at[1] + v.height) return null
        val covers = v.width >= wide
        if (covers && (v is TextureView || v is SurfaceView || v is ImageView)) return 0xFF000000.toInt()
        if (v is ViewGroup) for (i in v.childCount - 1 downTo 0) painted(v.getChildAt(i), x, y, wide, budget, at, depth + 1)?.let { return it }
        return if (covers) solid(v.background) else null
    }

    private fun solid(d: Drawable?): Int? = (d as? ColorDrawable)?.color?.takeIf { it ushr 24 == 0xFF }

    /**
     * The signed-in account's avatar, small, for the profile tab. Asked of TikTok's
     * account service at most once a minute, away from the main thread; fetched again
     * only when the picture itself changes (its address minus the signed query).
     */
    private object Face {
        @Volatile var bitmap: Bitmap? = null
        @Volatile private var key: String? = null
        private var askedAt = -60_000L
        private var busy = false

        /** Asks again at the next draw: a new tab row may mean another account. */
        fun stale() {
            askedAt = -60_000L
        }

        fun get(env: Env, done: () -> Unit): Bitmap? {
            val now = SystemClock.uptimeMillis()
            if (!busy && now - askedAt >= 60_000) {
                askedAt = now
                busy = true
                Thread({
                    try {
                        load(env, done)
                    } finally {
                        busy = false
                    }
                }, "riba-nav-avatar").start()
            }
            return bitmap
        }

        private fun load(env: Env, done: () -> Unit) {
            val urls = Account.avatarUrls(env)
            if (urls.isEmpty()) {
                if (bitmap != null) {
                    bitmap = null
                    key = null
                    done()
                }
                return
            }
            val wanted = urls.first().substringBefore('?')
            if (wanted == key && bitmap != null) return
            val decoded = urls.firstNotNullOfOrNull { url -> runCatching { fetch(url) }.getOrNull() }
                ?: return Diary.w(id, "could not fetch the avatar (${urls.size} addresses)")
            bitmap = decoded
            key = wanted
            done()
        }

        private fun fetch(url: String): Bitmap? {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 10_000
            conn.readTimeout = 10_000
            val raw = try {
                conn.inputStream.use { it.readBytes() }
            } finally {
                conn.disconnect()
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 192) sample *= 2
            return BitmapFactory.decodeByteArray(raw, 0, raw.size, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    }

    private fun replace(view: LinearLayout) {
        val schemes = ThemeEngine.schemes ?: return
        Face.stale()
        val bar = Bar(view, schemes)
        bars[view] = bar
        view.foreground = bar
        if (Prefs.m3Floating) {
            val clear = Clear((view.background as? ColorDrawable)?.color ?: 0)
            bar.clear = clear
            view.background = clear
            // The row cut to the panel, TikTok's tabs with it (they would show around it),
            // and raised so Android draws Material's level 2 shadow under it.
            view.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, outline: Outline) {
                    val r = Bar.panel(v.width, v.height, v.resources.displayMetrics.density)
                    outline.setRoundRect(r.left.toInt(), r.top.toInt(), r.right.toInt(), r.bottom.toInt(), r.height() / 2)
                }
            }
            view.clipToOutline = true
            view.elevation = 3 * view.resources.displayMetrics.density
        }
        // The hairline above the bar: Material's bar has none.
        (view.parent as? ViewGroup)?.let { parent ->
            for (i in 0 until parent.childCount) {
                val c = parent.getChildAt(i)
                if (c !== view && c.height in 1..3 && c.width >= view.width * 0.9) c.alpha = 0f
            }
        }
        // Redraw when TikTok changes the chosen tab or a badge.
        view.viewTreeObserver.addOnPreDrawListener {
            if (bar.refresh()) view.invalidate()
            bar.strip.follow()
            true
        }
        Diary.i(id, "Material navigation bar over ${view.childCount} tabs")
    }

    private fun isDark(color: Int): Boolean {
        val r = (color shr 16) and 0xFF
        val g = (color shr 8) and 0xFF
        val b = color and 0xFF
        return (r * 299 + g * 587 + b * 114) / 1000 < 128
    }

    /** What one destination shows. */
    private class Item(val icon: Icon, val label: String, val selected: Boolean, val badge: String?, val create: Boolean, val tab: View)

    private enum class Icon { HOME, FRIENDS, CREATE, INBOX, PROFILE, OTHER }

    /** The row's background under a floating bar: holds the colour TikTok gives the row, draws nothing. */
    private class Clear(color: Int) : ColorDrawable(color) {
        override fun draw(canvas: Canvas) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSPARENT
    }

    /**
     * The strip under the bar, behind Android's navigation buttons, in the bar's
     * colour, so the two read as one bar, as in Material (TikTok leaves it black
     * on the feed and the page's colour elsewhere). TikTok is drawn edge to edge
     * and paints that strip with a view of its own, laid over its pages right
     * under the tab row: the strip is that view's foreground. Without such a view
     * it goes in the overlay of the nearest view around the row that reaches the
     * bottom of the screen. Nothing is drawn while the row is hidden or the bar
     * floats.
     */
    private class Strip(private val bar: Bar) : Drawable() {
        /** TikTok's own view under the row, if it has one. */
        private var under: View? = null
        /** Else: the view whose overlay holds the strip. */
        private var host: ViewGroup? = null
        private var drawn = false
        private var color = 0
        private val at = IntArray(2)
        private val other = IntArray(2)

        /** Each frame: puts the strip under the row, or takes it away. */
        fun follow() {
            val row = bar.row
            val want = bar.clear == null && row.isShown
            if (want && under == null && host == null) attach(row)
            val target: View = under ?: host ?: return
            if (host != null && want) {
                row.getLocationInWindow(at)
                target.getLocationInWindow(other)
                val top = at[1] + row.height - other[1]
                if (bounds.top != top || bounds.bottom != target.height || bounds.right != target.width) {
                    setBounds(0, top, target.width, target.height)
                }
            }
            if (want != drawn || (want && color != bar.container)) {
                drawn = want
                color = bar.container
                target.invalidate()
            }
        }

        private fun attach(row: View) {
            val root = row.rootView
            row.getLocationInWindow(at)
            val rowBottom = at[1] + row.height
            val most = (80 * row.resources.displayMetrics.density).toInt()
            // TikTok's strip: a sibling of the row or of one of its parents, just under the row.
            var child: View = row
            var parent = row.parent as? ViewGroup
            while (parent != null) {
                for (i in 0 until parent.childCount) {
                    val c = parent.getChildAt(i)
                    if (c === child || c is ViewGroup || c.visibility != View.VISIBLE) continue
                    c.getLocationInWindow(other)
                    if (kotlin.math.abs(other[1] - rowBottom) <= 2 && c.height in 1..most &&
                        other[1] + c.height >= root.height - 1 && c.width >= root.width * 0.9) {
                        c.foreground = this
                        under = c
                        Diary.i(id, "bar colour carried under it on TikTok's strip")
                        return
                    }
                }
                child = parent
                parent = parent.parent as? ViewGroup
            }
            var v = row.parent as? ViewGroup
            while (v != null) {
                v.getLocationInWindow(other)
                if (other[1] + v.height >= root.height && v.height > row.height) {
                    v.overlay.add(this)
                    host = v
                    return
                }
                v = v.parent as? ViewGroup
            }
        }

        override fun draw(canvas: Canvas) {
            if (!drawn || bounds.height() <= 0) return
            canvas.save()
            canvas.clipRect(bounds)
            canvas.drawColor(color)
            canvas.restore()
        }

        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(colorFilter: ColorFilter?) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.OPAQUE
    }

    /** The bar, drawn as the foreground of TikTok's tab row, over its tabs. */
    private class Bar(val row: LinearLayout, val schemes: Pair<Scheme, Scheme>) : Drawable() {
        var dark = false
            set(value) {
                if (field != value) {
                    field = value
                    invalidateSelf()
                }
            }
        /** Set when the bar floats: the row's background, which keeps TikTok's colour for it. */
        var clear: Clear? = null
        /** The bar's colour carried on under it, behind Android's navigation buttons. */
        val strip = Strip(this)
        val container get() = scheme.container
        private val scheme get() = if (dark) schemes.second else schemes.first
        private val d = row.resources.displayMetrics.density
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
        private val rect = RectF()
        private val path = Path()
        private var shown = ""
        private var items = emptyList<Item>()
        private var sampledAt = 0L
        private var drawnFace: Bitmap? = null
        private val tint = Paint()
        private val facePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private var faceShader: BitmapShader? = null
        private var shaderOf: Bitmap? = null
        private val fit = Matrix()

        /** Reads TikTok's tabs again; true when something to draw changed. */
        fun refresh(): Boolean {
            // TikTok paints the row as tabs change (setBackgroundColor recolours the drawable in
            // place): the page colour, or clear over the feed's video. That only tells the bar
            // light or dark; clear counts as dark, as TikTok's own bar is there.
            val wasDark = dark
            val now = (0 until row.childCount).map { read(row.getChildAt(it), it) }
            val face = Face.get(env) { row.postInvalidate() }
            val key = now.joinToString("|") { "${it.label}${it.selected}${it.badge}" } + "|${System.identityHashCode(face)}"
            val color = (clear ?: row.background as? ColorDrawable)?.color
            if (color != null && color ushr 24 >= 0x80) {
                dark = isDark(color)
            } else {
                // Clear: the colour is what is under the bar. Looked for again when a tab
                // changes, else a few times a second (a page may load under it).
                val time = SystemClock.uptimeMillis()
                if (key != shown || time - sampledAt >= 400) {
                    sampledAt = time
                    dark = under(row)?.let(::isDark) ?: true
                }
            }
            items = now
            if (key == shown && wasDark == dark && face === drawnFace) return false
            shown = key
            drawnFace = face
            return true
        }

        private fun read(tab: View, index: Int): Item {
            val label = tab.contentDescription?.toString().orEmpty()
            val create = isCreate(tab)
            val count = row.childCount
            val shown = labelOf(tab).trim().lowercase()
            val icon = when {
                create -> Icon.CREATE
                index == 0 -> Icon.HOME
                index == count - 1 -> Icon.PROFILE
                index == count - 2 && count >= 4 -> Icon.INBOX
                FRIENDS.any { shown.startsWith(it) } -> Icon.FRIENDS
                else -> Icon.OTHER
            }
            var badge: String? = null
            if (tab is ViewGroup) {
                for (i in 0 until tab.childCount) {
                    val c = tab.getChildAt(i)
                    if (c.visibility != View.VISIBLE || c.width <= 0) continue
                    // A count: a short text that is not the label. A dot: a small image beside the icon.
                    if (c is TextView && c.text.toString() != label && c.text.length in 1..4) badge = c.text.toString()
                    else if (c is ImageView && c.width < 12 * d && c.height < 12 * d && badge == null) badge = ""
                }
            }
            return Item(icon, label, tab.isSelected, badge, create, tab)
        }

        override fun draw(canvas: Canvas) {
            if (items.isEmpty()) refresh()
            val s = scheme
            val h = bounds.height().toFloat()
            val floating = clear != null
            if (floating) {
                // Material's floating toolbar: a full pill on the surface container, inset from
                // the edges (the row is cut to it); icons only, as TikTok's row is too low for labels.
                rect.set(panel(bounds.width(), bounds.height(), d))
                fill.color = s.container
                canvas.drawRoundRect(rect, rect.height() / 2, rect.height() / 2, fill)
            } else {
                canvas.drawColor(s.container)
            }
            val inner = if (floating) rect.height() - 8 * d else h
            // Material's bar is 80dp: a 64x32dp indicator 12dp from the top, a 24dp icon, a 12sp
            // label 4dp under it. TikTok's row is about 49dp and the feed is laid out for that,
            // so the same parts, compact: a 56x28dp indicator 5dp from the top, a 22dp icon and
            // an 11sp label (Material's small label) under it. A tall row gets the full sizes.
            val tall = h >= 72 * d
            val pillH = when {
                floating -> minOf(32 * d, inner)
                tall -> 32 * d
                else -> 28 * d
            }
            val pillW = when {
                floating -> 52 * d
                tall -> 64 * d
                else -> 56 * d
            }
            for ((i, item) in items.withIndex()) {
                val tab = row.getChildAt(i) ?: continue
                val cx = tab.left + tab.width / 2f
                if (item.create) {
                    // The one action, not a destination: Material's FAB colours, primary with its
                    // "on" colour, a rounded square a little larger than the indicators, centred.
                    if (floating) drawFab(canvas, cx, h / 2, 52 * d, minOf(32 * d, inner), s.primary, s.onPrimary)
                    else drawFab(canvas, cx, h / 2, (if (tall) 56 else 50) * d, (if (tall) 40 else 34) * d, s.primary, s.onPrimary)
                    continue
                }
                val label = item.label.isNotEmpty() && !floating
                val iconY = when {
                    !label -> h / 2
                    tall -> 12 * d + pillH / 2
                    else -> 5 * d + pillH / 2
                }
                if (item.selected) {
                    rect.set(cx - pillW / 2, iconY - pillH / 2, cx + pillW / 2, iconY + pillH / 2)
                    fill.color = s.secondaryContainer
                    canvas.drawRoundRect(rect, pillH / 2, pillH / 2, fill)
                }
                val color = if (item.selected) s.onSecondaryContainer else s.onSurfaceVariant
                val size = (if (tall || floating) 24 else 22) * d
                val face = drawnFace
                when {
                    item.icon == Icon.PROFILE && face != null -> drawFace(canvas, face, cx, iconY, size, item.selected, color)
                    item.icon == Icon.OTHER && drawOwn(canvas, item.tab, cx, iconY, size, color) -> {}
                    else -> drawIcon(canvas, item.icon, cx, iconY, size, color, item.selected)
                }
                if (label) {
                    text.textSize = (if (tall) 12 else 11) * row.resources.displayMetrics.scaledDensity
                    text.typeface = if (Build.VERSION.SDK_INT >= 28) Typeface.create(Typeface.DEFAULT, if (item.selected) 600 else 500, false)
                    else if (item.selected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                    text.color = if (item.selected) s.onSurface else s.onSurfaceVariant
                    // Long labels ("Входящие") are cut to the tab, not run into the next one.
                    val room = tab.width - 4 * d
                    val shown = if (text.measureText(item.label) <= room) item.label
                        else item.label.take(text.breakText(item.label, true, room - text.measureText("…"), null)) + "…"
                    canvas.drawText(shown, cx, iconY + pillH / 2 + (if (tall) 4 * d else 1.5f * d) - text.ascent(), text)
                }
                item.badge?.let { drawBadge(canvas, it, cx + 9 * d, iconY - 9 * d, s) }
            }
        }

        /** The account's avatar as a circle the icon's size; ringed when the tab is chosen. */
        private fun drawFace(canvas: Canvas, face: Bitmap, cx: Float, cy: Float, size: Float, chosen: Boolean, ring: Int) {
            if (shaderOf !== face) {
                faceShader = BitmapShader(face, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                shaderOf = face
            }
            val r = size / 2
            val side = minOf(face.width, face.height).toFloat()
            fit.setTranslate(-face.width / 2f, -face.height / 2f)
            fit.postScale(2 * r / side, 2 * r / side)
            fit.postTranslate(cx, cy)
            faceShader!!.setLocalMatrix(fit)
            facePaint.shader = faceShader
            canvas.drawCircle(cx, cy, r, facePaint)
            if (chosen) {
                stroke.color = ring
                stroke.strokeWidth = 2 * d
                canvas.drawCircle(cx, cy, r + 2 * d, stroke)
            }
        }

        /**
         * TikTok's own picture for a tab the mod has no icon for, in the bar's colour:
         * the tab's image view drawn here, scaled to the icon's size, its shape filled
         * with [color]. False when there is none to draw.
         */
        private fun drawOwn(canvas: Canvas, tab: View, cx: Float, cy: Float, size: Float, color: Int): Boolean {
            val image = iconOf(tab) ?: return false
            val scale = size * 1.15f / maxOf(image.width, image.height)
            val w = image.width * scale
            val h = image.height * scale
            tint.colorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)
            val saved = canvas.saveLayer(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2, tint)
            canvas.translate(cx - w / 2, cy - h / 2)
            canvas.scale(scale, scale)
            // A view that will not draw outside its own place leaves the gap, not a crash.
            runCatching { image.draw(canvas) }
            canvas.restoreToCount(saved)
            return true
        }

        private fun drawFab(canvas: Canvas, cx: Float, cy: Float, w: Float, h: Float, container: Int, content: Int) {
            rect.set(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2)
            fill.color = container
            canvas.drawRoundRect(rect, minOf(12 * d, h / 2), minOf(12 * d, h / 2), fill)
            stroke.color = content
            stroke.strokeWidth = 2.2f * d
            val arm = 7 * d
            canvas.drawLine(cx - arm, cy, cx + arm, cy, stroke)
            canvas.drawLine(cx, cy - arm, cx, cy + arm, stroke)
        }

        /** Material's badges: a 6dp dot, or a 16dp pill with the count. */
        private fun drawBadge(canvas: Canvas, count: String, x: Float, y: Float, s: Scheme) {
            fill.color = s.error
            if (count.isEmpty()) {
                canvas.drawCircle(x + 2 * d, y, 3 * d, fill)
                return
            }
            text.textSize = 11 * row.resources.displayMetrics.scaledDensity
            text.typeface = Typeface.DEFAULT_BOLD
            val w = maxOf(16 * d, text.measureText(count) + 8 * d)
            rect.set(x - 4 * d, y - 8 * d, x - 4 * d + w, y + 8 * d)
            canvas.drawRoundRect(rect, 8 * d, 8 * d, fill)
            text.color = s.onError
            canvas.drawText(count, rect.centerX(), rect.centerY() - (text.ascent() + text.descent()) / 2, text)
        }

        /** Material Symbols style icons on a 24 unit grid: outlined, or filled when chosen. */
        private fun drawIcon(canvas: Canvas, icon: Icon, cx: Float, cy: Float, size: Float, color: Int, filled: Boolean) {
            val u = size / 24
            canvas.save()
            canvas.translate(cx - size / 2, cy - size / 2)
            canvas.scale(u, u)
            stroke.color = color
            stroke.strokeWidth = 2f
            fill.color = color
            path.reset()
            when (icon) {
                Icon.HOME -> {
                    path.moveTo(4f, 10f); path.lineTo(12f, 3.5f); path.lineTo(20f, 10f); path.lineTo(20f, 20f)
                    path.lineTo(14.5f, 20f); path.lineTo(14.5f, 14f); path.lineTo(9.5f, 14f); path.lineTo(9.5f, 20f)
                    path.lineTo(4f, 20f); path.close()
                    canvas.drawPath(path, if (filled) fill.also { it.style = Paint.Style.FILL } else stroke)
                    if (filled) {
                        // The door stays open in the filled home.
                        fill.color = scheme.secondaryContainer
                        canvas.drawRect(10.5f, 15f, 13.5f, 20.5f, fill)
                        fill.color = color
                    }
                }
                Icon.FRIENDS -> {
                    if (filled) {
                        fill.style = Paint.Style.FILL
                        canvas.drawCircle(9f, 8f, 3.6f, fill)
                        canvas.drawCircle(16.5f, 9f, 2.8f, fill)
                        rect.set(2.5f, 13.5f, 15.5f, 26f); canvas.drawArc(rect, 180f, 180f, true, fill)
                        rect.set(14f, 14.5f, 22f, 24f); canvas.drawArc(rect, 180f, 180f, true, fill)
                    } else {
                        canvas.drawCircle(9f, 8f, 3.4f, stroke)
                        canvas.drawCircle(16.5f, 9f, 2.6f, stroke)
                        path.moveTo(3.5f, 19.5f); path.cubicTo(3.5f, 13f, 14.5f, 13f, 14.5f, 19.5f); path.close()
                        canvas.drawPath(path, stroke)
                        path.reset(); path.moveTo(16f, 14.2f); path.cubicTo(19.5f, 14.2f, 21f, 16.5f, 21f, 19.5f)
                        canvas.drawPath(path, stroke)
                    }
                }
                Icon.INBOX -> {
                    path.moveTo(4f, 5f); path.lineTo(20f, 5f); path.lineTo(20f, 16.5f); path.lineTo(8f, 16.5f)
                    path.lineTo(4f, 20.5f); path.close()
                    if (filled) {
                        fill.style = Paint.Style.FILL
                        canvas.drawPath(path, fill)
                        stroke.color = scheme.secondaryContainer
                        canvas.drawLine(8f, 9f, 16f, 9f, stroke)
                        canvas.drawLine(8f, 12.5f, 13f, 12.5f, stroke)
                    } else {
                        canvas.drawPath(path, stroke)
                        canvas.drawLine(8f, 9f, 16f, 9f, stroke)
                        canvas.drawLine(8f, 12.5f, 13f, 12.5f, stroke)
                    }
                }
                Icon.PROFILE -> {
                    if (filled) {
                        fill.style = Paint.Style.FILL
                        canvas.drawCircle(12f, 8f, 4.2f, fill)
                        rect.set(4f, 14f, 20f, 28f); canvas.drawArc(rect, 180f, 180f, true, fill)
                    } else {
                        canvas.drawCircle(12f, 8f, 3.8f, stroke)
                        path.moveTo(4.5f, 20f); path.cubicTo(4.5f, 13.5f, 19.5f, 13.5f, 19.5f, 20f); path.close()
                        canvas.drawPath(path, stroke)
                    }
                }
                // No picture of TikTok's to draw either: a plain circle.
                Icon.CREATE, Icon.OTHER -> canvas.drawCircle(12f, 12f, 7f, if (filled) fill.also { it.style = Paint.Style.FILL } else stroke)
            }
            canvas.restore()
        }

        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(colorFilter: ColorFilter?) {}
        companion object {
            /** Where a floating panel sits in a row of [w] by [h]. */
            fun panel(w: Int, h: Int, d: Float) = RectF(8 * d, 4 * d, w - 8 * d, h - 4 * d)
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity() = if (clear != null) PixelFormat.TRANSLUCENT else PixelFormat.OPAQUE
    }
}
