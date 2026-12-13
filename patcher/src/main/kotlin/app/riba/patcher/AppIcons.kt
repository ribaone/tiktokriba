package app.riba.patcher

import org.apache.commons.compress.archivers.zip.ZipFile
import java.io.File

/**
 * App icons to choose from in the mod. Each is an adaptive icon (TikTok's
 * own adaptive-icon file with its two layers pointed elsewhere) whose
 * layers are the mod's compiled vectors, or TikTok's original layers for
 * "tiktok"; their files go in empty drawable slots (Arsc). Each icon is a
 * launcher activity-alias of its own, all but the default switched off; the
 * mod switches them with PackageManager.
 */
class AppIcons(
    private val aapt2: Aapt2,
    private val baseApk: File,
    private val base: ZipFile,
    private val baseRes: Map<Int, Aapt2.Resource>,
    private val swap: IconSwap,
) {
    class Result(val manifest: ByteArray, val arsc: ByteArray, val properties: List<String>)

    fun apply(iconId: Int, manifest: ByteArray, edits: ApkEdits): Result {
        val icon = baseRes[iconId] ?: throw PatchException("no app icon resource")
        val adaptivePath = icon.files.firstOrNull { it.endsWith(".xml") } ?: throw PatchException("the app icon is not adaptive")
        val adaptive = bytes(adaptivePath)
        val layers = aapt2.xmlTree(baseApk, adaptivePath).elements.mapNotNull { e ->
            e.attrs["drawable"]?.let { e.name to Aapt2.parseRef(it) }
        }.toMap()
        val drawableType = baseRes.entries.firstOrNull { (id, r) -> id ushr 24 == 0x7f && r.name.startsWith("drawable/") }
            ?.let { (id, _) -> (id shr 16) and 0xFF } ?: throw PatchException("no drawable type")

        val arsc = Arsc(bytes("resources.arsc"))
        val aliases = mutableListOf(Axml.Alias(PREFIX + "riba", iconId, true))
        val properties = mutableListOf("icon.riba=0x%08x".format(iconId))
        for (name in VARIANTS) {
            val (fg, bg) = if (name == "tiktok") {
                // TikTok's layers as they were before IconSwap: read from the original apk.
                fun original(layer: String) = layers[layer]?.let { baseRes[it] }?.files?.singleOrNull { it.endsWith(".xml") }?.let(::bytes)
                (original("foreground") ?: continue) to (original("background") ?: continue)
            } else {
                swap.modFile("drawable/riba_icon_${name}_fg") to swap.modFile("drawable/riba_icon_${name}_bg")
            }
            val paths = listOf("res/riba/icon_${name}_fg.xml", "res/riba/icon_${name}_bg.xml", "res/riba/icon_$name.xml")
            val (fgId, bgId, id) = arsc.addFiles(0x7f, drawableType, paths)
            val xml = Axml(adaptive)
            for (a in xml.attributes) {
                if (a.resId != DRAWABLE) continue
                when (a.element) {
                    "foreground", "monochrome" -> a.setRef(fgId)
                    "background" -> a.setRef(bgId)
                }
            }
            edits.add[paths[0]] = fg to true
            edits.add[paths[1]] = bg to true
            edits.add[paths[2]] = xml.toByteArray() to true
            aliases += Axml.Alias(PREFIX + name, id, false)
            properties += "icon.$name=0x%08x".format(id)
        }
        val xml = Axml(manifest)
        xml.addAliases(LAUNCHER_ALIAS, aliases)
        properties += "icon.alias.prefix=$PREFIX"
        properties += "icon.launcher=$LAUNCHER_ALIAS"
        Say.info("${aliases.size} app icons")
        return Result(xml.toByteArray(), arsc.toByteArray(), properties)
    }

    private fun bytes(path: String) = base.getInputStream(base.getEntry(path) ?: throw PatchException("no $path")).use { it.readBytes() }

    companion object {
        const val PREFIX = "app.riba.icon."
        const val LAUNCHER_ALIAS = "com.ss.android.ugc.aweme.splash.SplashActivity"
        private const val DRAWABLE = 0x01010199
        val VARIANTS = listOf("light", "mono", "pink", "cyan", "tiktok")
    }
}
