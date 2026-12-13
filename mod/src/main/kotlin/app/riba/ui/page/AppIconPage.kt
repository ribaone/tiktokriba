package app.riba.ui.page

import android.graphics.Outline
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.LinearLayout
import app.riba.feature.ui.AppIcon
import app.riba.ui.Page
import app.riba.ui.RibaScreen
import app.riba.ui.Strings
import app.riba.ui.Tux

/** The app's icon: the ones this build has, as the launcher draws them (round), the current one outlined. */
class AppIconPage : Page() {
    override fun title(strings: Strings) = strings.appIcon

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        val activity = screen.activity
        val root = kit.vertical()
        val icons = AppIcon.icons()
        if (icons.isEmpty()) {
            root.addView(kit.note(s.appIconNone))
            return root
        }
        val current = AppIcon.current(activity)
        var line: LinearLayout? = null
        for ((i, entry) in icons.entries.withIndex()) {
            val (name, id) = entry
            if (i % 3 == 0) {
                line = LinearLayout(activity).apply { setPadding(kit.dp(12), kit.dp(12), kit.dp(12), 0) }
                root.addView(line)
            }
            val on = name == current
            line!!.addView(kit.vertical().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, kit.dp(12), 0, kit.dp(10))
                background = kit.ripple(
                    if (on) kit.rounded(p.card, 14).apply { setStroke(kit.dp(2), p.accent) } else kit.rounded(p.card, 14),
                    kit.rounded(0xFFFFFFFF.toInt(), 14),
                )
                isClickable = true
                setOnClickListener {
                    if (on) return@setOnClickListener
                    if (AppIcon.set(activity, name)) screen.refresh()
                }
                addView(ImageView(activity).apply {
                    runCatching { setImageDrawable(activity.packageManager.getDrawable(activity.packageName, id, null) ?: activity.getDrawable(id)) }
                    clipToOutline = true
                    outlineProvider = object : ViewOutlineProvider() {
                        override fun getOutline(view: View, outline: Outline) = outline.setOval(0, 0, view.width, view.height)
                    }
                }, LinearLayout.LayoutParams(kit.dp(60), kit.dp(60)))
                addView(kit.text(s.iconName(name), Tux.Font.CAPTION_SEMIBOLD, if (on) p.text else p.textSecondary).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, kit.dp(8), 0, 0)
                })
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = kit.dp(4)
                marginEnd = kit.dp(4)
            })
        }
        // Fill the last line so the tiles keep their width.
        while ((line?.childCount ?: 3) % 3 != 0) line?.addView(View(activity), LinearLayout.LayoutParams(0, 1, 1f))
        root.addView(kit.note(s.appIconNote))
        return root
    }
}
