package app.riba.feature.theme

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Resources
import android.content.res.TypedArray
import android.content.res.loader.ResourcesLoader
import android.content.res.loader.ResourcesProvider
import android.graphics.Color
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.TypedValue
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Prefs
import app.riba.feature.Feature
import app.riba.hook.Hooks
import java.io.File

/**
 * Themes: TikTok drawn in other colours, all of them, not only its red.
 *
 * TikTok colours its screens through theme attributes. At start the engine
 * works out a new colour for every one of them ([Recolor]), for TikTok's light
 * theme and for its dark one, and writes them as two styles into a small
 * resource table ([Arsc]) that Android loads next to TikTok's resources
 * (Android 11+). Whenever TikTok applies a theme of its own, the matching style
 * goes on top of it, so everything that takes its colour from the theme (XML
 * layouts, styles, TUX components, code that asks the theme) gets the new one,
 * with nothing to do per frame. TikTok's plain colour resources are replaced in
 * the same table, and colours its code sets directly are changed where they are
 * set, as the old accent did.
 *
 * With the TikTok theme and no colour changed, nothing is hooked. A change
 * applies after a restart.
 */
object ThemeEngine : Feature {
    override val id = "theme"

    const val TIKTOK = "tiktok"
    const val MATERIAL = "material3"

    /** Material's own baseline colour, when no colour is chosen and the wallpaper is not used. */
    const val DEFAULT_SEED = 0x6750A4

    /** TikTok's own colours, for the settings' previews. */
    const val TIKTOK_RED = 0xFE2C55
    const val TIKTOK_CYAN = 0x25F4EE

    private var lightStyle = 0
    private var darkStyle = 0
    private var nameAttr = 0
    private var loader: Any? = null

    /** The running theme's colour changes, or null when TikTok keeps its own. */
    @Volatile
    internal var recolor: Recolor? = null
        private set

    /**
     * [color] as it is, whatever the theme: for colours with a meaning of their own
     * that the mod draws (a SCAM warning stays red). Every colour set from code
     * passes through the theme, ours too; this one is let through unchanged.
     */
    fun fixed(color: Int): Int = recolor?.keep(color) ?: color

    /** The Material scheme in use (light, dark), for the mod's own screens and components. */
    @Volatile
    internal var schemes: Pair<Scheme, Scheme>? = null
        private set

    override fun wants(env: Env) = env.isMainProcess

    /** The theme settings TikTok was started with: when they differ, a restart applies them. */
    @Volatile
    internal var startedWith: String? = null
        private set

    internal fun stateKey() = "${Prefs.theme}|${Prefs.themeColors(Prefs.theme)}|${Prefs.m3Wallpaper}|${Prefs.m3Style}|${Prefs.m3Black}|${Prefs.m3Font}|${Prefs.m3Floating}"

    /** Text on [accent], when a Material theme is on; null means white (on TikTok's red). */
    internal fun onAccent(dark: Boolean): Int? = schemes?.let { fixed(if (dark) it.second.onPrimary else it.first.onPrimary) }

    /** The accent the mod's own screens use: the theme's, or TikTok's red. */
    internal fun accent(dark: Boolean): Int? = schemes?.let { if (dark) it.second.primary else it.first.primary }
        ?: Prefs.themeColors(TIKTOK)["accent"]?.takeIf { Prefs.theme == TIKTOK }?.let { it or (0xFF shl 24) }

    /** The theme's third colour, when a Material theme is on. */
    internal fun tertiary(dark: Boolean): Int? = schemes?.let { if (dark) it.second.tertiary else it.first.tertiary }

