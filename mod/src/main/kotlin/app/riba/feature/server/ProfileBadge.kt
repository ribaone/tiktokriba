package app.riba.feature.server

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Reflect
import app.riba.feature.Feature
import app.riba.feature.text.ProfileCopy
import app.riba.feature.theme.ThemeEngine
import app.riba.hook.Hooks
import app.riba.ui.Glyph
import app.riba.ui.RibaScreen
import app.riba.ui.Sheet
import app.riba.ui.page.SupporterPage
import app.riba.ui.Strings
import java.net.HttpURLConnection
import java.net.URL
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.ConcurrentHashMap

/**
 * A badge and a red SCAM mark next to the @username on someone's profile, from
 * the Riba server (Profiles). The name above it is left alone: it is the part of
 * the header TikTok and the user care most about. The @username is TikTok's
 * TuxTextView alone in a horizontal row; the marks go after it in that row. The
 * header is found from the profile's bell upwards (the feed behind the profile
 * shows the same text too). TikTok rebuilds the header, so the marks come back
 * after each layout. A tap on the badge tells what it is; a tap on SCAM, why.
 * A person marked SCAM also gets a plate in the header, under the name and the
 * counts, with the admins' reason (see [scamPlate]).
 */
object ProfileBadge : Feature {
    override val id = "profilebadge"

    private const val TAG = "riba_marks"

    /** The @username views on screen by uid, to redraw after an admin changes a profile. */
    private val labels = java.util.WeakHashMap<TextView, String>()

    /** Asks the server again for [uid] and redraws its marks wherever they are shown. */
    fun refresh(uid: String) {
        Profiles.forget(uid)
        Profiles.get(uid) { profile -> redraw(profile) }
    }

    /** [profile] is what the server holds now: kept, and drawn wherever its person's name is on screen. */
    fun changed(profile: Profiles.Profile) {
        Profiles.put(profile)
        main.post { redraw(profile) }
    }

    /** Main thread: every name and avatar on screen drawn again (a setting of how they are drawn changed). */
    fun restyle() {
        (Marks.uids() + AvatarFrames.uids()).forEach { uid -> Profiles.cached(uid)?.let(::redraw) }
    }

    /** Main thread: the profile header's marks, the marks after and styles of names (comments, feed, chats, profiles), and avatar frames. */
    private fun redraw(profile: Profiles.Profile) {
        synchronized(labels) { labels.filterValues { it == profile.uid }.keys.toList() }.forEach { keep(it, profile) }
        Marks.redraw(profile.uid, profile)
        AvatarFrames.redraw(profile.uid, profile)
    }
    private val main = Handler(Looper.getMainLooper())

    override fun wants(env: Env) = env.isMainProcess

    override fun install(env: Env): Boolean {
        ProfileCopy.onProfile += { component, bell -> show(component, bell, 0) }
        // Your own profile has no bell: its menu button (ProfileNavbarMenuProtocol, real
        // name) is there instead. When it is made, and each time it resumes (it is a
        // lifecycle observer), the marks are looked for as on someone else's profile.
        env.findClass(OWN_MENU)?.let { menu ->
            // The menu's icon comes a moment after the component, later on a busy start: looked for for 4 s.
            fun start(component: Any, attempt: Int = 0) {
                val icon = ProfileCopy.iconOf(component)
                if (icon == null) {
                    if (attempt < 12) main.postDelayed({ start(component, attempt + 1) }, 350)
                    else Diary.w(id, "own profile: no menu icon")
                    return
                }
                if (attempt > 0) Diary.i(id, "own profile: menu icon after ${attempt * 350} ms")
                icon.post { show(component, icon, 0) }
            }
            var hooked = 0
            menu.declaredMethods.firstOrNull { it.name == "onCreate" && it.parameterTypes.isEmpty() }?.let { created ->
                if (Hooks.after(created) { call -> call.thisObject?.let(::start) } != null) hooked++
            }
            menu.declaredMethods.firstOrNull { it.name == "onStateChanged" && it.parameterTypes.size == 2 }?.let { changed ->
                if (Hooks.after(changed) { call ->
                        if (call.args[1]?.toString() == "ON_RESUME") call.thisObject?.let(::start)
                    } != null) hooked++
            }
            Diary.i(id, "own profile menu: $hooked hooks")
        }
        // Pull to refresh on a profile: TikTok's ProfileState (real name) says it is
        // refreshing; the Riba profile of whoever is on screen is asked for again with it.
        env.findClass(PROFILE_STATE)?.let { state ->
            runCatching { state.getMethod("isRefreshing") }.getOrNull()?.let { m ->
                if (Hooks.after(m) { call -> if (call.result == true) pulled() } == null) Diary.w(id, "no pull hook")
            }
        } ?: Diary.w(id, "no ProfileState")
        return true
    }

