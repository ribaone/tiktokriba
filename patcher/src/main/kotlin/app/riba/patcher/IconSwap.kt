package app.riba.patcher

import org.apache.commons.compress.archivers.zip.ZipFile
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO

/**
 * Puts the TikTok Riba icon where TikTok's icon is, file by file. No resource
 * is added and no id moves: the adaptive icon's layers get the mod's compiled
 * vectors, and every legacy bitmap is replaced by the logo at exactly its size.
 */
class IconSwap(
    private val aapt2: Aapt2,
    private val baseApk: File,
    private val baseZip: ZipFile,
    private val baseRes: Map<Int, Aapt2.Resource>,
    private val modZip: ZipFile,
    private val modRes: Map<Int, Aapt2.Resource>,
    private val logo: BufferedImage,
) {
    /** Returns the id of the drawable that now holds the fish (the foreground layer), or null. */
    fun apply(iconIds: Set<Int>, edits: ApkEdits): Int? {
        val foreground = modFile("drawable/riba_launcher_foreground")
        val background = modFile("drawable/riba_launcher_background")
        var glyph: Int? = null
        val before = edits.replace.size

        for (id in iconIds) {
            val res = baseRes[id] ?: continue
            for (path in res.files) {
                when {
                    path.endsWith(".png") -> edits.replace[path] = scaledLogo(path)
                    path.endsWith(".xml") -> {
                        val layers = aapt2.xmlTree(baseApk, path)
                        for (layer in layers.elements) {
                            val ref = layer.attrs["drawable"]?.let(Aapt2::parseRef) ?: continue
                            val bytes = when (layer.name) {
                                "foreground", "monochrome" -> foreground
                                "background" -> background
                                else -> continue
                            }
                            val files = baseRes[ref]?.files.orEmpty()
                            for (file in files) {
                                if (file.endsWith(".xml")) edits.replace[file] = bytes
                                else Say.info("icon layer $file is not a vector, left as it is")
                            }
                            if (layer.name == "foreground" && files.isNotEmpty()) glyph = ref
                        }
                    }
                    else -> Say.info("icon file $path is neither png nor xml, left as it is")
                }
            }
        }
        Say.info("${edits.replace.size - before} icon files replaced")
        return glyph
    }

    /** The compiled bytes of one of the mod's own drawables. */
    fun modFile(name: String): ByteArray {
        val res = modRes.values.firstOrNull { it.name == name } ?: throw PatchException("the mod has no $name")
        val path = res.files.singleOrNull { it.endsWith(".xml") } ?: throw PatchException("$name is not a single vector")
        return modZip.getInputStream(modZip.getEntry(path)).use { it.readBytes() }
    }

    private fun scaledLogo(path: String): ByteArray {
        val original = baseZip.getInputStream(baseZip.getEntry(path)).use { ImageIO.read(it) }
            ?: throw PatchException("cannot read $path")
        val out = BufferedImage(original.width, original.height, BufferedImage.TYPE_INT_ARGB)
        out.createGraphics().apply {
            setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            drawImage(logo, 0, 0, original.width, original.height, null)
            dispose()
        }
        return ByteArrayOutputStream().also { ImageIO.write(out, "png", it) }.toByteArray()
    }
}
