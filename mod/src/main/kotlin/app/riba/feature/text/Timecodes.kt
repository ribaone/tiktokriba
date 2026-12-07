package app.riba.feature.text

import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Prefs
import app.riba.core.Reflect
import app.riba.feature.Feature
import app.riba.hook.Hooks
import java.lang.reflect.Method

/**
 * Times in comments ("1:23", "12:05", "1:02:03") become links that take the
 * video to that moment.
 *
 * Comment rows are TikTok's BaseCommentCell (real name); after a row is bound
 * (onBindItemView), the text view showing the comment's own text (the one whose
 * text holds Comment.getText()) gets a link on each time in it. A tap asks the
 * feed's player that is playing now (anchor "player.current": a static method
 * of the player manager) to seek, in percent of the video, as TikTok's own seek
 * bar does.
 */
object Timecodes : Feature {
    override val id = "timecodes"

    private const val CELL = "com.ss.android.ugc.aweme.commentv2.commentlist.powercell.BaseCommentCell"
    /** Comment rows that bind themselves without calling BaseCommentCell's bind. */
    private val CELLS = listOf(
        CELL,
        "com.ss.android.ugc.aweme.commentv2.commentlist.powercell.CommentItemCell",
    )
    private const val COMMENT = "com.ss.android.ugc.aweme.comment.model.Comment"

    /** h:mm:ss or m:ss, not part of a longer run of digits and colons. */
    private val TIME = Regex("""(?<![\d:])(?:(\d{1,2}):)?(\d{1,2}):([0-5]\d)(?![\d:])""")

    private var current: Method? = null

    private class Seek(val millis: Long) : ClickableSpan() {
        override fun onClick(widget: View) = seek(millis)
        override fun updateDrawState(ds: TextPaint) {
            ds.color = ds.linkColor
            ds.isUnderlineText = false
        }
    }

    override fun wants(env: Env) = env.isMainProcess

    override fun install(env: Env): Boolean {
        val anchor = env.target.anchor("player.current")
        val cell = env.findClass(CELL)
        val comment = env.findClass(COMMENT)
        if (anchor == null || cell == null || comment == null) {
            Diary.w(id, "no player anchor or comment cell")
            return false
        }
        val (cls, name) = anchor.split('#', limit = 2)
        current = env.findClass(cls)?.getDeclaredMethod(name)?.apply { isAccessible = true } ?: return false
        val binds = CELLS.mapNotNull(env::findClass).mapNotNull { c -> c.declaredMethods.firstOrNull { it.name == "onBindItemView" && it.parameterTypes.size == 1 } }
        return binds.count { bind -> Hooks.after(bind) { call ->
            if (!Prefs.timecodes) return@after
            val item = call.args[0] ?: return@after
            val text = commentText(item, comment) ?: return@after
            if (!TIME.containsMatchIn(text)) return@after
            if (app.riba.BuildConfig.DEV) Diary.i(id, "bound ${call.thisObject?.javaClass?.simpleName} with a time: ${text.take(40)}")
            val row = Reflect.field(call.thisObject!!, "itemView")?.get(call.thisObject) as? View ?: return@after
            row.post { runCatching { link(row, text) }.onFailure { Diary.e(id, "could not link times", it) } }
        } != null } > 0
    }

    private fun commentText(item: Any, comment: Class<*>): String? {
        val c = if (comment.isInstance(item)) item else Reflect.fieldOfType(item, comment)?.get(item) ?: return null
        return (Reflect.call(c, "getText") as? String)?.takeIf { it.isNotBlank() }
    }

    /**
     * Puts a link on each time in the text view of [row] that shows [comment].
     * TikTok may show a long comment cut short ("… more"), so the view is found by
     * the comment's beginning and the times are looked for in what it shows.
     * The text is set again afterwards: a span added quietly is neither drawn nor
     * clickable until the view takes its text anew.
     */
    private fun link(row: View, comment: String) {
        val head = comment.take(20)
        val view = find(row) { it is TextView && it.text?.toString()?.contains(head) == true } as? TextView
            ?: return Diary.w(id, "no text view shows the comment")
        val shown = view.text ?: return
        if (shown is android.text.Spanned && shown.getSpans(0, shown.length, Seek::class.java).isNotEmpty()) return
        if (app.riba.BuildConfig.DEV) Diary.i(id, "view ${view.javaClass.name}, movement ${view.movementMethod?.javaClass?.name}, text ${shown.javaClass.name}, clickable ${view.isClickable}")
        val spannable = SpannableString(shown)
        val plain = shown.toString()
        val from = plain.indexOf(head).coerceAtLeast(0)
        var added = 0
        for (m in TIME.findAll(plain, from)) {
            val h = m.groupValues[1].toLongOrNull() ?: 0
            val min = m.groupValues[2].toLong()
            val sec = m.groupValues[3].toLong()
            val millis = ((h * 60 + min) * 60 + sec) * 1000
            spannable.setSpan(Seek(millis), m.range.first, m.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            added++
        }
        if (added == 0) return
        val movement = view.movementMethod
        view.text = spannable
        // TikTok's own movement method (a LinkMovementMethod) also handles plain links.
        view.movementMethod = movement ?: LinkMovementMethod.getInstance()
        Diary.i(id, "$added time(s) linked")
    }

    private fun seek(millis: Long) {
        Diary.i(id, "tap at ${millis / 1000} s")
        val player = runCatching { current?.invoke(null) }.getOrNull() ?: return Diary.w(id, "no player playing")
        val duration = (Reflect.call(player, "getDuration") as? Number)?.toLong()?.takeIf { it > 0 }
            ?: return Diary.w(id, "the player has no duration")
        if (millis > duration) return Diary.w(id, "${millis / 1000} s is past the end (${duration / 1000} s)")
        val percent = (millis * 100f / duration).coerceIn(0f, 100f)
        runCatching { player.javaClass.getMethod("seek", java.lang.Float.TYPE).invoke(player, percent) }
            .onFailure { Diary.e(id, "seek failed", it) }
    }

    private fun find(view: View, match: (View) -> Boolean): View? {
        if (match(view)) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) find(view.getChildAt(i), match)?.let { return it }
        return null
    }
}
