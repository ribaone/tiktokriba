package app.riba.patcher

import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Reads apks through the SDK's aapt2. The patcher only ever *reads* resources
 * this way; it never asks aapt2 to rebuild anything.
 */
class Aapt2(private val exe: String) {
    private fun run(vararg args: String): String {
        val process = ProcessBuilder(exe, *args).redirectErrorStream(false).start()
        val out = process.inputStream.bufferedReader().readText()
        process.waitFor(5, TimeUnit.MINUTES)
        if (process.exitValue() != 0) {
            throw PatchException("aapt2 ${args.first()} failed: ${process.errorStream.bufferedReader().readText().take(500)}")
        }
        return out
    }

    class Manifest(
        val packageName: String,
        val versionName: String,
        val versionCode: Long,
        val minSdk: Int,
        val applicationClass: String?,
        val componentFactory: String?,
        val iconRes: Int?,
        val roundIconRes: Int?,
        /** The application's theme, the one every TikTok activity starts from. */
        val theme: Int?,
    )

    fun manifest(apk: File): Manifest {
        val badging = run("dump", "badging", apk.path)
        fun badge(key: String) = Regex("$key[=:]'([^']*)'").find(badging)?.groupValues?.get(1)

        val tree = xmlTree(apk, "AndroidManifest.xml")
        val app = tree.elements("application").firstOrNull() ?: throw PatchException("no <application> in the manifest")
        return Manifest(
            packageName = badge("package: name") ?: throw PatchException("no package name"),
            versionName = badge("versionName") ?: "?",
            versionCode = badge("versionCode")?.toLongOrNull() ?: 0,
            minSdk = (badge("minSdkVersion") ?: badge("sdkVersion"))?.toIntOrNull() ?: 1,
            applicationClass = app.attrs["name"],
            componentFactory = app.attrs["appComponentFactory"],
            iconRes = app.attrs["icon"]?.let(::parseRef),
            roundIconRes = app.attrs["roundIcon"]?.let(::parseRef),
            theme = app.attrs["theme"]?.let(::parseRef),
        )
    }

    /** One element of a compiled xml file, as `aapt2 dump xmltree` prints it. */
    class Element(val name: String, val attrs: Map<String, String>)

    class XmlTree(val elements: List<Element>) {
        fun elements(name: String) = elements.filter { it.name == name }
    }

    fun xmlTree(apk: File, path: String): XmlTree {
        val elements = mutableListOf<Element>()
        var name: String? = null
        var attrs = mutableMapOf<String, String>()
        val attrLine = Regex("""A: (?:\S*:)?([A-Za-z_]+)\(0x[0-9a-f]{8}\)=(?:"([^"]*)"|@?(\S+))""")
        for (raw in run("dump", "xmltree", "--file", path, apk.path).lineSequence()) {
            val line = raw.trim()
            when {
                line.startsWith("E: ") -> {
                    name?.let { elements += Element(it, attrs) }
                    name = line.removePrefix("E: ").substringBefore(' ')
                    attrs = mutableMapOf()
                }
                line.startsWith("A: ") && name != null -> attrLine.find(line)?.let { m ->
                    attrs[m.groupValues[1]] = m.groupValues[2].ifEmpty { m.groupValues[3] }
                }
            }
        }
        name?.let { elements += Element(it, attrs) }
        return XmlTree(elements)
    }

    /** A resource and the files that hold it, one per configuration. */
    class Resource(val id: Int, val name: String, val files: List<String>)

    private val dumps = HashMap<File, String>()

    /** `aapt2 dump resources` of [apk]; read once. */
    fun dumpResources(apk: File): String = dumps.getOrPut(apk.absoluteFile) { run("dump", "resources", apk.path) }

    /** Every file-backed resource of [apk], by id. */
    fun resources(apk: File): Map<Int, Resource> {
        val out = HashMap<Int, Resource>()
        var id = 0
        var name = ""
        var files = mutableListOf<String>()
        fun flush() {
            if (id != 0 && files.isNotEmpty()) out[id] = Resource(id, name, files)
        }
        val header = Regex("""^\s*resource (0x[0-9a-f]+) (\S+)""")
        val file = Regex("""\(file\) (\S+)""")
        for (line in dumpResources(apk).lineSequence()) {
            val h = header.find(line)
            if (h != null) {
                flush()
                id = parseRef(h.groupValues[1])
                name = h.groupValues[2]
                files = mutableListOf()
            } else {
                file.find(line)?.let { files += it.groupValues[1] }
            }
        }
        flush()
        return out
    }

    companion object {
        fun parseRef(text: String): Int = text.removePrefix("@").removePrefix("0x").toLong(16).toInt()
    }
}
