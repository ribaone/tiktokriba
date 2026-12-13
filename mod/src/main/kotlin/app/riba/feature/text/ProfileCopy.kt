package app.riba.feature.text

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Reflect
import app.riba.feature.Feature
import app.riba.hook.Hooks
import app.riba.ui.Glyph
import app.riba.ui.Palette
import app.riba.ui.Sheet
import app.riba.ui.Strings
import java.lang.reflect.Field
import java.lang.reflect.Method

/**
 * A "⋯" button in the top bar of someone else's profile, with "copy name",
 * "copy bio" and "copy UID" (TikTok itself copies the @username when it is tapped).
 *
 * TikTok builds the profile's top bar from navbar components
 * (NavbarPlatformProtocol, real name), each holding its TuxIconView. The bell
 * (ProfileNavbarBellProtocol) is only there on other people's profiles; once it
 * is on screen, the button is added before the bell in the same row, which grows
 * to the left, so TikTok's icons stay put; it is dressed like them. The profile's User comes from the component's
 * IProfilePlatformVM, the one method of it that returns a User.
 */
object ProfileCopy : Feature {
    override val id = "profilecopy"

    private const val NAVBAR = "com.ss.android.ugc.profile.platform.standard.protocol.component.NavbarPlatformProtocol"
    private const val BASE = "com.ss.android.ugc.profile.platform.standard.protocol.ProfilePlatformProtocol"
    private const val BELL = "com.ss.android.ugc.profile.business.live.ProfileNavbarBellProtocol"
    private const val PROFILE_VM = "com.ss.android.ugc.aweme.standard.vm.IProfilePlatformVM"
    private const val USER = "com.ss.android.ugc.aweme.profile.model.User"
    private const val TUX_ICON = "com.bytedance.tux.icon.TuxIconView"
    private const val TAG = "riba_profile_more"
    private const val WATCHED = 0x52494243 // "RIBC": a row the button keeps coming back to

    private lateinit var iconField: Field
    private lateinit var vmField: Field
    private lateinit var userOf: Method

    /** The User a profile navbar [component] belongs to (for ProfileBadge). */
    /** The icon of a profile navbar component (its TuxIconView), or null. */
    fun iconOf(component: Any): View? = runCatching { iconField.get(component) as? View }.getOrNull()

    fun userOf(component: Any): Any? = runCatching { userOf.invoke(vmField.get(component)) }.getOrNull()

    /** Calls [then] with (component, bell icon) each time someone else's profile shows its bell. */
    val onProfile = mutableListOf<(Any, View) -> Unit>()

    override fun wants(env: Env) = env.isMainProcess

    override fun install(env: Env): Boolean {
        val navbar = env.findClass(NAVBAR)
        val base = env.findClass(BASE)
        val bell = env.findClass(BELL)
        val vm = env.findClass(PROFILE_VM)
        val user = env.findClass(USER)
        if (navbar == null || base == null || bell == null || vm == null || user == null) {
            Diary.w(id, "no profile navbar in this TikTok")
            return false
        }
        iconField = navbar.declaredFields.firstOrNull { it.type.name == TUX_ICON }?.apply { isAccessible = true } ?: return false
        vmField = base.declaredFields.firstOrNull { it.type == vm }?.apply { isAccessible = true } ?: return false
        userOf = vm.declaredMethods.singleOrNull { it.returnType == user && it.parameterTypes.isEmpty() } ?: return false
        val onResume = runCatching { bell.getDeclaredMethod("onResume") }.getOrNull() ?: return false
        return Hooks.after(onResume) { call ->
            val component = call.thisObject ?: return@after
            val icon = iconField.get(component) as? View ?: return@after Diary.w(id, "bell has no icon yet")
            icon.post { runCatching { addButton(component, icon) }.onFailure { Diary.e(id, "could not add the button", it) } }
            onProfile.forEach { listener -> icon.post { runCatching { listener(component, icon) }.onFailure { Diary.e(id, "profile listener failed", it) } } }
        } != null
    }

    private fun addButton(component: Any, bellIcon: View) {
        val row = bellIcon.parent as? LinearLayout ?: return Diary.w(id, "bell is in ${bellIcon.parent?.javaClass?.name}")
        if (row.getTag(WATCHED) != null) return
        row.setTag(WATCHED, true)
        val context = activityOf(row.context) ?: return Diary.w(id, "no activity for ${row.context.javaClass.name}")
        val button = ImageView(context).apply {
            tag = TAG
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = Strings.of(context.resources).more
            setOnClickListener { open(component, it) }
        }
        // TikTok rebuilds this row whenever the profile's data changes, dropping
        // anything it did not put there; the button goes back after its icons,
        // dressed like them (colour, background) as they are now.
        fun place() {
            if (button.parent === row) return
            (button.parent as? android.view.ViewGroup)?.removeView(button)
            val model = (0 until row.childCount).map(row::getChildAt)
                .lastOrNull { it.visibility == View.VISIBLE && it.javaClass.name == TUX_ICON } ?: return
            button.setImageDrawable(Glyph.more(inkOf(model) ?: Palette.of(context).text))
            button.background = model.background?.constantState?.newDrawable()?.mutate()
            button.setPadding(model.paddingLeft, model.paddingTop, model.paddingRight, model.paddingBottom)
            val params = (model.layoutParams as? LinearLayout.LayoutParams)?.let { LinearLayout.LayoutParams(it) }
                ?: LinearLayout.LayoutParams(model.width, model.height)
            // Last in the row: TikTok's nav bar finds its icons by position, so
            // nothing may go before them (anything there crashes it). arrange() then
            // shows the button first, on the left.
            row.addView(button, params)
        }
        // On screen the button goes before TikTok's icons: they move right by its width
        // and it moves left by theirs, so the bell and share sit exactly where they
        // always do (the row is anchored on the right). Only drawing and touch move.
        fun arrange() {
            val icons = (0 until row.childCount).map(row::getChildAt)
                .filter { it !== button && it.visibility == View.VISIBLE && it.javaClass.name == TUX_ICON }
            if (button.parent !== row) {
                icons.forEach { it.translationX = 0f }
                return
            }
            fun span(v: View) = v.width + ((v.layoutParams as? LinearLayout.LayoutParams)?.let { it.leftMargin + it.rightMargin } ?: 0)
            val shift = span(button).toFloat()
            icons.forEach { it.translationX = shift }
            button.translationX = -icons.sumOf(::span).toFloat()
        }
        row.viewTreeObserver.addOnGlobalLayoutListener {
            if (button.parent !== row) row.post(::place)
            arrange()
        }
        place()
    }