    override fun install(env: Env): Boolean {
        startedWith = stateKey()
        wallpaperPalettes(env.base)
        val colors = TikTokColors.load(env.base)
        val recolor = build(env.base, colors?.tokenOf ?: emptyMap()) ?: return true
        this.recolor = recolor
        var hooked = valueHooks(recolor)
        if (schemes != null && runCatching { InkOnFill.install(env) }.getOrDefault(false)) hooked++
        if (colors == null || Build.VERSION.SDK_INT < 30) {
            Diary.w(id, "colours from code only: ${if (colors == null) "no theme data" else "Android 11+ needed for theme colours"}")
            return hooked > 0
        }
        val ok = runCatching { overlay(env, colors, recolor) }.onFailure { Diary.e(id, "could not add the theme colours", it) }.getOrDefault(false)
        if (ok) hooked++
        colors.compose?.let { (builder, palette) ->
            runCatching { if (composePalettes(env, builder, palette, colors.composeTokens, recolor)) hooked++ }.onFailure { Diary.w(id, "no Compose palettes", it) }
            if (schemes != null) runCatching { if (composeButtons(env, colors.composeButtons)) hooked++ }.onFailure { Diary.w(id, "no Compose buttons", it) }
        }
        Diary.i(id, "${Prefs.theme}: theme overlay ${if (ok) "on" else "off"}, $hooked hooks")
        return hooked > 0
    }

    /** The changes the chosen theme makes, or null for TikTok as it is. */
    internal fun build(
        context: Context,
        tokens: Map<Int, String> = emptyMap(),
        theme: String = Prefs.theme,
        user: Map<String, Int> = Prefs.themeColors(theme),
        keep: Boolean = true,
    ): Recolor? {
        if (theme == MATERIAL) {
            val (light, dark) = materialSchemes(context, user)
            if (keep) schemes = light to dark
            return Recolor(
                accent = Recolor.familyOn(light.primaryPalette, 50.0),
                accent2 = Recolor.familyOn(light.tertiaryPalette, 65.0),
                neutral = light.neutral,
                light = light,
                dark = dark,
                tokens = tokens,
            )
        }
        val accent = user["accent"]
        val accent2 = user["accent2"]
        val tint = user["tint"]
        if (accent == null && accent2 == null && tint == null) return null
        return Recolor(
            accent = accent?.let(Recolor::familyOf),
            accent2 = accent2?.let(Recolor::familyOf),
            neutral = tint?.let { TonalPalette.of(it or (0xFF shl 24)).let { p -> TonalPalette(p.hue, minOf(p.chroma, 16.0)) } },
            light = null,
            dark = null,
            tokens = emptyMap(),
        )
    }

    /** Material 3 light and dark schemes from the user's choices. */
    internal fun materialSchemes(context: Context, user: Map<String, Int>): Pair<Scheme, Scheme> {
        val style = runCatching { Scheme.Style.valueOf(Prefs.m3Style.uppercase()) }.getOrDefault(Scheme.Style.TONAL)
        val base = (if (Prefs.m3Wallpaper) wallpaperPalettes(context) else null)
            ?: Scheme.palettes((user["seed"] ?: DEFAULT_SEED) or (0xFF shl 24), style)
        fun key(role: String, i: Int) = user[role]?.let { TonalPalette.of(it or (0xFF shl 24)) } ?: base[i]
        val p = key("primary", 0)
        val s = key("secondary", 1)
        val t = key("tertiary", 2)
        val n = user["neutral"]?.let { TonalPalette.of(it or (0xFF shl 24)).let { pal -> TonalPalette(pal.hue, minOf(pal.chroma, 12.0)) } } ?: base[3]
        val nv = user["neutral"]?.let { TonalPalette(n.hue, n.chroma * 1.6) } ?: base[4]
        val black = Prefs.m3Black
        return Scheme(false, p, s, t, n, nv, black) to Scheme(true, p, s, t, n, nv, black)
    }

    /** The wallpaper's palettes as Android 12+ made them (accent 1-3, neutral 1-2), or null. */
    internal fun wallpaperPalettes(context: Context): List<TonalPalette>? {
        if (Build.VERSION.SDK_INT < 31) return null
        wallpaper?.let { return it }
        return runCatching {
            val r = context.resources
            listOf(
                android.R.color.system_accent1_500, android.R.color.system_accent2_500, android.R.color.system_accent3_500,
                android.R.color.system_neutral1_500, android.R.color.system_neutral2_500,
            ).map { TonalPalette.of(r.getColor(it, null)) }
        }.getOrNull()?.also { wallpaper = it }
    }

