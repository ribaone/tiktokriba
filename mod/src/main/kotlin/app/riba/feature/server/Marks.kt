package app.riba.feature.server

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ReplacementSpan
import android.view.MotionEvent
import android.view.TouchDelegate
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import app.riba.ui.Strings

/**
 * A user's badge and SCAM mark written into the text of a view that shows their
 * name (comments, the author on a video, the chat title), as spans after the
 * name, and the name itself drawn in the style they chose (NameStyles). Unlike the profile (ProfileBadge), these names sit in layouts TikTok
 * builds in many shapes; spans need no place of their own in any of them.
 * Shown again whenever TikTok sets the name, and replaced, not added twice.
 */
object Marks {
    private const val TAG = 0x52494d4b // "RIMK": the uid a view's marks are for
    private const val WATCHED = 0x52494d57 // "RIMW": the view has our text watcher
    private const val NAME_ONLY = 0x52494d4e // "RIMN": only the name's style goes on this view, no marks after it
    private const val UNSTYLED = 0x52494d55 // "RIMU": only the marks go on this view, not the name's style
    private const val LEADING = 0x52494d4c // "RIML": the name is the first so many characters of a sentence: only they are styled
    private const val NAME = 0x52494d41 // "RIMA": the name the marks were put on, to tell when the view shows another one

    /** Marker for our spans, to find and drop them. */
    private interface Ours

    private const val SLOP_DP = 7f

    /**
     * The badge picture, centred on the letters and kept inside the line: an
     * ImageSpan on the baseline as tall as the text reaches above the line and is
     * cut off at the top in views that clip to their text (the @username).
     */
    private class BadgeSpan(private val drawable: Drawable, val badge: Profiles.Badge) : ReplacementSpan(), Ours {
        override fun getSize(paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
            fm?.let { paint.getFontMetricsInt(it) }
            return drawable.bounds.width()
        }

        override fun draw(canvas: Canvas, text: CharSequence?, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint) {
            val fm = paint.fontMetrics
            val size = minOf(drawable.bounds.height().toFloat(), (fm.descent - fm.ascent))
            val centre = y + (fm.ascent + fm.descent) / 2
            val drawTop = centre - size / 2
            canvas.save()
            canvas.translate(x, drawTop)
            val scale = size / drawable.bounds.height()
            canvas.scale(scale, scale)
            drawable.draw(canvas)
            canvas.restore()
        }
    }

    /** "SCAM" in white on red, rounded, as tall as the letters around it. */
    private class ScamSpan(private val label: String, val scam: Profiles.Scam) : ReplacementSpan(), Ours {
        override fun getSize(paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
            val small = Paint(paint).apply { textSize = paint.textSize * 0.7f; isFakeBoldText = true }
            return (small.measureText(label) + paint.textSize * 0.6f).toInt()
        }

