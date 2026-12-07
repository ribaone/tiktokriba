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