    /** The wallpaper's palettes, read at start before any colour is changed on its way out of Resources. */
    @Volatile
    private var wallpaper: List<TonalPalette>? = null

    /** What a theme looks like, for previews: [theme] with [user]'s colours, light or [dark]. */
    class Look(
        val page: Int, val card: Int, val text: Int, val text2: Int,
        val accent: Int, val onAccent: Int, val accent2: Int,
        val nav: Int, val navIndicator: Int, val material: Boolean,
    )

    internal fun look(context: Context, theme: String, user: Map<String, Int>, dark: Boolean): Look {
        if (theme == MATERIAL) {
            val (l, d) = materialSchemes(context, user)
            val s = if (dark) d else l
            return Look(s.container, s.surfaceBright, s.onSurface, s.onSurfaceVariant, s.primary, s.onPrimary, s.tertiary, s.container, s.secondaryContainer, true)
        }
        val r = build(context, theme = theme, user = user, keep = false)
        fun c(v: Long) = (r?.plain(v.toInt()) ?: v.toInt())
        return if (dark) Look(c(0xFF000000), c(0xFF1E1E1E), c(0xFFF6F6F6), c(0xE0FFFFFF), c(0xFFFE2C55), c(0xFFFFFFFF), c(0xFF20D5EC), c(0xFF000000), c(0xFF000000), false)
        else Look(c(0xFFF5F5F5), c(0xFFFFFFFF), c(0xFF000000), c(0xA6000000), c(0xFFFE2C55), c(0xFFFFFFFF), c(0xFF00BAD0), c(0xFFFFFFFF), c(0xFFFFFFFF), false)
    }

    /** Builds the overlay table, has Android load it, and puts its styles on TikTok's themes. */
    private fun overlay(env: Env, colors: TikTokColors, recolor: Recolor): Boolean {
        if (Build.VERSION.SDK_INT < 30) return false
        val r = recolor
        val arsc = Arsc(0x7f, colors.packageName, colors.typeNames)
        val light = HashMap<Int, Int>()
        val dark = HashMap<Int, Int>()
        for (a in colors.attrs) {
            a.light?.let { c -> r.themed(a.id, c, false).let { if (it != c) light[a.id] = it } }
            a.dark?.let { c -> r.themed(a.id, c, true).let { if (it != c) dark[a.id] = it } }
        }
        lightStyle = colors.freeStyle
        darkStyle = colors.freeStyle + 1
        nameAttr = colors.nameAttr
        arsc.style(lightStyle, "riba_theme_light", light)
        arsc.style(darkStyle, "riba_theme_dark", dark)
        var changed = 0
        for (c in colors.colors) {
            val def = c.light?.let { v -> r.plain(v).takeIf { it != v } }
            val night = c.dark?.let { v -> r.plain(v).takeIf { it != v } }
            if (def != null || night != null) changed++
            if (def != null) arsc.color(c.id, Arsc.Config.DEFAULT, def)
            if (c.dark != null && (def != null || night != null)) arsc.color(c.id, Arsc.Config.NIGHT, night ?: c.dark)
        }
        val bytes = arsc.bytes()
        val dir = File(env.base.cacheDir, "riba").apply { mkdirs() }
        dir.listFiles { f -> f.name.startsWith("theme-") }?.forEach { it.delete() }
        val file = File(dir, "theme-${bytes.contentHashCode().toUInt().toString(16)}.arsc")
        file.writeBytes(bytes)
        val provider = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { ResourcesProvider.loadFromTable(it, null) }
        val loader = ResourcesLoader().apply { addProvider(provider) }
        this.loader = loader
        env.base.resources.addLoaders(loader)
        withLoader[env.base.resources] = true
        Diary.i(id, "overlay: ${light.size} light and ${dark.size} dark theme colours, $changed colours, ${bytes.size} bytes")

        val apply = Resources.Theme::class.java.getMethod("applyStyle", Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType)
        val outer = Hooks.after(apply) { call ->
            val style = call.args[0] as Int
            if (style == lightStyle || style == darkStyle) return@after
            onTheme(call.thisObject as Resources.Theme)
        } != null
        // Theme.applyStyle is short enough that compiled code may carry its body inline and
        // never call it; it always calls on into ResourcesImpl.ThemeImpl, so the style goes on there too.
        val inner = runCatching {
            val impl = Class.forName("android.content.res.ResourcesImpl\$ThemeImpl")
            val implApply = impl.getDeclaredMethod("applyStyle", Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType).apply { isAccessible = true }
            val implResolve = impl.getDeclaredMethod("resolveAttribute", Int::class.javaPrimitiveType, TypedValue::class.java, Boolean::class.javaPrimitiveType).apply { isAccessible = true }
            Hooks.after(implApply) { call ->
                val style = call.args[0] as Int
                if (style == lightStyle || style == darkStyle) return@after
                val t = call.thisObject ?: return@after
                val name = synchronized(implValue) {
                    if (implResolve.invoke(t, nameAttr, implValue, true) != true || implValue.type != TypedValue.TYPE_STRING) return@after
                    implValue.string?.toString() ?: return@after
                }
                val ours = when {
                    name.endsWith("Dark") -> darkStyle
                    name.endsWith("Light") -> lightStyle
                    else -> return@after
                }
                runCatching { implApply.invoke(t, ours, true) }.onFailure { Diary.w(id, "could not theme $name inside", it) }
            } != null
        }.onFailure { Diary.w(id, "no ThemeImpl to hook", it) }.getOrDefault(false)
        return outer || inner
    }