    /**
     * The colour TikTok drew [icon] in: the most opaque pixel of the icon drawn
     * once into a bitmap. Follows TikTok's theme exactly, light or dark.
     */
    private fun inkOf(icon: View): Int? {
        if (icon.width <= 0 || icon.height <= 0) return null
        val bitmap = android.graphics.Bitmap.createBitmap(icon.width, icon.height, android.graphics.Bitmap.Config.ARGB_8888)
        icon.draw(android.graphics.Canvas(bitmap))
        var best = 0
        var bestAlpha = 0
        for (y in 0 until bitmap.height step 2) for (x in 0 until bitmap.width step 2) {
            val c = bitmap.getPixel(x, y)
            val a = c ushr 24
            if (a > bestAlpha) { bestAlpha = a; best = c }
        }
        bitmap.recycle()
        return if (bestAlpha > 128) best or (0xFF shl 24) else null
    }

    private fun open(component: Any, anchor: View) {
        val activity = activityOf(anchor.context) ?: return
        val user = runCatching { userOf.invoke(vmField.get(component)) }.getOrNull()
        if (user == null) {
            Diary.w(id, "no user on this profile")
            return
        }
        val s = Strings.of(activity.resources)
        val name = (Reflect.call(user, "getNickname") as? String)?.takeIf { it.isNotBlank() }
        val handle = (Reflect.call(user, "getUniqueId") as? String)?.takeIf { it.isNotBlank() }
        val bio = (Reflect.call(user, "getSignature") as? String)?.takeIf { it.isNotBlank() }
        val uid = (Reflect.call(user, "getUid") as? String)?.takeIf { it.isNotBlank() && it != "0" }
        val avatar = runCatching {
            val model = Reflect.call(user, "getAvatarThumb") ?: Reflect.call(user, "getAvatarMedium")
            (Reflect.call(model!!, "getUrlList") as? List<*>)?.firstOrNull() as? String
        }.getOrNull()
        val groups = listOf(
            Sheet.Group(null, listOf(Sheet.Option(s.profileInfo, s.profileInfoHint, { c -> Glyph.info(c) }) { ProfileInfoSheet.show(activity, user) })),
            Sheet.Group(s.copyTitle, listOfNotNull(
                name?.let { Sheet.Option(s.copyName, it, { c -> Glyph.text(c) }) { copy(activity, it, s.copied) } },
                handle?.let { Sheet.Option(s.copyHandle, "@$it", { c -> Glyph.person(c) }) { copy(activity, "@$it", s.copied) } },
                bio?.let { Sheet.Option(s.copyBio, it.lineSequence().first().take(60), { c -> Glyph.note(c) }) { copy(activity, it, s.copied) } },
                uid?.let { Sheet.Option(s.copyUid, it, { c -> Glyph.document(c) }) { copy(activity, it, s.copied) } },
            )),
            Sheet.Group("TikTok Riba", uid?.let { app.riba.feature.server.ServerActions.options(activity, it) }.orEmpty()),
        )
        Sheet.show(activity, null, groups, null, emptyList()) { kit -> header(kit, name, handle, avatar) }
    }

    /** The person at the top of the menu: avatar, name, @username. */
    private fun header(kit: app.riba.ui.Kit, name: String?, handle: String?, avatar: String?): View {
        val p = kit.palette
        val picture = android.widget.ImageView(kit.context).apply {
            scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
            background = kit.rounded(p.divider, 28)
            clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: android.graphics.Outline) = outline.setOval(0, 0, view.width, view.height)
            }
        }
        avatar?.let { url -> app.riba.feature.server.ProfileBadge.Icons.load(url) { bitmap -> bitmap?.let(picture::setImageBitmap) } }
        return LinearLayout(kit.context).apply {
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(kit.dp(20), kit.dp(2), kit.dp(20), kit.dp(14))
            addView(picture, LinearLayout.LayoutParams(kit.dp(48), kit.dp(48)).apply { marginEnd = kit.dp(12) })
            addView(kit.vertical(kit.text(name ?: handle.orEmpty(), app.riba.ui.Tux.Font.TITLE).apply {
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }).apply {
                if (handle != null) addView(kit.text("@$handle", app.riba.ui.Tux.Font.CAPTION, p.textSecondary).apply {
                    maxLines = 1
                    setPadding(0, kit.dp(2), 0, 0)
                })
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    private fun copy(context: Context, text: String, done: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("TikTok", text))
        if (android.os.Build.VERSION.SDK_INT < 33) Toast.makeText(context, done, Toast.LENGTH_SHORT).show()
    }

    private fun activityOf(context: Context?): Activity? {
        var c = context
        while (c != null) {
            if (c is Activity) return c
            c = (c as? ContextWrapper)?.baseContext
        }
        return null
    }
}
