package app.riba.patcher

import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipFile
import java.io.File
import javax.imageio.ImageIO

/**
 * The whole patch, start to finish. Each step is a few lines; the work is in
 * [Bootstrap], [IconSwap], [ApkWriter] and [Signer].
 */
class Patch(private val config: Config) {
    class Config(
        val base: File,
        val mod: File,
        val outDir: File,
        val aapt2: Aapt2,
        val keystore: File,
        val keystorePassword: String,
        /** A package name to give the app instead of TikTok's own, or null to keep it. */
        val packageName: String? = null,
    )

    private val dexName = Regex("""classes(\d*)\.dex""")

    companion object {
        const val GLYPH_FILE = "res/riba/glyph.xml"
        const val THEME_FILE = "assets/riba/theme.txt"
    }

    fun run(): File {
        val aapt2 = config.aapt2
        if (!config.base.isFile) throw PatchException("no such apk: ${config.base}")
        if (!config.mod.isFile) throw PatchException("the mod is not built: ${config.mod}")

        Say.step("Reading TikTok")
        val manifest = aapt2.manifest(config.base)
        Say.info("${manifest.packageName} ${manifest.versionName} (${manifest.versionCode}), minSdk ${manifest.minSdk}")
        if (manifest.packageName != "com.zhiliaoapp.musically") {
            Say.info("warning: TikTok Riba is made for com.zhiliaoapp.musically")
        }
        val appClass = manifest.applicationClass ?: throw PatchException("the manifest names no Application class")
        val modVersion = aapt2.manifest(config.mod).versionName
        val edits = ApkEdits()
        val rename = config.packageName?.takeIf { it != manifest.packageName }?.let {
            Rename.check(it)
            Rename(manifest.packageName, it)
        }

        ZipFile.builder().setFile(config.base).get().use { base ->
            ZipFile.builder().setFile(config.mod).get().use { mod ->
                val baseDexes = base.entries.toList().map { it.name }.filter { dexName.matches(it) }
                if (baseDexes.isEmpty()) throw PatchException("no dex in the apk; is it a split? A universal apk is needed")

                Say.step("Reading the mod $modVersion")
                val modDexes = mod.entries.toList().filter { dexName.matches(it.name) }.sortedBy { it.name }
                    .map { e -> mod.getInputStream(e).use { it.readBytes() } }
                Bootstrap.checkLanding(modDexes, Bootstrap.APPLICATION + Bootstrap.FACTORY)
                Say.info("${modDexes.size} dex")

                Say.step("Guarding the start")
                guard(base, baseDexes, appClass, Bootstrap.APPLICATION, edits)
                val factory = manifest.componentFactory
                if (factory != null) {
                    guard(base, baseDexes, factory, Bootstrap.FACTORY, edits)
                } else {
                    Say.info("no AppComponentFactory: the kill switch can stop TikTok but not show its screen")
                }

                Say.step("Finding anchors")
                val themes = manifest.theme?.let { ThemeData.read(aapt2.dumpResources(config.base), it) }
                val themeScan = themes?.scan()
                val catalog = ApiCatalog()
                val protos = ProtoCatalog()
                val anchors = Anchors.find(base, baseDexes) {
                    themeScan?.visit(it)
                    catalog.visit(it)
                    protos.visit(it)
                }
                val themeText = themeScan?.let { themes.write(it) }
                if (themeText != null) edits.add[THEME_FILE] = themeText.toByteArray() to true

                Say.step("Listing TikTok's APIs (test tools)")
                val apis = catalog.finish(manifest.versionName)
                edits.add[ApiCatalog.FILE] = apis.json.toByteArray() to true
                Say.info(apis.note)
                val protoList = protos.finish()
                edits.add[ProtoCatalog.FILE] = protoList.json.toByteArray() to true
                Say.info(protoList.note)

                Say.step("Adding the mod")
                var next = baseDexes.size + 1
                for (dex in modDexes) edits.add["classes${next++}.dex"] = dex to true
                val storedLibs = base.entries.toList().any {
                    it.name.startsWith("lib/") && it.name.endsWith(".so") && it.method == ZipArchiveEntry.STORED
                }
                for (e in mod.entries.toList()) {
                    val name = e.name
                    val isLib = name.startsWith("lib/arm64-v8a/") && name.endsWith(".so")
                    val isAsset = name.startsWith("assets/riba/")
                    if (!isLib && !isAsset) continue
                    if (base.getEntry(name) != null) throw PatchException("$name collides with a file TikTok already has")
                    edits.add[name] = mod.getInputStream(e).use { it.readBytes() } to !(isLib && storedLibs)
                    Say.info(name)
                }

                Say.step("Swapping the icon")
                val logo = mod.getInputStream(mod.getEntry("assets/riba/logo.png")).use { ImageIO.read(it) }
                val modRes = aapt2.resources(config.mod)
                val swap = IconSwap(aapt2, config.base, base, aapt2.resources(config.base), mod, modRes, logo)
                val glyph = swap.apply(setOfNotNull(manifest.iconRes, manifest.roundIconRes), edits)
                // The settings-row icon: a compiled vector as a plain file, no resource entry.
                // The mod hands it out when TikTok loads the row's icon.
                edits.add[GLYPH_FILE] = swap.modFile("drawable/riba_glyph") to true

                Say.step("Adding app icons")
                var manifestBytes = base.getInputStream(base.getEntry("AndroidManifest.xml")).use { it.readBytes() }
                val iconProps = runCatching {
                    val icons = AppIcons(aapt2, config.base, base, aapt2.resources(config.base), swap)
                        .apply(manifest.iconRes ?: throw PatchException("no app icon"), manifestBytes, edits)
                    manifestBytes = icons.manifest
                    edits.replace["AndroidManifest.xml"] = manifestBytes
                    edits.replace["resources.arsc"] = icons.arsc
                    icons.properties
                }.getOrElse {
                    if (it !is PatchException) throw it
                    Say.info("app icons left out: ${it.message}")
                    emptyList()
                }

                if (rename != null) {
                    Say.step("Renaming the package")
                    edits.replace["AndroidManifest.xml"] = rename.apply(manifestBytes)
                }

                val target = buildString {
                    appendLine("# Written by the TikTok Riba patcher.")
                    appendLine("tiktok.version=${manifest.versionName}")
                    appendLine("tiktok.versionCode=${manifest.versionCode}")
                    appendLine("tiktok.package=${manifest.packageName}")
                    appendLine("guard.components=${manifest.componentFactory != null}")
                    if (glyph != null) appendLine("res.glyph=0x%08x".format(glyph))
                    appendLine("res.glyph.file=$GLYPH_FILE")
                    anchors.forEach { (k, v) -> appendLine("anchor.$k=$v") }
                    iconProps.forEach(::appendLine)
                    rename?.authorities?.forEach { (old, new) -> appendLine("alias.authority.$old=$new") }
                    rename?.permissions?.forEach { (old, new) -> appendLine("alias.permission.$old=$new") }
                }
                edits.add["assets/riba/target.properties"] = target.toByteArray() to true
            }
        }
        // The official signature no longer matches; a source stamp would not either.
        edits.drop = { name ->
            name == "stamp-cert-sha256" ||
                (name.startsWith("META-INF/") && name.count { it == '/' } == 1 &&
                    (name.endsWith(".SF") || name.endsWith(".RSA") || name.endsWith(".DSA") ||
                        name.endsWith(".EC") || name == "META-INF/MANIFEST.MF"))
        }

        config.outDir.mkdirs()
        val suffix = if (rename != null) "-${config.packageName}" else ""
        val out = File(config.outDir, "tikriba-$modVersion-tiktok-${manifest.versionName}$suffix.apk")
        val unsigned = File(config.outDir, out.name + ".unsigned")
        Say.step("Writing")
        ApkWriter.write(config.base, edits, unsigned)
        Say.step("Signing")
        Signer(config.keystore, config.keystorePassword).sign(unsigned, out, manifest.minSdk)
        unsigned.delete()
        return out
    }

