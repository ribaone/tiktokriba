package app.riba.core

import android.content.Context
import java.util.Properties

/**
 * What the patcher learnt about the TikTok apk it built this mod into,
 * written to assets/riba/target.properties at build time.
 */
class Target private constructor(private val props: Properties) {
    /** versionName of the TikTok the mod was built for. */
    val tiktokVersion: String get() = props.getProperty("tiktok.version", "?")

    /** TikTok's own package name; differs from the running one when the build renamed it. */
    val originalPackage: String? get() = props.getProperty("tiktok.package")

    /** Authorities and permissions the patcher renamed, old name to new. */
    val authorityAliases: Map<String, String> get() = aliases("alias.authority.")
    val permissionAliases: Map<String, String> get() = aliases("alias.permission.")

    private fun aliases(prefix: String): Map<String, String> =
        props.stringPropertyNames().filter { it.startsWith(prefix) }
            .associate { it.removePrefix(prefix) to props.getProperty(it) }

    /** Whether the patcher guarded TikTok's AppComponentFactory (so the kill switch can show its screen). */
    val guardsComponents: Boolean get() = props.getProperty("guard.components") == "true"

    /** An anchor the patcher found (see patcher/Anchors.kt), or null. */
    fun anchor(name: String): String? = props.getProperty("anchor.$name")?.takeIf { it.isNotBlank() }

    /** Resource id of the drawable that now holds the TikTok Riba glyph, or 0. */
    /** App icons the patcher added: name -> drawable id, in order ("riba" first). */
    val icons: Map<String, Int>
        get() {
            val order = listOf("riba", "light", "mono", "pink", "cyan", "tiktok")
            return props.stringPropertyNames().filter { it.startsWith("icon.") && it.count { c -> c == '.' } == 1 }
                .map { it.removePrefix("icon.") }
                .sortedBy { order.indexOf(it).let { i -> if (i < 0) 99 else i } }
                .mapNotNull { name -> parseId(props.getProperty("icon.$name"))?.let { name to it } }
                .toMap()
        }

    val iconAliasPrefix: String? get() = props.getProperty("icon.alias.prefix")
    val iconLauncher: String? get() = props.getProperty("icon.launcher")

    val glyphRes: Int get() = props.getProperty("res.glyph")?.let(::parseId) ?: 0

    /** The compiled 24dp glyph the patcher added to the apk, as a path inside it. */
    val glyphFile: String? get() = props.getProperty("res.glyph.file")

    companion object {
        fun load(context: Context): Target {
            val props = Properties()
            runCatching { context.assets.open("riba/target.properties").use(props::load) }
                .onFailure { Diary.w("target", "no target.properties", it) }
            return Target(props)
        }

        private fun parseId(text: String): Int? =
            if (text.startsWith("0x")) text.substring(2).toLongOrNull(16)?.toInt() else text.toIntOrNull()
    }
}
