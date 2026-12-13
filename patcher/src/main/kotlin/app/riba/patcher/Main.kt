package app.riba.patcher

import java.io.File
import kotlin.system.exitProcess

class PatchException(message: String) : Exception(message)

fun main(args: Array<String>) {
    val options = args.toList().chunked(2).associate { (k, v) -> k.removePrefix("--") to v }
    fun need(key: String) = options[key] ?: run {
        System.err.println("missing --$key")
        exitProcess(2)
    }

    // Test tools: only the protobuf models of an apk.
    options["proto-catalog"]?.let { apk ->
        val out = File(need("out"))
        val catalog = ProtoCatalog()
        org.apache.commons.compress.archivers.zip.ZipFile.builder().setFile(File(apk)).get().use { zip ->
            val dexes = zip.entries.toList().map { it.name }.filter { it.startsWith("classes") && it.endsWith(".dex") && !it.contains('/') }
            Anchors.find(zip, dexes) { catalog.visit(it) }
        }
        val result = catalog.finish()
        out.writeText(result.json)
        println(result.note)
        return
    }

    // Test tools: only the API list of an apk, for checking what the patcher finds.
    options["api-catalog"]?.let { apk ->
        val out = File(need("out"))
        val catalog = ApiCatalog()
        org.apache.commons.compress.archivers.zip.ZipFile.builder().setFile(File(apk)).get().use { zip ->
            val dexes = zip.entries.toList().map { it.name }.filter { it.startsWith("classes") && it.endsWith(".dex") && !it.contains('/') }
            Anchors.find(zip, dexes) { catalog.visit(it) }
        }
        val result = catalog.finish(options["version"] ?: "?")
        out.writeText(result.json)
        println(result.note)
        return
    }

    val config = Patch.Config(
        base = File(need("base")),
        mod = File(need("mod")),
        outDir = File(need("out")),
        aapt2 = Aapt2(options["aapt2"] ?: "aapt2"),
        keystore = File(need("keystore")),
        keystorePassword = System.getenv("RIBA_KEYSTORE_PASSWORD") ?: "tikriba",
        packageName = options["package"]?.takeIf { it.isNotBlank() },
    )
    try {
        val result = Patch(config).run()
        println("\nDone: ${result.absolutePath}")
    } catch (e: PatchException) {
        System.err.println("\nCannot patch: ${e.message}")
        exitProcess(1)
    }
}

/** Progress output: one line per step, details indented under it. */
object Say {
    fun step(text: String) = println("==> $text")
    fun info(text: String) = println("    $text")
}