    private val implValue = TypedValue()

    /**
     * TUX's Compose screens (TikTok's settings among them) take their colours from
     * palettes of Compose colours built in code, light and dark, not from the theme.
     * Each palette is recoloured as it is built: a palette mostly of light greys is a
     * light one. A Compose colour is a long with the ARGB colour in its upper half
     * (sRGB; other colour spaces are left alone). Fields whose token the patcher
     * named get that token's Material role, as on View screens (the primary
     * button is the scheme's primary with on-primary text, not a shade of it);
     * the rest move by colour family.
     */
    private fun composePalettes(env: Env, builderName: String, paletteName: String, names: Map<String, String>, recolor: Recolor): Boolean {
        val builder = env.findClass(builderName) ?: return false
        val palette = env.findClass(paletteName) ?: return false
        val fields = palette.declaredFields.filter { it.type == Long::class.javaPrimitiveType && !java.lang.reflect.Modifier.isStatic(it.modifiers) }
            .onEach { it.isAccessible = true }
        if (fields.isEmpty()) return false
        val tokenOf = fields.associateWith { names[it.name] }
        var hooked = 0
        for (m in builder.declaredMethods) {
            if (m.returnType != palette || m.parameterTypes.isNotEmpty() || !java.lang.reflect.Modifier.isStatic(m.modifiers)) continue
            if (Hooks.after(m) { call ->
                    val p = call.result ?: return@after
                    val argb = fields.mapNotNull { f ->
                        val v = f.getLong(p)
                        if (v and 0x3FL != 0L) null else (v ushr 32).toInt() to f
                    }
                    val greys = argb.map { it.first }.filter { it ushr 24 == 0xFF && Tones.lch(it).c < 3 }
                    val dark = greys.count { Tones.tone(it) > 50 } * 2 < greys.size
                    var changed = 0
                    for ((c, f) in argb) {
                        val n = tokenOf[f]?.let { recolor.themedToken(it, c, dark) } ?: recolor.themedValue(c, dark)
                        if (n != c) {
                            f.setLong(p, (n.toLong() and 0xFFFFFFFFL) shl 32)
                            changed++
                        }
                    }
                } != null) hooked++
        }
        Diary.i(id, "Compose palettes: $hooked builders, ${tokenOf.values.count { it != null }} of ${fields.size} colours named")
        return hooked > 0
    }