        override fun draw(canvas: Canvas, text: CharSequence?, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint) {
            val small = Paint(paint).apply { textSize = paint.textSize * 0.7f; isFakeBoldText = true; color = Color.WHITE; isAntiAlias = true }
            val pad = paint.textSize * 0.25f
            val width = small.measureText(label) + pad * 2
            val fm = paint.fontMetrics
            val box = RectF(x + pad * 0.4f, y + fm.ascent * 0.8f, x + pad * 0.4f + width, y + fm.descent * 0.6f)
            val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE5243B.toInt() }
            canvas.drawRoundRect(box, pad, pad, bg)
            val textY = box.centerY() - (small.fontMetrics.ascent + small.fontMetrics.descent) / 2
            canvas.drawText(label, box.left + pad, textY, small)
        }
    }

    /** Every view marked so far (weakly), to redraw them when someone's marks change. */
    private val marked = java.util.WeakHashMap<TextView, Unit>()

    /** Whose names are marked on screen now. */
    fun uids(): Set<String> = synchronized(marked) { marked.keys.mapNotNull { it.getTag(TAG) as? String }.toSet() }

    /** Redraws every name of [uid] on screen with [profile] (their badge or SCAM changed). Main thread. */
    fun redraw(uid: String, profile: Profiles.Profile) {
        val labels = synchronized(marked) { marked.keys.filter { it.getTag(TAG) == uid } }
        labels.forEach { runCatching { show(it, uid, profile) } }
    }

    /**
     * Writes [uid]'s marks after the name in [label] and draws the name in their
     * style (when the server has any for them). [marks] false: the style only
     * (a profile's big name, whose badge sits after the @username); [style]
     * false: the marks only (your own @username, under your styled name).
     */
    fun apply(label: TextView, uid: String, marks: Boolean = true, style: Boolean = true, leading: Int = -1) {
        synchronized(marked) { marked[label] = Unit }
        if (app.riba.BuildConfig.DEV) app.riba.core.Diary.i("namemarks", "name of $uid: ${label.text?.take(24)} (${label.javaClass.simpleName} ${System.identityHashCode(label)})")
        label.setTag(TAG, uid)
        label.setTag(NAME, null)
        label.setTag(NAME_ONLY, !marks || leading > 0)
        label.setTag(LEADING, leading.takeIf { it > 0 })
        label.setTag(UNSTYLED, !style)
        watch(label)
        Profiles.get(uid) { profile -> show(label, uid, profile) }
    }

    /**
     * TikTok sets a name again (rebinding, its own late update) and drops the
     * marks with it: once per view, a text watcher puts them back when the text
     * changes without them, for the uid the view was last marked for.
     */
    private fun watch(label: TextView) {
        if (label.getTag(WATCHED) == true) return
        label.setTag(WATCHED, true)
        label.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(e: android.text.Editable?) {
                val uid = label.getTag(TAG) as? String ?: return
                val text = label.text as? CharSequence ?: return
                if (text is Spanned && (text.getSpans(0, text.length, Ours::class.java).isNotEmpty() ||
                        text.getSpans(0, text.length, NameStyles.Span::class.java).isNotEmpty())) return
                // A reused row (replies, lists) gets another person's name before it is
                // marked for them: the last person's marks must not come back on it.
                if (!sameName(label, text.toString())) {
                    label.setTag(TAG, null)
                    return
                }
                val profile = Profiles.cached(uid) ?: return
                if (!profile.marksName) return
                label.post { if (label.getTag(TAG) == uid) show(label, uid, profile) }
            }

            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        })
    }

    /** Whether [shown] still starts with the name the view was marked for (unknown: yes). */
    private fun sameName(label: TextView, shown: String): Boolean {
        val was = label.getTag(NAME) as? String ?: return true
        val leading = label.getTag(LEADING) as? Int
        val name = (if (leading != null) was.take(leading) else was).trim().removeSuffix("…")
        // Either may be the one cut short with "…" (fit).
        val now = shown.trim().removeSuffix("…")
        return name.isEmpty() || now.startsWith(name) || (now.isNotEmpty() && name.startsWith(now))
    }

    private fun show(label: TextView, uid: String, profile: Profiles.Profile) {
        if (label.getTag(TAG) != uid) return // the view shows someone else by now
        val current = label.text ?: return
        val name = without(current)
        if (!sameName(label, name.toString())) {
            label.setTag(TAG, null)
            return
        }
        label.setTag(NAME, name.toString())
        val marks = label.getTag(NAME_ONLY) != true
        val badge = profile.badge?.takeIf { marks }
        val scam = profile.scam?.takeIf { marks }
        val nameStyle = profile.nameStyle?.takeIf { label.getTag(UNSTYLED) != true && AvatarFrames.drawn(uid) }
        if (badge == null && scam == null && nameStyle == null) {
            val plain = NameStyles.strip(name)
            if (name.length != current.length || plain !== name) label.text = plain
            return
        }
        val text = SpannableStringBuilder(name)
        // In a sentence ("X liked your video") only the name at its start.
        val styled = (label.getTag(LEADING) as? Int)?.coerceAtMost(name.length) ?: name.length
        NameStyles.paint(text, styled, nameStyle, label)
        val size = (label.textSize * 1.05f).toInt()
        badge?.let { badge ->
            val cached = ProfileBadge.Icons.cached(badge.iconUrl)
            val drawable = cached?.let { BitmapDrawable(label.resources, it) } ?: ProfileBadge.fallback(badge, size)
            drawable.setBounds(0, 0, size, size)
            text.append("  ")
            text.setSpan(BadgeSpan(drawable, badge), text.length - 1, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            // The picture comes later the first time: draw again with it.
            if (cached == null) ProfileBadge.Icons.load(badge.iconUrl) { bitmap -> if (bitmap != null) show(label, uid, profile) }
        }
        scam?.let { scam ->
            text.append(" ")
            text.append("​")
            text.setSpan(ScamSpan(Strings.of(label.resources).scamLabel, scam), text.length - 1, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        label.text = text
        val tappable = badge != null || scam != null
        if (tappable) listen(label)
        label.post {
            fit(label, uid)
            if (tappable) around(label)
            NameStyles.place(label)
        }
        if (app.riba.BuildConfig.DEV) label.post {
            app.riba.core.Diary.i("namemarks", "set on $uid ${label.javaClass.simpleName} ${System.identityHashCode(label)}: ${label.text.length} chars (was ${name.length}), spans ${(label.text as? Spanned)?.getSpans(0, label.text.length, Ours::class.java)?.size}, width ${label.width}, shown ${label.isShown}, text \"${label.text}\"")
        }
    }

    /**
     * A name too long for its line is cut with "…" at the end, and the marks after
     * it with it: the name is shortened instead, so that the marks fit.
     */
    private fun fit(label: TextView, uid: String) {
        if (label.getTag(TAG) != uid) return
        val layout = label.layout ?: return
        val text = label.text as? Spanned ?: return
        // A name of one line: the view shows one, though the text may wrap into a second
        // line it hides (the inbox).
        val shownHeight = label.height - label.compoundPaddingTop - label.compoundPaddingBottom
        if (label.lineCount != 1 && label.maxLines != 1 && layout.getLineBottom(1) <= shownHeight) return
        // Cut with "…", or wider than the view: wrapped, or simply cut off.
        val inside = label.width - label.compoundPaddingLeft - label.compoundPaddingRight
        if (label.lineCount == 1 && layout.getEllipsisCount(0) == 0 && android.text.Layout.getDesiredWidth(text, label.paint) <= inside) return
        val first = text.getSpans(0, text.length, Ours::class.java).minOfOrNull { text.getSpanStart(it) } ?: return
        var end = first
        while (end > 0 && text[end - 1] == ' ') end--
        val marks = text.subSequence(end, text.length)
        val room = inside - android.text.Layout.getDesiredWidth(marks, label.paint) - label.paint.textSize * 0.2f
        if (room <= label.paint.textSize) return
        val name = android.text.TextUtils.ellipsize(text.subSequence(0, end), label.paint, room, android.text.TextUtils.TruncateAt.END)
        if (name.length >= end) return
        label.text = SpannableStringBuilder(name).append(marks)
    }

    /**
     * A tap on a mark opens what it means. The view keeps its own touch listener
     * (if TikTok set one) for everything else; around a mark the touch is ours, a
     * little wider than the mark and the whole height of the line, so it is easy
     * to hit and does not open the profile or the reply box instead.
     */
    private class Tap(val before: View.OnTouchListener?) : View.OnTouchListener {
        private var down: Ours? = null

        override fun onTouch(v: View, e: MotionEvent): Boolean {
            val label = v as? TextView ?: return before?.onTouch(v, e) ?: false
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    down = hit(label, e.x, e.y)
                    if (down != null) return true
                }
                MotionEvent.ACTION_UP -> down?.let { mark ->
                    down = null
                    if (hit(label, e.x, e.y) === mark) open(label, mark)
                    return true
                }
                MotionEvent.ACTION_CANCEL -> if (down != null) {
                    down = null
                    return true
                }
                else -> if (down != null) return true
            }
            return before?.onTouch(v, e) ?: false
        }
    }

    /**
     * The touches just outside [label] (the name's view often ends right at the
     * mark) reach it through a touch delegate on the nearest parent with room
     * around it. A parent only asks its delegate about touches no view in it took.
     */
    private class Around(val label: TextView, val host: ViewGroup, val before: TouchDelegate?) : TouchDelegate(Rect(), label) {
        private var down: Ours? = null

        override fun onTouchEvent(e: MotionEvent): Boolean {
            val at = offset(label, host)
            if (at == null || !label.isShown) return before?.onTouchEvent(e) ?: false
            val x = e.x - at.x
            val y = e.y - at.y
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    down = hit(label, x, y)
                    if (down != null) return true
                }
                MotionEvent.ACTION_UP -> down?.let { mark ->
                    down = null
                    if (hit(label, x, y) === mark) open(label, mark)
                    return true
                }
                MotionEvent.ACTION_CANCEL -> if (down != null) {
                    down = null
                    return true
                }
                else -> if (down != null) return true
            }
            return before?.onTouchEvent(e) ?: false
        }
    }

    /** Where [view] is inside [host], or null when it is not in it any more. */
    private fun offset(view: View, host: View): PointF? {
        var x = 0f
        var y = 0f
        var v = view
        while (v !== host) {
            val parent = v.parent as? View ?: return null
            x += v.left + v.translationX - parent.scrollX
            y += v.top + v.translationY - parent.scrollY
            v = parent
        }
        return PointF(x, y)
    }

    /**
     * Puts [Around] on [label]'s parents, from the nearest up to the first one that
     * has the slop around the label inside it or takes touches itself (a comment's
     * row: reply). A touch none of the views inside took goes up through each.
     */
    private fun around(label: TextView) {
        if (label.width == 0) return
        val slop = SLOP_DP * label.resources.displayMetrics.density
        var host = label.parent as? ViewGroup
        var depth = 0
        while (host != null && depth++ < 5) {
            val at = offset(label, host) ?: return
            val existing = host.touchDelegate
            if (!(existing is Around && existing.label === label)) host.touchDelegate = Around(label, host, existing)
            val roomy = at.x + label.width + slop <= host.width && at.y - slop >= 0 && at.y + label.height + slop <= host.height
            if (roomy || host.isClickable || host.isLongClickable || touchListener(host) != null) break
            host = host.parent as? ViewGroup
        }
    }

    /** Puts [Tap] on [label] once, keeping the touch listener it had. */
    private fun listen(label: TextView) {
        val current = touchListener(label)
        if (current is Tap) return
        label.setOnTouchListener(Tap(current))
    }

    private val listenerInfo by lazy { runCatching { View::class.java.getDeclaredField("mListenerInfo").apply { isAccessible = true } }.getOrNull() }
    private var onTouch: java.lang.reflect.Field? = null

    /** The view's own touch listener (View.mListenerInfo.mOnTouchListener; hidden, open to the mod). */
    private fun touchListener(view: View): View.OnTouchListener? = runCatching {
        val info = listenerInfo?.get(view) ?: return null
        val field = onTouch ?: info.javaClass.getDeclaredField("mOnTouchListener").apply { isAccessible = true }.also { onTouch = it }
        field.get(info) as? View.OnTouchListener
    }.getOrNull()

    /** The mark at ([x], [y]) in [label], or near it. */
    private fun hit(label: TextView, x: Float, y: Float): Ours? {
        val text = label.text as? Spanned ?: return null
        val layout = label.layout ?: return null
        val slop = SLOP_DP * label.resources.displayMetrics.density
        var best: Ours? = null
        var bestDistance = Float.MAX_VALUE
        for (span in text.getSpans(0, text.length, Ours::class.java)) {
            val start = text.getSpanStart(span)
            val end = text.getSpanEnd(span)
            val line = layout.getLineForOffset(start)
            val left = layout.getPrimaryHorizontal(start)
            val right = if (layout.getLineForOffset(end) == line && end > start) layout.getPrimaryHorizontal(end).takeIf { it > left } ?: layout.getLineRight(line) else layout.getLineRight(line)
            val dx = label.totalPaddingLeft - label.scrollX
            val dy = label.totalPaddingTop - label.scrollY
            val from = left + dx - slop
            val to = right + dx + slop
            // One line: the whole view's height and a bit more; more lines: that line and a bit around it.
            val top = if (layout.lineCount == 1) -slop else layout.getLineTop(line) + dy - slop
            val bottom = if (layout.lineCount == 1) label.height + slop else layout.getLineBottom(line) + dy + slop
            if (x < from || x > to || y < top || y > bottom) continue
            val distance = kotlin.math.abs(x - (from + to) / 2)
            if (distance < bestDistance) {
                best = span
                bestDistance = distance
            }
        }
        return best
    }

    private fun open(label: TextView, mark: Ours) {
        val activity = ProfileBadge.activityOf(label.context) ?: return
        label.playSoundEffect(android.view.SoundEffectConstants.CLICK)
        when (mark) {
            is BadgeSpan -> ProfileBadge.openBadge(activity, mark.badge)
            is ScamSpan -> ProfileBadge.openScam(activity, mark.scam)
        }
    }

    /** The name in a view's text, without our marks (the zero-width space and spaces after it). */
    fun nameOf(text: String): String = text.substringBefore('\u200b').trim()

    /** [text] without our marks (and the spaces before them). */
    private fun without(text: CharSequence): CharSequence {
        if (text !is Spanned) return text
        val first = text.getSpans(0, text.length, Ours::class.java).minOfOrNull { text.getSpanStart(it) } ?: return text
        var end = first
        while (end > 0 && text[end - 1] == ' ') end--
        return text.subSequence(0, end)
    }
}