    private fun guard(zip: ZipFile, dexes: List<String>, className: String, guards: List<Bootstrap.Guard>, edits: ApkEdits) {
        val type = "L" + className.replace('.', '/') + ";"
        val (name, original) = findDefining(zip, dexes, type)
        // Both classes may live in the same dex: build on what is already edited.
        val bytes = edits.replace[name] ?: original
        edits.replace[name] = Bootstrap.guard(bytes, type, guards)
        Say.info("in $name")
    }

    /** The dex that defines [type]: a cheap byte search first, then dexlib2 to be sure. */
    private fun findDefining(zip: ZipFile, dexes: List<String>, type: String): Pair<String, ByteArray> {
        val needle = type.toByteArray(Charsets.UTF_8)
        for (name in dexes) {
            val bytes = zip.getInputStream(zip.getEntry(name)).use { it.readBytes() }
            if (indexOf(bytes, needle) >= 0 && Bootstrap.defines(bytes, type)) return name to bytes
        }
        throw PatchException("no dex defines $type")
    }

    private fun indexOf(haystack: ByteArray, needle: ByteArray): Int {
        outer@ for (i in 0..haystack.size - needle.size) {
            for (j in needle.indices) if (haystack[i + j] != needle[j]) continue@outer
            return i
        }
        return -1
    }
}