    /**
     * TUX's Compose buttons write their label in the palette's constant white
     * (UIImageOverlayWhite) on whatever fill they have. On a Material primary that
     * is light (dark mode, tone 80) white is barely seen; Material puts on-primary
     * there. After the button's colours are made (an object of colour longs), a
     * white among them becomes on-primary when another of them is the primary of
     * one of the schemes. Other fills keep TikTok's label.
     */
    private fun composeButtons(env: Env, methods: List<Pair<String, String>>): Boolean {
        var hooked = 0
        for ((cls, name) in methods) {
            val c = env.findClass(cls) ?: continue
            for (m in c.declaredMethods) {
                if (m.name != name || m.parameterTypes.size != 7) continue
                if (Hooks.after(m) { call -> call.result?.let(::labelOnPrimary) } != null) hooked++
            }
        }
        Diary.i(id, "Compose buttons: $hooked of ${methods.size}")
        return hooked > 0
    }

    private fun labelOnPrimary(colors: Any) {
        val (light, dark) = schemes ?: return
        val fields = colors.javaClass.declaredFields.filter { it.type == Long::class.javaPrimitiveType && !java.lang.reflect.Modifier.isStatic(it.modifiers) }
        fun argb(v: Long): Int? = if (v and 0x3FL != 0L) null else (v ushr 32).toInt()
        val values = fields.map { it.isAccessible = true; argb(it.getLong(colors)) }
        val scheme = listOf(dark, light).firstOrNull { s -> s.primary in values } ?: return
        if (scheme.onPrimary == Color.WHITE) return
        val ink = (scheme.onPrimary.toLong() and 0xFFFFFFFFL) shl 32
        fields.forEachIndexed { i, f -> if (values[i] == Color.WHITE) f.setLong(colors, ink) }
    }