    private const val PROFILE_STATE = "com.ss.android.ugc.profile.platform.framework.aweme.profile.viewmodel.ProfileState"

    @Volatile private var pulledAt = 0L

    /** A profile is being pulled to refresh: its Riba profile again, once per pull. */
    private fun pulled() {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - pulledAt < 2_000) return
        pulledAt = now
        main.post {
            val shown = synchronized(labels) { labels.filterKeys { it.isAttachedToWindow }.values.toSet() }
            if (shown.isNotEmpty()) Diary.i(id, "pulled: asking again for ${shown.size} profile(s)")
            shown.forEach(::refresh)
        }
    }

    private const val OWN_MENU = "com.ss.android.ugc.profile.business.profile.ProfileNavbarMenuProtocol"

    /** The profile's data and header fill in after the bell, late on a slow network: tries for 30 s. */
    private fun show(component: Any, bell: View, attempt: Int) {
        val why = runCatching { tryShow(component, bell) }.getOrElse { Diary.e(id, "could not mark", it); return }
        if (why == null) return
        if (attempt < 100 && bell.isAttachedToWindow) bell.postDelayed({ show(component, bell, attempt + 1) }, 300)
        else Diary.w(id, "gave up: $why")
    }

    /** Null when done, else what is still missing. */
    private fun tryShow(component: Any, bell: View): String? {
        val user = ProfileCopy.userOf(component) ?: return "no user"
        val uid = (Reflect.call(user, "getUid") as? String)?.takeIf { it.isNotBlank() && it != "0" } ?: return "no uid"
        val handle = (Reflect.call(user, "getUniqueId") as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: return "no username"
        val found = textView(bell, "@$handle") ?: return "no view for '@$handle'"
        val label = inRow(found) ?: return "no row for '@$handle'"
        synchronized(labels) { labels[label] = uid }
        Profiles.get(uid) { profile -> keep(label, profile) }
        val nickname = (Reflect.call(user, "getNickname") as? String)?.trim()?.takeIf { it.isNotEmpty() }
        decorate(bell, uid, nickname, 0)
        return null
    }

    /**
     * The profile's big name in its owner's style, and the frame around the big
     * avatar: the name is the header's view showing [nickname], the avatar the
     * largest avatar view in the header. Either may come late: tries for 6 s.
     * [bell]: a view of the header to look from (your own profile: the @username).
     */
    fun decorate(bell: View, uid: String, nickname: String?, attempt: Int = 0, named: Boolean = false, framed: Boolean = false) {
        var styled = named || nickname == null
        var around = framed
        if (!styled) nameView(bell, nickname!!)?.let { Marks.apply(it, uid, marks = false); styled = true }
        if (!around) AvatarFrames.near(bell, 8)?.takeIf { it.width > 0 }?.let { avatar ->
            AvatarFrames.put(avatar, uid)
            around = true
            if (attempt == 0 || !framed) Diary.i(id, "header avatar: ${avatar.javaClass.simpleName} ${avatar.width}px")
        }
        if (styled && around) return
        if (attempt < 20 && bell.isAttachedToWindow) bell.postDelayed({ decorate(bell, uid, nickname, attempt + 1, styled, around) }, 300)
        else {
            // What names there are in the header, to see where the name went.
            val texts = mutableListOf<String>()
            fun walk(v: View) {
                if (v is TextView && v.isShown && !v.text.isNullOrBlank() && texts.size < 12) texts += "${v.javaClass.simpleName}=${v.text.take(20)}"
                if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
            }
            if (!styled) (generateSequence(bell as View?) { it.parent as? View }.take(6).lastOrNull())?.let(::walk)
            Diary.i(id, "header of $uid: name ${if (styled) "styled" else "'$nickname' not found in $texts"}, avatar ${if (around) "found" else "not found"}")
        }
    }

    /**
     * The header's view showing [nickname]. TikTok draws pictures into the name's
     * text (the verified check, the arrow of your own accounts' list) as image
     * spans over placeholder characters: those do not count.
     */
    private fun nameView(bell: View, nickname: String): TextView? {
        fun shown(view: View): String? {
            val text = (view as? TextView)?.text ?: return null
            val plain = StringBuilder(text)
            if (text is android.text.Spanned) {
                text.getSpans(0, text.length, android.text.style.ReplacementSpan::class.java).forEach { span ->
                    for (i in text.getSpanStart(span) until text.getSpanEnd(span)) plain.setCharAt(i, '\uFFFC')
                }
            }
            return Marks.nameOf(plain.toString().replace("\uFFFC", "")).trim()
        }
        var node = bell.parent as? ViewGroup
        while (node != null) {
            find(node) { it is TextView && it.isShown && shown(it) == nickname }?.let { return it as TextView }
            node = node.parent as? ViewGroup
        }
        return null
    }

    /**
     * The header's [text]: from the bell up, the first ancestor holding a text view
     * showing it. A verified account's check is drawn inside the same text, as an
     * image span on U+FFFC after the name, so those characters do not count.
     */
    private fun textView(bell: View, text: String): TextView? {
        fun shown(view: View) = (view as? TextView)?.text?.toString()?.replace("\uFFFC", "")?.trim()
        var node = bell.parent as? ViewGroup
        while (node != null) {
            find(node) { shown(it) == text && it.parent is LinearLayout }
                ?.let { return it as TextView }
            node = node.parent as? ViewGroup
        }
        return null
    }

    /** The row the marks share with a header's @username. */
    private class NameRow(context: android.content.Context) : LinearLayout(context)

    /**
     * [label] in a horizontal row the marks can follow. In the older header the
     * @username already has one; in the left-aligned header (2026) it sits in
     * the column under the name, so it is moved into a [NameRow] of its own that
     * takes its place and its layout in that column.
     */
    private fun inRow(label: TextView): TextView? {
        val parent = label.parent as? LinearLayout ?: return null
        if (parent.orientation == LinearLayout.HORIZONTAL) return label
        val at = parent.indexOfChild(label)
        val row = NameRow(label.context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = label.visibility
        }
        val params = label.layoutParams
        parent.removeViewAt(at)
        row.addView(label, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.CENTER_VERTICAL
        })
        parent.addView(row, at, params)
        Diary.i(id, "@username moved into a row of its own")
        return label
    }

    private fun find(view: View, match: (View) -> Boolean): View? {
        if (match(view)) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) find(view.getChildAt(i), match)?.let { return it }
        return null
    }

    /** What one name row shows: TikTok's [label] and our marks after it, if any. */
    private class Marked(val label: TextView) {
        var marks: View? = null
        var squeezed = false
        /** The SCAM plate under the name and counts, if the person is marked. */
        var plate: View? = null
    }

    /** Shows [profile]'s marks after [label], replacing what was there. */
    private fun keep(label: TextView, profile: Profiles.Profile) {
        val row = label.parent as? LinearLayout ?: return
        val state = (row.getTag(TAG.hashCode()) as? Marked)?.takeIf { it.label === label } ?: Marked(label).also { state ->
            row.setTag(TAG.hashCode(), state)
            // TikTok rebuilds the header and drops what it did not put there: put it back.
            row.viewTreeObserver.addOnGlobalLayoutListener { attach(state) }
        }
        state.marks?.let { (it.parent as? ViewGroup)?.removeView(it) }
        state.marks = build(label, profile)
        state.plate?.let { (it.parent as? ViewGroup)?.removeView(it) }
        state.plate = profile.scam?.let { scamPlate(label, it) }
        attach(state)
        Diary.i(id, "${profile.uid}: ${profile.badge?.id ?: "no badge"}${if (profile.scam != null) ", SCAM" else ""}")
    }

    private fun attach(state: Marked) {
        val label = state.label
        val row = label.parent as? LinearLayout ?: return
        state.plate?.let { placePlate(label, it) }
        val marks = state.marks
        if (marks == null) {
            if (state.squeezed) {
                state.squeezed = false
                label.maxWidth = Int.MAX_VALUE
            }
            return
        }
        if (marks.parent !== row) {
            (marks.parent as? ViewGroup)?.removeView(marks)
            row.addView(marks, row.indexOfChild(label) + 1, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.CENTER_VERTICAL
            })
        }
        // A long username takes the whole row: it gives up the marks' width and
        // ends in an ellipsis instead of pushing them under the avatar. The row
        // and the column above it wrap their content, so their width follows the
        // text: measuring against them would shrink it a bit more on every
        // layout. The limit is the first ancestor sized by its own parent (the
        // header's column, which ends at the avatar).
        val bound = boundOf(row) ?: return
        val (box, left) = bound
        if (box.width <= 0) return
        marks.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val others = (0 until row.childCount).map(row::getChildAt)
            .filter { it !== label && it !== marks && it.visibility != View.GONE }.sumOf { it.width }
        val start = (marks.layoutParams as? ViewGroup.MarginLayoutParams)?.marginStart ?: 0
        val room = box.width - box.paddingRight - left - row.paddingLeft - row.paddingRight - others - marks.measuredWidth - start
        if (room > 0 && label.maxWidth != room) {
            state.squeezed = true
            label.maxWidth = room
            label.ellipsize = android.text.TextUtils.TruncateAt.END
            if (label.maxLines != 1) label.maxLines = 1
        }
        // A cut username is drawn shorter than its view, which keeps the full width:
        // the marks move left to just after the ellipsis.
        marks.translationX = -cutGap(label).toFloat()
    }

    /** How much narrower the ellipsized text is drawn than its view's room for text; 0 when it is not cut. */
    private fun cutGap(label: TextView): Int {
        val layout = label.layout ?: return 0
        if (layout.lineCount < 1 || layout.getEllipsisCount(0) <= 0) return 0
        val text = label.text ?: return 0
        val shown = label.paint.measureText(text, 0, layout.getLineStart(0) + layout.getEllipsisStart(0)) + label.paint.measureText("…")
        val room = label.width - label.totalPaddingLeft - label.totalPaddingRight
        return (room - shown.toInt()).coerceIn(0, room)
    }

    /**
     * The nearest ancestor of [row] whose width does not follow its content (a set
     * width or a weight), and where the row starts inside it.
     */
    private fun boundOf(row: View): Pair<ViewGroup, Int>? {
        var view: View = row
        var left = 0
        while (true) {
            val parent = view.parent as? ViewGroup ?: return null
            left += view.left
            val params = parent.layoutParams
            // A weighted column (the name's, next to the avatar) gets what is left in its row, whatever it holds.
            if (params?.width != ViewGroup.LayoutParams.WRAP_CONTENT || (params as? LinearLayout.LayoutParams)?.weight?.let { it > 0f } == true) return parent to left
            view = parent
        }
    }

    /** The badge and/or SCAM mark, or null when the profile has neither. */
    private fun build(label: TextView, profile: Profiles.Profile): View? {
        if (profile.badge == null && profile.scam == null) return null
        val context = label.context
        val dp = { v: Float -> TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, context.resources.displayMetrics).toInt() }
        val activity = activityOf(context)
        val s = Strings.of(context.resources)
        val box = LinearLayout(context).apply {
            tag = TAG
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        profile.badge?.let { badge ->
            // As tall as the username's letters, so the row keeps its height.
            val size = (label.textSize * 1.1f).toInt().coerceAtLeast(dp(14f))
            val icon = ImageView(context).apply {
                setImageDrawable(fallback(badge, size))
                contentDescription = badge.name
                // Wider than the picture, so it is easy to hit: the padding is pressable too.
                setPadding(dp(5f), 0, dp(5f), 0)
                setOnClickListener { activity?.let { a -> openBadge(a, badge) } }
            }
            Icons.load(badge.iconUrl) { bitmap -> if (bitmap != null) icon.setImageDrawable(BitmapDrawable(context.resources, bitmap)) }
            box.addView(icon, LinearLayout.LayoutParams(size + dp(10f), size).apply { marginStart = 0; marginEnd = -dp(5f) })
        }
        profile.scam?.let { scam ->
            val chip = TextView(context).apply {
                text = s.scamLabel
                setTextColor(ThemeEngine.fixed(Color.WHITE))
                setTextSize(TypedValue.COMPLEX_UNIT_PX, label.textSize * 0.72f)
                includeFontPadding = false
                paint.isFakeBoldText = true
                letterSpacing = 0.06f
                setPadding(dp(6f), dp(2f), dp(6f), dp(2f))
                background = GradientDrawable().apply {
                    // A warning: red whatever the theme does with TikTok's red.
                    setColor(ThemeEngine.fixed(0xFFE5243B.toInt()))
                    cornerRadius = dp(4f).toFloat()
                }
                setOnClickListener { activity?.let { a -> openScam(a, scam) } }
            }
            box.addView(chip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(5f) })
        }
        return box
    }

    /**
     * The header's column (name and counts, then the buttons, the bio, the links)
     * and the child of it that holds [label]. The header is built from plain
     * LinearLayouts; the column is the outermost vertical one of them. Above it
     * is TikTok's own page (a LinearLayout subclass, header, highlights, tabs),
     * where the plate would land under the whole header.
     */
    private fun columnOf(label: View): Pair<LinearLayout, View>? {
        var child: View = label
        var node = label.parent
        var found: Pair<LinearLayout, View>? = null
        while (node is LinearLayout && (node.javaClass == LinearLayout::class.java || node is NameRow)) {
            if (node.orientation == LinearLayout.VERTICAL) found = node to child
            child = node
            node = node.parent
        }
        return found
    }

    /**
     * Puts [plate] right under the block with the name and the counts, above the
     * buttons, as one more row of the column: what is below moves down. Its sides
     * line up with the row that follows (TikTok's buttons). TikTok leaves rows it
     * did not make alone, but rebuilds the header now and then: this runs after
     * each layout of the name row and puts the plate back if it is gone.
     */
    private fun placePlate(label: View, plate: View) {
        val (column, block) = columnOf(label) ?: return
        if (plate.parent === column) return
        (plate.parent as? ViewGroup)?.removeView(plate)
        val at = column.indexOfChild(block) + 1
        val dp = { v: Float -> TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, column.resources.displayMetrics).toInt() }
        val next = (column.getChildAt(at)?.layoutParams as? ViewGroup.MarginLayoutParams)
        val params = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginStart = next?.marginStart?.takeIf { it > 0 } ?: dp(16f)
            marginEnd = next?.marginEnd?.takeIf { it > 0 } ?: dp(16f)
            topMargin = dp(12f)
        }
        // Not during the column's own layout pass: right after it.
        column.post { if (plate.parent == null) column.addView(plate, at.coerceAtMost(column.childCount), params) }
    }

    /**
     * A Material 3 card in the error container colours: a warning icon, "Marked
     * as a scammer", the admins' reason (three lines at most) and who marked them
     * and when. Light or dark after TikTok's own text colour on the page (the
     * @username's). A tap opens the whole reason.
     */
    private fun scamPlate(label: TextView, scam: Profiles.Scam): View {
        val context = label.context
        val dp = { v: Float -> TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, context.resources.displayMetrics).toInt() }
        val s = Strings.of(context.resources)
        val dark = luminance(label.currentTextColor) > 0.5
        // Material 3 baseline error roles, kept out of the theme's reach.
        val container = ThemeEngine.fixed(if (dark) 0xFF8C1D18.toInt() else 0xFFF9DEDC.toInt())
        val onContainer = ThemeEngine.fixed(if (dark) 0xFFF9DEDC.toInt() else 0xFF410E0B.toInt())
        fun weight(w: Int, base: android.graphics.Typeface?) =
            if (android.os.Build.VERSION.SDK_INT >= 28) android.graphics.Typeface.create(base, w, false)
            else android.graphics.Typeface.create(base, if (w >= 600) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
        val base = label.typeface

        val card = LinearLayout(context).apply {
            tag = PLATE
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(16f), dp(12f), dp(16f), dp(12f))
            val shape = GradientDrawable().apply { setColor(container); cornerRadius = dp(16f).toFloat() }
            val mask = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dp(16f).toFloat() }
            background = android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(ThemeEngine.fixed((onContainer and 0xFFFFFF) or 0x1F000000)), shape, mask,
            )
            isClickable = true
            setOnClickListener { activityOf(it.context)?.let { a -> openScam(a, scam) } }
        }
        card.addView(ImageView(context).apply { setImageDrawable(Glyph.warning(onContainer)) },
            LinearLayout.LayoutParams(dp(24f), dp(24f)).apply { marginEnd = dp(12f) })

        val texts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val title = TextView(context).apply {
            text = s.scamTitle
            setTextColor(onContainer)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = weight(600, base)
            includeFontPadding = false
            // As tall as the icon, so the title sits level with it.
            gravity = Gravity.CENTER_VERTICAL
        }
        texts.addView(title, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(24f)))
        val reason = scam.reason.trim()
        if (reason.isNotEmpty()) texts.addView(TextView(context).apply {
            text = reason
            setTextColor(onContainer)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = weight(400, base)
            setLineSpacing(0f, 1.1f)
            maxLines = 3
            ellipsize = android.text.TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2f) })
        texts.addView(TextView(context).apply {
            text = s.scamFooter + (markedOn(scam, s)?.let { ", $it" } ?: "")
            setTextColor(ThemeEngine.fixed((onContainer and 0xFFFFFF) or 0xB3000000.toInt()))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = weight(500, base)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6f) })
        card.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        card.contentDescription = listOf(s.scamTitle, reason).filter(String::isNotEmpty).joinToString(". ")
        return card
    }

    private const val PLATE = "riba_scam_plate"

    private fun luminance(color: Int): Double =
        (0.299 * Color.red(color) + 0.587 * Color.green(color) + 0.114 * Color.blue(color)) / 255.0

    /** The day [scam] was marked, as the phone writes dates; null if the server's time does not parse. */
    private fun markedOn(scam: Profiles.Scam, s: Strings): String? = runCatching {
        DateFormat.getDateInstance(DateFormat.LONG, s.locale).format(Date(java.time.Instant.parse(scam.markedAt).toEpochMilli()))
    }.getOrNull()

    /** The badge the mod offers to get (in the future, to buy): its sheet has "I want one too". */
    const val SUPPORTER = "supporter"

    /**
     * The badge's name and what it is for, in a sheet with "Got it". The supporter
     * badge, when this account does not own it, also has "I want one too", which
     * opens the page about getting it.
     */
    fun openBadge(activity: Activity, badge: Profiles.Badge) {
        val s = Strings.of(activity.resources)
        val wanted = badge.id == SUPPORTER && RibaAccount.ownedBadges().none { it.id == badge.id }
        val buttons = listOfNotNull(
            if (wanted) Sheet.Button(s.badgeWant, primary = true) { RibaScreen.open(activity, SupporterPage(badge)) } else null,
            Sheet.Button(s.gotIt, primary = !wanted),
        )
        Sheet.show(activity, badge.name, emptyList(), badge.description.ifBlank { null }, buttons) { kit ->
            val size = kit.dp(88)
            val glow = badge.color?.let { runCatching { Color.parseColor(it) }.getOrNull() } ?: kit.palette.accent
            android.widget.FrameLayout(activity).apply {
                setPadding(0, kit.dp(6), 0, kit.dp(12))
                // A soft disc in the badge's colour behind the picture.
                addView(View(activity).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        gradientType = GradientDrawable.RADIAL_GRADIENT
                        gradientRadius = size * 0.75f
                        colors = intArrayOf(Sheet.withAlpha(glow, 0x55), Sheet.withAlpha(glow, 0x00))
                    }
                }, android.widget.FrameLayout.LayoutParams(size + kit.dp(48), size + kit.dp(48), Gravity.CENTER))
                addView(ImageView(activity).apply {
                    setImageDrawable(Icons.cached(badge.iconUrl)?.let { BitmapDrawable(resources, it) } ?: fallback(badge, size))
                    Icons.load(badge.iconUrl) { bitmap -> bitmap?.let { setImageDrawable(BitmapDrawable(resources, it)) } }
                }, android.widget.FrameLayout.LayoutParams(size, size, Gravity.CENTER))
            }
        }
    }

    /** Why the person is marked SCAM and since when, in a sheet. */
    fun openScam(activity: Activity, scam: Profiles.Scam) {
        val s = Strings.of(activity.resources)
        val date = markedOn(scam, s)
        Sheet.show(activity, null, emptyList(), null, listOf(Sheet.Button(s.gotIt, primary = true))) { kit ->
            val p = kit.palette
            val red = 0xFFFE2C55.toInt()
            kit.vertical().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(kit.dp(16), kit.dp(4), kit.dp(16), kit.dp(4))
                addView(android.widget.FrameLayout(activity).apply {
                    background = kit.rounded(Sheet.withAlpha(red, 0x26), 36)
                    addView(ImageView(activity).apply { setImageDrawable(Glyph.warning(red)) },
                        android.widget.FrameLayout.LayoutParams(kit.dp(36), kit.dp(36), Gravity.CENTER))
                }, LinearLayout.LayoutParams(kit.dp(72), kit.dp(72)))
                addView(kit.text("SCAM", app.riba.ui.Tux.Font.LARGE, red).apply {
                    gravity = Gravity.CENTER
                    letterSpacing = 0.12f
                    setPadding(0, kit.dp(12), 0, 0)
                })
                addView(kit.text(s.scamTitle, app.riba.ui.Tux.Font.P1_SEMIBOLD).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, kit.dp(4), 0, kit.dp(14))
                })
                addView(kit.vertical().apply {
                    background = kit.rounded(Sheet.withAlpha(red, 0x18), 16)
                    setPadding(kit.dp(16), kit.dp(14), kit.dp(16), kit.dp(14))
                    addView(kit.text(s.scamReason, app.riba.ui.Tux.Font.CAPTION_SEMIBOLD, red))
                    addView(kit.text(scam.reason, app.riba.ui.Tux.Font.P1).apply {
                        setPadding(0, kit.dp(4), 0, 0)
                        setLineSpacing(0f, 1.2f)
                        setTextIsSelectable(true)
                    })
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                addView(kit.text(s.scamFooter + (date?.let { " · $it" } ?: ""), app.riba.ui.Tux.Font.CAPTION, p.textSecondary).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, kit.dp(10), 0, kit.dp(6))
                })
            }
        }
    }

    /** Until (or instead of, for SVG) the picture: a disc in the badge's colour with a check. */
    fun fallback(badge: Profiles.Badge, size: Int): Drawable {
        val color = runCatching { Color.parseColor(badge.color) }.getOrDefault(0xFF25B7AE.toInt())
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
        Glyph.check(Color.WHITE).apply { setBounds(size / 5, size / 5, size * 4 / 5, size * 4 / 5) }.draw(canvas)
        return BitmapDrawable(null, bitmap)
    }

    fun activityOf(context: Context?): Activity? {
        var c = context
        while (c != null) {
            if (c is Activity) return c
            c = (c as? ContextWrapper)?.baseContext
        }
        return null
    }

    /** Badge pictures, downloaded once. PNG and WebP; SVG stays the fallback (Android cannot draw it). */
    object Icons {
        private val cache = ConcurrentHashMap<String, Bitmap>()

        /** The picture if it was downloaded already. */
        fun cached(url: String): Bitmap? = cache[url]

        fun load(url: String, then: (Bitmap?) -> Unit) {
            cache[url]?.let { return then(it) }
            if (url.endsWith(".svg", ignoreCase = true)) return then(null)
            RibaAccount.handler.post {
                val bitmap = runCatching {
                    val conn = URL(app.riba.core.RibaApi.here(url)).openConnection() as HttpURLConnection
                    conn.connectTimeout = 10_000
                    conn.readTimeout = 10_000
                    try { conn.inputStream.use(BitmapFactory::decodeStream) } finally { conn.disconnect() }
                }.getOrNull()
                if (bitmap != null) cache[url] = bitmap
                main.post { then(bitmap) }
            }
        }
    }
}
