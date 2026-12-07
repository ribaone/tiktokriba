package app.riba.feature.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.AssetManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Prefs
import app.riba.feature.Feature
import app.riba.hook.Hooks
import java.io.File
import java.util.Collections
import java.util.WeakHashMap

/**
 * TikTok's text in another font: the phone's default, any font family the phone
 * has, or a font file the user picks.
 *
 * TikTok draws its text in its own fonts, loaded from its assets
 * (font/TikTok-Display-*, font/TikTok-Text-*, font/TikTokSans-VF) by its font
 * loader (anchor "font.loader": by variation axes or by path), and elsewhere
 * through Typeface.createFromAsset or Typeface.Builder. Those loads, and only those,
 * answer with the chosen font at the weight the file was (Bold, Medium,
 * Regular, or the variable font's "wght"), so TikTok's icon and formula fonts
 * stay. A new font applies after a restart. The picked file is copied into the
 * mod's folder; the result of the system file picker comes back through
 * Activity.dispatchActivityResult.
 */
object CustomFont : Feature {
    override val id = "font"

    const val TIKTOK = "tiktok"
    const val SYSTEM = "system"
    const val FILE = "file"
    const val FAMILY = "family"

    /**
     * The font families the phone has, by name, from Android's font lists
     * (/system/etc/fonts.xml, font_fallback.xml, and the maker's additions in
     * /product/etc/fonts_customization.xml, where Google Sans often is): named
     * families only, not aliases, and not one family's weights (TikTok's own
     * weights apply).
     */
    fun installed(): List<String> {
        val names = linkedSetOf<String>()
        for (path in FONT_LISTS) {
            val xml = runCatching { File(path).readText() }.getOrNull() ?: continue
            Regex("""<family\s+[^>]*name="([^"]+)"""").findAll(xml).forEach { names += it.groupValues[1] }
        }
        val weights = Regex("""-(thin|light|medium|black|bold|semi-bold|condensed-light|condensed-medium)$""")
        return names.filterNot { weights.containsMatchIn(it) }
    }

    private val FONT_LISTS = listOf("/system/etc/fonts.xml", "/system/etc/font_fallback.xml", "/product/etc/fonts_customization.xml")

    /** The request code the mod's file picker answers to. */
    const val PICK = 0x5249

    private const val TEXT_FONTS = "font/TikTok"

    private var chosen: Typeface? = null

    /** Builders of TikTok's fonts, with the asset each was made from. */
    private val builders = Collections.synchronizedMap(WeakHashMap<Any, String>())

    /** What to do with a picked file, set by the font page while the picker is open. */
    @Volatile
    var onPicked: ((Boolean) -> Unit)? = null

    fun file(context: Context) = File(context.filesDir, "riba/font")

    override fun wants(env: Env) = true

    override fun install(env: Env): Boolean {
        var hooked = 0
        if (env.isMainProcess) {
            Activity::class.java.declaredMethods.filter { it.name == "dispatchActivityResult" }.forEach { m ->
                if (Hooks.before(m) { call ->
                        val code = call.args.firstOrNull { it is Int } as? Int
                        if (code != PICK) return@before
                        val result = call.args.filterIsInstance<Int>().getOrNull(1)
                        val data = call.args.firstOrNull { it is Intent } as? Intent
                        val ok = result == Activity.RESULT_OK && data?.data != null &&
                            runCatching { take(call.thisObject as Activity, data.data!!) }.onFailure { Diary.e(id, "could not take the font", it) }.getOrDefault(false)
                        onPicked?.invoke(ok)
                        onPicked = null
                        call.result = null
                    } != null) hooked++
            }
        }

        chosen = when (Prefs.font) {
            SYSTEM -> Typeface.DEFAULT
            FAMILY -> Prefs.fontName.takeIf { it.isNotBlank() }?.let { Typeface.create(it, Typeface.NORMAL) }
            FILE -> runCatching { Typeface.createFromFile(file(env.base)) }.onFailure { Diary.w(id, "the font file does not load", it) }.getOrNull()
            else -> materialFont()
        }
        chosenFile = when (Prefs.font) {
            SYSTEM -> systemFontFile("sans-serif")
            FAMILY -> systemFontFile(Prefs.fontName)
            FILE -> file(env.base).takeIf { it.isFile }
            else -> if (chosen != null) materialFamily?.let(::systemFontFile) ?: systemFontFile("sans-serif") else null
        }
        if (chosen == null) return true

        // Typeface.createFromAsset(AssetManager, path)
        runCatching { Typeface::class.java.getMethod("createFromAsset", AssetManager::class.java, String::class.java) }.getOrNull()?.let { m ->
            if (Hooks.after(m) { call ->
                    val path = call.args[1] as? String ?: return@after
                    if (path.startsWith(TEXT_FONTS)) call.result = styled(weightOf(path, null))
                } != null) hooked++
        }
        // new Typeface.Builder(AssetManager, path) ... .setFontVariationSettings(...).build()
        if (Build.VERSION.SDK_INT >= 26) {
            val builder = Typeface.Builder::class.java
            builder.getConstructor(AssetManager::class.java, String::class.java).let { c ->
                if (Hooks.after(c) { call ->
                        val path = call.args[1] as? String ?: return@after
                        if (path.startsWith(TEXT_FONTS)) builders[call.thisObject] = path
                    } != null) hooked++
            }
            val variations = mutableMapOf<Any, String>()
            runCatching { builder.getMethod("setFontVariationSettings", String::class.java) }.getOrNull()?.let { m ->
                Hooks.after(m) { call -> (call.args[0] as? String)?.let { synchronized(variations) { variations[call.thisObject!!] = it } } }
            }
            runCatching { builder.getMethod("setWeight", Integer.TYPE) }.getOrNull()?.let { m ->
                Hooks.after(m) { call -> synchronized(variations) { variations[call.thisObject!!] = "'wght' ${call.args[0]}" } }
            }
            builder.getMethod("build").let { m ->
                if (Hooks.after(m) { call ->
                        val path = builders.remove(call.thisObject) ?: return@after
                        val axes = synchronized(variations) { variations.remove(call.thisObject) }
                        call.result = styled(weightOf(path, axes))
                    } != null) hooked++
            }
        }
        // TikTok's own font loader (anchor "font.loader"): its text fonts at a weight
        // (variation axes) or by asset path.
        env.target.anchor("font.loader")?.split(',')?.mapNotNull(env::findClass)?.forEach { loader ->
            loader.declaredMethods.filter { it.returnType == Typeface::class.java }.forEach { m ->
                val p = m.parameterTypes
                when {
                    p.firstOrNull()?.isArray == true && p[0].componentType?.name == "android.graphics.fonts.FontVariationAxis" ->
                        if (Hooks.after(m) { call -> call.result = styled(weightOfAxes(call.args[0] as? Array<*>)) } != null) hooked++
                    p.size == 1 && p[0] == String::class.java ->
                        if (Hooks.after(m) { call ->
                                val path = call.args[0] as? String ?: return@after
                                if (path.startsWith(TEXT_FONTS) || path.contains("TikTok")) call.result = styled(weightOf(path, null))
                            } != null) hooked++
                }
            }
        }
        // Fonts built from bytes (Compose's text): TikTok's are known by their file sizes.
        if (Build.VERSION.SDK_INT >= 29) hooked += fontsFromBytes(env)
        if (env.isMainProcess) Diary.i(id, "${Prefs.font} font over TikTok's, $hooked hooks")
        return hooked > 0
    }

    /** The file of the chosen font, for fonts built from a file rather than a Typeface. */
    private var chosenFile: File? = null

    /** The file of one of the phone's font families, after Android's font list. */
    private fun systemFontFile(family: String): File? {
        for (path in FONT_LISTS) {
            val xml = runCatching { File(path).readText() }.getOrNull() ?: continue
            val m = Regex("""<family\s+[^>]*name="${Regex.escape(family)}"[^>]*>\s*<font[^>]*>\s*([^<\s]+)""").find(xml) ?: continue
            val name = m.groupValues[1]
            listOf("/system/fonts", "/product/fonts", "/system_ext/fonts").map { File(it, name) }.firstOrNull { it.isFile }?.let { return it }
        }
        return null
    }

    /**
     * TikTok's Compose text reads its font files into memory and builds fonts from the
     * bytes (android.graphics.fonts.Font.Builder(ByteBuffer)); those builders, known
     * by the sizes of TikTok's text font files, build the chosen font instead, at
     * the weight TikTok's would have.
     */
    @android.annotation.TargetApi(29)
    private fun fontsFromBytes(env: Env): Int {
        val file = chosenFile ?: return 0
        val sizes = runCatching {
            env.base.assets.list("font").orEmpty().filter { it.startsWith("TikTok") }.map { name ->
                env.base.assets.open("font/$name").use { s ->
                    var n = 0
                    val buf = ByteArray(65536)
                    while (true) {
                        val r = s.read(buf)
                        if (r < 0) break
                        n += r
                    }
                    n
                }
            }.toSet()
        }.getOrDefault(emptySet())
        if (sizes.isEmpty()) return 0
        val ours = Collections.synchronizedMap(WeakHashMap<Any, Boolean>())
        val made = java.util.concurrent.ConcurrentHashMap<Int, android.graphics.fonts.Font>()
        var hooked = 0
        val builder = android.graphics.fonts.Font.Builder::class.java
        builder.declaredConstructors.filter { it.parameterTypes.firstOrNull() == java.nio.ByteBuffer::class.java }.forEach { c ->
            if (Hooks.after(c) { call ->
                    val buf = call.args[0] as? java.nio.ByteBuffer ?: return@after
                    if (buf.capacity() in sizes) ours[call.thisObject] = true
                } != null) hooked++
        }
        runCatching { builder.getMethod("build") }.getOrNull()?.let { m ->
            if (Hooks.after(m) { call ->
                    if (ours.remove(call.thisObject) != true) return@after
                    val font = call.result as? android.graphics.fonts.Font ?: return@after
                    val weight = font.style.weight
                    val slant = font.style.slant
                    call.result = made.getOrPut(weight * 2 + slant) {
                        runCatching {
                            android.graphics.fonts.Font.Builder(file).setWeight(weight).setSlant(slant)
                                .setFontVariationSettings("'wght' $weight").build()
                        }.getOrNull() ?: return@after
                    }
                } != null) hooked++
        }
        // Fonts go into families: a TikTok font arriving there (by its bytes) is swapped too,
        // in case the build above ran without passing through its hook.
        fun swap(font: android.graphics.fonts.Font): android.graphics.fonts.Font? {
            val buf = runCatching { font.buffer }.getOrNull() ?: return null
            if (buf.capacity() !in sizes) return null
            val weight = font.style.weight
            val slant = font.style.slant
            return made.getOrPut(weight * 2 + slant) {
                runCatching {
                    android.graphics.fonts.Font.Builder(file).setWeight(weight).setSlant(slant)
                        .setFontVariationSettings("'wght' $weight").build()
                }.onFailure { Diary.w(id, "could not build the font", it) }.getOrNull() ?: return null
            }
        }
        val family = android.graphics.fonts.FontFamily.Builder::class.java
        (family.declaredConstructors.filter { it.parameterTypes.contentEquals(arrayOf(android.graphics.fonts.Font::class.java)) } +
            family.declaredMethods.filter { it.name == "addFont" }).forEach { m ->
            if (Hooks.before(m) { call ->
                    val font = call.args[0] as? android.graphics.fonts.Font ?: return@before
                    swap(font)?.let { call.args[0] = it }
                } != null) hooked++
        }
        // And the typeface made of such a family: the chosen font at the family's weight.
        val families = Collections.synchronizedMap(WeakHashMap<Any, android.graphics.fonts.FontFamily>())
        Typeface.CustomFallbackBuilder::class.java.declaredConstructors.forEach { c ->
            if (Hooks.after(c) { call -> (call.args.firstOrNull() as? android.graphics.fonts.FontFamily)?.let { families[call.thisObject] = it } } != null) hooked++
        }
        runCatching { Typeface.CustomFallbackBuilder::class.java.getMethod("build") }.getOrNull()?.let { m ->
            if (Hooks.after(m) { call ->
                    val fam = families.remove(call.thisObject) ?: return@after
                    val fonts = (0 until fam.size).map(fam::getFont)
                    val tiktok = fonts.firstOrNull { f -> runCatching { f.buffer.capacity() in sizes }.getOrDefault(false) || f.file?.name?.startsWith("TikTok") == true }
                        ?: return@after
                    val typeface = call.result as? Typeface ?: return@after
                    call.result = styled(if (Build.VERSION.SDK_INT >= 28) typeface.weight else tiktok.style.weight)
                } != null) hooked++
        }
        return hooked
    }

    /**
     * With the Material 3 theme and TikTok's font left as it is: Material's font,
     * Google Sans where the phone has it (Pixels, and other makers in their font
     * additions), else the phone's own. The phone's own default may lack Cyrillic
     * (Google Sans Flex has none); Android then draws it in a fallback that
     * differs between View and Compose text, so a named Google Sans comes first.
     */
    private var materialFamily: String? = null

    private fun materialFont(): Typeface? {
        if (Prefs.theme != "material3" || !Prefs.m3Font) return null
        val names = runCatching { installed() }.getOrDefault(emptyList())
        val family = listOf("google-sans-text", "google-sans").firstOrNull { it in names }
        materialFamily = family
        return family?.let { Typeface.create(it, Typeface.NORMAL) } ?: Typeface.DEFAULT
    }

    /** The weight a TikTok font asset is: from its name, or the variable font's "wght". */
    private fun weightOf(path: String, axes: String?): Int {
        axes?.let { Regex("""'wght'\s+([\d.]+)""").find(it)?.groupValues?.get(1)?.toFloatOrNull()?.let { w -> return w.toInt() } }
        return when {
            path.contains("Bold", ignoreCase = true) -> 700
            path.contains("Semibold", ignoreCase = true) || path.contains("SemiBold") -> 600
            path.contains("Medium", ignoreCase = true) -> 500
            path.contains("Light", ignoreCase = true) -> 300
            else -> 400
        }
    }

    /** The weight in a set of variation axes ("wght"), 400 without one. */
    private fun weightOfAxes(axes: Array<*>?): Int {
        if (Build.VERSION.SDK_INT < 26) return 400
        val wght = axes?.firstOrNull { (it as? android.graphics.fonts.FontVariationAxis)?.tag == "wght" } as? android.graphics.fonts.FontVariationAxis
        return wght?.styleValue?.toInt() ?: 400
    }

    private fun styled(weight: Int): Typeface {
        val base = chosen ?: Typeface.DEFAULT
        return if (Build.VERSION.SDK_INT >= 28) Typeface.create(base, weight.coerceIn(1, 1000), false)
        else Typeface.create(base, if (weight >= 600) Typeface.BOLD else Typeface.NORMAL)
    }

    /** Copies the picked font into the mod's folder if Android can read it as a font. */
    private fun take(context: Context, uri: Uri): Boolean {
        val target = file(context).apply { parentFile?.mkdirs() }
        val temp = File(target.path + ".new")
        context.contentResolver.openInputStream(uri)!!.use { input -> temp.outputStream().use { input.copyTo(it) } }
        val ok = runCatching { Typeface.createFromFile(temp) != Typeface.DEFAULT }.getOrDefault(false)
        if (!ok) {
            temp.delete()
            return false
        }
        temp.renameTo(target)
        Prefs.fontFileName = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: "font"
        Prefs.font = FILE
        return true
    }

    /** Opens the system file picker for a font, on [activity]. */
    fun pick(activity: Activity, done: (Boolean) -> Unit) {
        onPicked = done
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("font/ttf", "font/otf", "font/*", "application/x-font-ttf", "application/x-font-otf", "application/octet-stream"))
        }
        @Suppress("DEPRECATION")
        activity.startActivityForResult(intent, PICK)
    }
}