    /** The Material scheme for [context]: dark by TikTok's theme, or else by the system's night mode; null without a Material theme. */
    internal fun schemeFor(context: Context): Scheme? {
        val (light, dark) = schemes ?: return null
        val night = isDark(context)
            ?: ((context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES)
        return if (night) dark else light
    }

    private val value = TypedValue()

    /** Whether [context]'s theme is one of TikTok's dark ones (by the theme's name), or null when it does not say. */
    internal fun isDark(context: Context): Boolean? {
        if (nameAttr == 0) return null
        val name = synchronized(value) {
            if (!context.theme.resolveAttribute(nameAttr, value, true) || value.type != TypedValue.TYPE_STRING) return null
            value.string?.toString() ?: return null
        }
        return when {
            name.endsWith("Dark") -> true
            name.endsWith("Light") -> false
            else -> null
        }
    }

    /** The Resources that already have the overlay (Android does not say which). */
    private val withLoader: MutableMap<Resources, Boolean> = java.util.Collections.synchronizedMap(java.util.WeakHashMap())

    /** After TikTok applied a style to [theme]: ours on top, light or dark after the theme's name. */
    private fun onTheme(theme: Resources.Theme) {
        val name = synchronized(value) {
            if (!theme.resolveAttribute(nameAttr, value, true) || value.type != TypedValue.TYPE_STRING) return
            value.string?.toString() ?: return
        }
        val style = when {
            name.endsWith("Dark") -> darkStyle
            name.endsWith("Light") -> lightStyle
            else -> return
        }
        val loader = loader as? ResourcesLoader ?: return
        runCatching {
            val res = theme.resources
            if (withLoader.put(res, true) == null) res.addLoaders(loader)
            theme.applyStyle(style, true)
        }.onFailure { Diary.w(id, "could not theme $name", it) }
    }

    /**
     * Colours set from code: wherever Android hands TikTok a colour or a colour is
     * put on something. Paint.setColor is left alone: it runs every frame.
     */
    private fun valueHooks(recolor: Recolor): Int {
        var hooked = 0
        fun after(m: java.lang.reflect.Method, map: (Any?) -> Any?) {
            if (Hooks.after(m) { call -> map(call.result)?.let { call.result = it } } != null) hooked++
        }
        val colorOf = { v: Any? -> (v as? Int)?.let { c -> recolor.plain(c).takeIf { it != c } } }
        val listOf = { v: Any? -> (v as? ColorStateList)?.let { mappedList(it, recolor) } }
        Resources::class.java.declaredMethods.filter { it.name == "getColor" }.forEach { after(it, colorOf) }
        Resources::class.java.declaredMethods.filter { it.name == "getColorStateList" }.forEach { after(it, listOf) }
        TypedArray::class.java.declaredMethods.filter { it.name == "getColor" }.forEach { after(it, colorOf) }
        TypedArray::class.java.declaredMethods.filter { it.name == "getColorStateList" }.forEach { after(it, listOf) }
        runCatching { Color::class.java.getMethod("parseColor", String::class.java) }.getOrNull()?.let { after(it, colorOf) }
        Context::class.java.declaredMethods.filter { it.name == "getColor" }.forEach { after(it, colorOf) }
        Context::class.java.declaredMethods.filter { it.name == "getColorStateList" }.forEach { after(it, listOf) }

        fun before(cls: Class<*>, name: String, vararg params: Class<*>) {
            val m = runCatching { cls.getMethod(name, *params) }.getOrNull() ?: return
            if (Hooks.before(m) { call ->
                    when (val v = call.args[0]) {
                        is Int -> recolor.plain(v).takeIf { it != v }?.let { call.args[0] = it }
                        is ColorStateList -> mappedList(v, recolor)?.let { call.args[0] = it }
                        is IntArray -> v.map(recolor::plain).toIntArray().takeIf { !it.contentEquals(v) }?.let { call.args[0] = it }
                    }
                } != null) hooked++
        }
        val csl = ColorStateList::class.java
        val int = Integer.TYPE
        before(android.graphics.drawable.GradientDrawable::class.java, "setColor", int)
        before(android.graphics.drawable.GradientDrawable::class.java, "setColor", csl)
        before(android.graphics.drawable.GradientDrawable::class.java, "setColors", IntArray::class.java)
        before(android.graphics.drawable.Drawable::class.java, "setTint", int)
        before(android.graphics.drawable.Drawable::class.java, "setTintList", csl)
        before(android.widget.TextView::class.java, "setTextColor", int)
        before(android.widget.TextView::class.java, "setTextColor", csl)
        before(android.widget.TextView::class.java, "setLinkTextColor", int)
        before(android.view.View::class.java, "setBackgroundColor", int)
        before(android.view.View::class.java, "setBackgroundTintList", csl)
        before(android.widget.ImageView::class.java, "setColorFilter", int)
        before(android.widget.ImageView::class.java, "setImageTintList", csl)
        before(android.view.Window::class.java, "setStatusBarColor", int)
        before(android.view.Window::class.java, "setNavigationBarColor", int)
        return hooked
    }

    private fun mappedList(list: ColorStateList, recolor: Recolor): ColorStateList? {
        @Suppress("UNCHECKED_CAST")
        val states = runCatching { ColorStateList::class.java.getMethod("getStates").invoke(list) as Array<IntArray> }.getOrNull()
        val colors = runCatching { ColorStateList::class.java.getMethod("getColors").invoke(list) as IntArray }.getOrNull()
        if (states != null && colors != null) {
            val swapped = colors.map(recolor::plain).toIntArray()
            return if (swapped.contentEquals(colors)) null else ColorStateList(states, swapped)
        }
        val default = list.defaultColor
        return recolor.plain(default).takeIf { it != default }?.let { ColorStateList.valueOf(it) }
    }
}
