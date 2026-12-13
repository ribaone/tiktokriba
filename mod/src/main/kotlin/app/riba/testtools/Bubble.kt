package app.riba.testtools

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.PopupMenu
import android.widget.TextView
import app.riba.core.Diary
import app.riba.testtools.page.ApisPage
import app.riba.testtools.page.BuilderPage
import app.riba.testtools.page.LogPage
import app.riba.testtools.page.RoutesPage
import app.riba.testtools.page.SavedPage
import app.riba.testtools.page.RealtimePage
import app.riba.ui.RibaScreen
import java.util.WeakHashMap
import kotlin.math.abs

/**
 * The floating button of the test tools, over every TikTok screen: it shows
 * how many requests the monitor holds, moves where it is dragged, and opens
 * the tools' menu. It lives in each activity's own window (a child of its
 * decor view), so it needs no overlay permission.
 */
@SuppressLint("ClickableViewAccessibility")
object Bubble {
    private const val TAG_KEY = 0x52494241 // "RIBA"
    private val shown = WeakHashMap<Activity, TextView>()
    private var unlisten: (() -> Unit)? = null

    fun attach(activity: Activity) {
        if (!TestPrefs.bubble) return detach(activity)
        val decor = activity.window?.decorView as? ViewGroup ?: return
        if (shown[activity]?.parent === decor) return update(shown[activity]!!)
        val view = make(activity, decor)
        decor.addView(view, FrameLayout.LayoutParams(dp(activity, 46), dp(activity, 46), Gravity.TOP or Gravity.START))
        // Placed once both it and the window have their sizes.
        view.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
            override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int) {
                if (v.width == 0 || decor.width == 0) return
                v.removeOnLayoutChangeListener(this)
                place(v, decor)
            }
        })
        shown[activity] = view
        if (unlisten == null) unlisten = NetLog.listen { shown.values.forEach(::update) }
    }

    fun detach(activity: Activity) {
        shown.remove(activity)?.let { (it.parent as? ViewGroup)?.removeView(it) }
    }

    /** After the setting changed: on or off everywhere. */
    fun refresh(activity: Activity) {
        if (TestPrefs.bubble) attach(activity) else shown.keys.toList().forEach(::detach)
    }

    private fun dp(activity: Activity, v: Int) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), activity.resources.displayMetrics).toInt()

    private fun update(view: TextView) {
        val count = NetLog.snapshot().size
        view.text = if (!TestPrefs.capture) "❚❚" else if (count > 999) "999+" else count.toString()
        (view.background as? GradientDrawable)?.setStroke(dp(view.context as Activity, 2), if (TestPrefs.capture) 0xFF25F4EE.toInt() else 0xFF8A8B91.toInt())
    }

    private fun make(activity: Activity, decor: ViewGroup) = TextView(activity).apply {
        tag = TAG_KEY
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        includeFontPadding = false
        elevation = dp(activity, 8).toFloat()
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(0xE6161823.toInt())
        }
        contentDescription = "Test tools"
        update(this)

        val slop = ViewConfiguration.get(activity).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var startX = 0f
        var startY = 0f
        var dragging = false
        setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY
                    startX = v.translationX; startY = v.translationY
                    dragging = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (!dragging && (abs(dx) > slop || abs(dy) > slop)) dragging = true
                    if (dragging) {
                        v.translationX = (startX + dx).coerceIn(0f, (decor.width - v.width).toFloat().coerceAtLeast(0f))
                        v.translationY = (startY + dy).coerceIn(0f, (decor.height - v.height).toFloat().coerceAtLeast(0f))
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (dragging) {
                        TestPrefs.bubbleX = v.translationX / (decor.width - v.width).coerceAtLeast(1)
                        TestPrefs.bubbleY = v.translationY / (decor.height - v.height).coerceAtLeast(1)
                    } else {
                        menu(activity, v)
                    }
                }
            }
            true
        }
    }

    private fun place(view: View, decor: ViewGroup) {
        view.translationX = TestPrefs.bubbleX * (decor.width - view.width).coerceAtLeast(0)
        view.translationY = TestPrefs.bubbleY * (decor.height - view.height).coerceAtLeast(0)
    }

    private fun menu(activity: Activity, anchor: View) {
        runCatching {
            PopupMenu(activity, anchor).apply {
                val count = NetLog.snapshot().size
                menu.add(0, 1, 0, "Монитор запросов ($count)")
                menu.add(0, 9, 1, "Реалтайм (${Realtime.snapshot().size})")
                menu.add(0, 2, 1, "Новый запрос")
                menu.add(0, 8, 1, "Сохранённые (${Saved.all().size})")
                menu.add(0, 3, 2, "API TikTok")
                menu.add(0, 7, 3, "Роутер TikTok")
                menu.add(0, 4, 3, if (TestPrefs.capture) "Пауза записи" else "Продолжить запись")
                menu.add(0, 5, 4, "Очистить монитор")
                menu.add(0, 6, 5, "Спрятать кнопку")
                setOnMenuItemClickListener {
                    when (it.itemId) {
                        1 -> RibaScreen.open(activity, LogPage())
                        2 -> RibaScreen.open(activity, BuilderPage(Draft(url = Apis.preferredHost() + "/")))
                        3 -> RibaScreen.open(activity, ApisPage())
                        7 -> RibaScreen.open(activity, RoutesPage())
                        8 -> RibaScreen.open(activity, SavedPage())
                        9 -> RibaScreen.open(activity, RealtimePage())
                        4 -> {
                            TestPrefs.capture = !TestPrefs.capture
                            shown.values.forEach(::update)
                        }
                        5 -> NetLog.clear()
                        6 -> {
                            TestPrefs.bubble = false
                            refresh(activity)
                        }
                    }
                    true
                }
            }.show()
        }.onFailure { Diary.e("testtools", "menu", it) }
    }
}
